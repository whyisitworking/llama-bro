// lb_model_*: one server_context per model on its own worker thread (F3).
// The startup order mirrors server.cpp main() as the research harness (research/p0/harness/lb-spike.cpp) does:
// server_prepare_params, server_context, server_routes, load_model, update_meta, then start_loop on
// the same thread.
#include "model.h"
#include "ggml-backend.h"

#include "config.h"
#include "routes.h"
#include "upstream.h"

#include "server-common.h"

#include "arg.h"

#include "llama.h"

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstring>
#if defined(__ANDROID__)
#include <malloc.h>
#endif
#include <vector>

namespace {

// A GGUF key or value is first read into this many bytes, then again at its full length if it is longer
constexpr size_t kMetaFirstRead = 256;
// the bridge's buffer for llama_model_desc, which cuts the description to fit
constexpr size_t kDescSize = 256;
// lb_model_free asks the loop to stop this often until it has (see there)
constexpr std::chrono::milliseconds kTerminateRetry{20};

void finish_load(lb_model * m, lb_status st, const std::string & error) {
    std::lock_guard<std::mutex> lk(m->mtx);
    m->load_status = st;
    m->load_error = error;
    m->state = st == LB_OK ? lb_model::READY : lb_model::FAILED;
    m->cv.notify_all();
}

// load progress: server_context replaces common_params.load_progress_callback with its own and reports
// through the state callback ({"stages", "current", "value"}, server-context.cpp load_progress_callback)
void report_load_progress(lb_model * m, server_state state, const json & payload) {
    if (state != SERVER_STATE_LOADING || !m->loading.load() || !m->progress_cb) return;
    if (m->stop_requested.load()) return;  // the app said stop: no more calls
    if (!payload.contains("value") || !payload.contains("stages")) return;
    const auto stages = payload.at("stages").get<std::vector<std::string>>();
    const std::string current = payload.value("current", "");
    size_t idx = 0;
    while (idx < stages.size() && stages[idx] != current) idx++;
    const float n = stages.empty() ? 1.0f : static_cast<float>(stages.size());
    const float overall =
        ((idx < stages.size() ? static_cast<float>(idx) : 0.0f) + payload.at("value").get<float>()) / n;
    if (!m->progress_cb(m->progress_user, std::min(1.0f, overall))) m->stop_requested.store(true);
}

// Everything before the serving loop, on the worker thread: the parameters, the model files, the model. A failure is
// the status and message lb_model_load returns; the server_context is terminated here on every failure after its load
// began.
lb_result<void> load_model(lb_model * m) {
    lb_error_capture errors;  // llama.cpp logs why a load failed, and only there (F51)
    if (!server_prepare_params(m->params)) {
        return lb_error{LB_ERR_INVALID_ARG, "invalid model parameters"};
    }
    try {
        common_models_handler models_handler;
        common_models_handler_apply(models_handler, m->params);
    } catch (const std::exception & e) {
        return lb_error{LB_ERR_LOAD_FAILED, std::string("failed to resolve model: ") + e.what()};
    }

    m->ctx_server.set_state_callback(
        [m](server_state state, json payload) { report_load_progress(m, state, payload); });
    // upstream's own progress callback always says go on, so a stop could not end the read of the weights (F145).
    // Patch 0003's hook is polled on every progress call, before the 200 ms throttle, for the text model, the draft
    // and the image encoder; the app's answer arrives through the throttled state callback above, so a stop lands at
    // the next tick plus one tensor (D67)
    m->ctx_server.set_load_abort_callback([m] { return m->stop_requested.load(); });

    m->routes = std::make_unique<server_routes>(m->params, m->ctx_server);

    bool loaded = false;
    std::string error = "failed to load model: " + m->params.model.path;
    try {
        loaded = m->ctx_server.load_model(m->params);
    } catch (const std::exception & e) {
        error += std::string(": ") + e.what();
    }
    if (!loaded && !errors.first_line().empty()) error += ": " + errors.first_line();
    // a stop said while weights were read failed the load; one said on a tick whose answer upstream ignores (MTP's own
    // 0 and 1) let it finish: either way the model is freed here (D67). Nothing asks after the last tick, so a cancel
    // during the context, warm-up, GPU kernels or NPU session is the caller's: it gets LB_OK and frees the model
    if (m->stop_requested.load()) {
        m->ctx_server.terminate();
        return lb_error{LB_ERR_CANCELLED, "model load cancelled"};
    }
    if (!loaded) {
        m->ctx_server.terminate();
        return lb_error{LB_ERR_LOAD_FAILED, error};
    }
    return {};
}

void worker_main(lb_model * m) {
    if (const lb_result<void> loaded = load_model(m); !loaded.ok()) {
        finish_load(m, loaded.error().status, loaded.error().message);
        return;
    }
    m->routes->update_meta(m->ctx_server);
    m->endpoints = lb_make_endpoints(*m->routes);
    m->loading.store(false);
    finish_load(m, LB_OK, "");

    m->ctx_server.start_loop();  // returns after terminate()

    std::lock_guard<std::mutex> lk(m->mtx);
    m->loop_exited = true;
    m->cv.notify_all();
}

// A GGUF metadata key or value, any length (llama_model_meta_*_by_index return the full length, like snprintf)
std::string meta_string(const llama_model * model, int32_t i,
                        int32_t (*getter)(const llama_model *, int32_t, char *, size_t)) {
    std::vector<char> buf(kMetaFirstRead);
    int32_t n = getter(model, i, buf.data(), buf.size());
    if (n >= static_cast<int32_t>(buf.size())) {
        buf.resize(n + 1);
        n = getter(model, i, buf.data(), buf.size());
    }
    return n < 0 ? std::string() : std::string(buf.data(), std::min<size_t>(n, buf.size() - 1));
}

// What decodes: a separate DFlash model, an MTP head, or neither
const char * speculative_kind(const common_params & params) {
    const auto & types = params.speculative.types;
    const auto has = [&](auto type) { return std::find(types.begin(), types.end(), type) != types.end(); };
    if (has(COMMON_SPECULATIVE_TYPE_DRAFT_DFLASH)) return "dflash";
    if (has(COMMON_SPECULATIVE_TYPE_DRAFT_MTP)) return "mtp";
    return "none";
}

// The server's /props answer, called as a client would; {} when it is not JSON
json model_props(lb_model * m) {
    const std::function<bool()> never = []() { return false; };
    server_http_req req{{}, {}, "/props", "", "", {}, never};
    auto res = m->endpoints.at("props")(req);
    const json props = json::parse_no_throw(res->data);
    res->on_complete();
    return props.is_discarded() ? json::object() : props;
}

}  // namespace

extern "C" {

lb_status lb_model_load(const char * config_json, lb_progress_cb cb, void * user, lb_model ** out, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;
        if (!out) return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "out is NULL"});
        *out = nullptr;
        if (!lb_runtime_is_initialized()) {
            return lb_report(error_json, lb_error{LB_ERR_NOT_INITIALIZED, "lb_runtime_init has not been called"});
        }

        json cfg;
        try {
            cfg = json::parse(config_json ? config_json : "");
        } catch (const std::exception & e) {
            return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, std::string("invalid config JSON: ") + e.what()});
        }

        auto m = std::make_unique<lb_model>();
        if (lb_result<void> parsed = lb_parse_model_config(cfg, m->params); !parsed.ok()) {
            return lb_report(error_json, parsed.error());
        }
        if (lb_result<void> files = lb_check_model_files(m->params); !files.ok()) {
            files.error().message = "failed to load model: " + files.error().message;
            return lb_report(error_json, files.error());
        }
        lb_error_capture errors;
        lb_result<ctx_choice> chosen = lb_choose_ctx(cfg, m->params);
        if (!chosen.ok()) {
            lb_error & e = chosen.error();
            if (!errors.first_line().empty()) e.message += ": " + errors.first_line();
            e.message = "failed to load model: " + e.message;
            return lb_report(error_json, e);
        }
        if (!chosen.value().fits) {
            // fitting is lb_fit_estimate's answer; for a load it is the reason it can't go on
            const json & r = chosen.value().report;
            return lb_report(error_json,
                             lb_error{LB_ERR_LOAD_FAILED,
                                      "failed to load model: not enough memory: the model needs " +
                                          std::to_string(r.at("used_min_mib").get<int64_t>()) +
                                          " MiB at the smallest context (" +
                                          std::to_string(r.at("n_ctx_min").get<uint32_t>()) + " tokens), " +
                                          std::to_string(r.at("budget_mib").get<int64_t>()) + " MiB available",
                                      "insufficient_memory"});
        }
        m->ctx_fit = std::move(chosen.value().report);
        m->progress_cb = cb;
        m->progress_user = user;

        lb_model * raw = m.get();
        m->worker = std::thread(worker_main, raw);
        {
            std::unique_lock<std::mutex> lk(m->mtx);
            m->cv.wait(lk, [raw] { return raw->state != lb_model::LOADING; });
        }
        m->loading.store(false);  // no progress callbacks once this returns: `user` may be gone
        if (m->state == lb_model::FAILED) {
            m->worker.join();
            // m, and the model the worker loaded, are freed here
            return lb_report(error_json, lb_error{m->load_status, m->load_error});
        }
        *out = m.release();
        return LB_OK;
    });
}

lb_status lb_model_info(lb_model * m, char ** out_json, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;
        if (out_json) *out_json = nullptr;
        if (!m) return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "model is NULL"});
        if (!out_json) return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "out_json is NULL"});
        {
            std::lock_guard<std::mutex> lk(m->mtx);
            if (m->closing) return lb_report(error_json, lb_error{LB_ERR_CLOSED, "the model is being freed"});
        }
        const llama_context * lctx = m->ctx_server.get_llama_context();
        const llama_model * model = llama_get_model(lctx);

        char desc[kDescSize] = {0};
        llama_model_desc(model, desc, sizeof(desc));

        json metadata = json::object();
        const int32_t n_meta = llama_model_meta_count(model);
        for (int32_t i = 0; i < n_meta; i++) {
            metadata[meta_string(model, i, llama_model_meta_key_by_index)] =
                meta_string(model, i, llama_model_meta_val_str_by_index);
        }

        json devices = json::array();  // the devices the model was loaded on
        for (ggml_backend_dev_t dev : m->params.devices) {
            if (dev) devices.push_back(ggml_backend_dev_name(dev));
        }
        if (devices.empty()) devices.push_back("CPU");

        *out_json = lb_json_strdup(json{
            {"devices", devices},
            {"ctx_fit", m->ctx_fit},
            {"speculative", speculative_kind(m->params)},
            {"n_ctx", llama_n_ctx(lctx)},
            {"n_ctx_train", llama_model_n_ctx_train(model)},
            {"n_params", llama_model_n_params(model)},
            {"size", llama_model_size(model)},
            {"desc", desc},
            {"metadata", metadata},
            {"props", model_props(m)},
        });
        return LB_OK;
    });
}

void lb_model_free(lb_model * m) {
    if (!m) return;
    lb_model_cancel_all_requests(m);

    // start_loop() sets its running flag on entry, so a terminate() that lands before it would be lost
    // (server-queue.cpp start_loop/terminate): repeat until the loop has exited
    std::unique_lock<std::mutex> lk(m->mtx);
    while (!m->loop_exited) {
        lk.unlock();
        m->ctx_server.terminate();
        lk.lock();
        m->cv.wait_for(lk, kTerminateRetry, [m] { return m->loop_exited; });
    }
    lk.unlock();
    m->worker.join();
    delete m;  // the handle lb_model_load released from its unique_ptr; the C API hands it back here
#if defined(__ANDROID__)
    // bionic's allocator keeps the freed weights and KV cache (about the model's size) for reuse instead of
    // returning them; an app that closes a model expects that memory back (findings F49)
    mallopt(M_PURGE, 0);
#endif
}

}  // extern "C"
