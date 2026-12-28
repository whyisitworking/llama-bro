// Host tests for the C API. One executable; argv[1] names the test. Each test runs in its
// own process (ctest), so process-wide runtime state starts fresh.
#include "llamabro.h"
#include "config.h"

#include "chat.h"
#include "common.h"
#include "fit.h"
#include "speculative.h"
#include "ggml-backend.h"
#include "gguf.h"
#include "server-queue.h"

#include <cerrno>
#include <cstdio>
#include <sys/resource.h>
#include <dlfcn.h>
#include <cstdlib>
#include <algorithm>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <mutex>
#include <thread>
#include <vector>
#include <cstring>
#include <functional>
#include <future>
#include <fstream>
#include <map>
#include <sstream>
#include <cmath>
#include <regex>
#include <string>
#include <filesystem>
#include <fstream>
#include <unistd.h>
#include <fcntl.h>
#include <iterator>
#ifdef __APPLE__
#include <mach/mach.h>
#endif

#include "base64.hpp"

#define LB_CHECK(cond)                                                                                                 \
    do {                                                                                                               \
        if (!(cond)) {                                                                                                 \
            std::fprintf(stderr, "%s:%d: check failed: %s\n", __FILE__, __LINE__, #cond);                              \
            std::exit(1);                                                                                              \
        }                                                                                                              \
    } while (0)

static std::string env_or(const char * name, const std::string & fallback) {
    const char * v = std::getenv(name);
    return v && *v ? v : fallback;
}

static std::string runtime_config(const char * log_level = "warn") {
    return json{{"backend_dir", env_or("LB_BACKEND_DIR", "")}, {"log_level", log_level}}.dump();
}

static void init_runtime() {
    char * err = nullptr;
    const lb_status st = lb_runtime_init(runtime_config().c_str(), &err);
    if (st != LB_OK) std::fprintf(stderr, "lb_runtime_init: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_OK);
}

// Where the large test models are: LB_MODELS_DIR, else ~/Downloads (as check.sh)
static std::string models_dir() {
    const char * home = std::getenv("HOME");
    return env_or("LB_MODELS_DIR", std::string(home ? home : "") + "/Downloads");
}

static std::string test_model() {
    const std::string path = env_or("LB_TEST_MODEL", models_dir() + "/Qwen3.5-4B-Q4_K_M.gguf");
    if (FILE * f = std::fopen(path.c_str(), "rb")) {
        std::fclose(f);
    } else {
        std::fprintf(stderr, "test model not found at %s: set LB_TEST_MODEL to a GGUF file\n", path.c_str());
        std::exit(1);
    }
    return path;
}

static std::string test_dflash() {
    const char * home = std::getenv("HOME");
    const std::string path =
        env_or("LB_TEST_DFLASH", std::string(home ? home : "") + "/llamabro-models/Qwen3.5-4B-DFlash-Q8_0.gguf");
    if (FILE * f = std::fopen(path.c_str(), "rb")) {
        std::fclose(f);
    } else {
        std::fprintf(stderr, "DFlash draft not found at %s: set LB_TEST_DFLASH to its GGUF file\n", path.c_str());
        std::exit(1);
    }
    return path;
}

// Loads the test model with `extra` merged into the config. Fails the test on error.
static lb_model * load_test_model(const json & extra = json::object()) {
    init_runtime();
    json cfg = {{"model_path", test_model()}};
    for (const auto & item : extra.items()) cfg[item.key()] = item.value();
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st = lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err);
    if (st != LB_OK) std::fprintf(stderr, "lb_model_load: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_OK);
    LB_CHECK(model != nullptr);
    return model;
}

static json model_info(lb_model * model) {
    char * s = nullptr;
    char * err = nullptr;
    LB_CHECK(lb_model_info(model, &s, &err) == LB_OK);
    LB_CHECK(s != nullptr && err == nullptr);
    json info = json::parse(s);
    lb_string_free(s);
    return info;
}

// ---------------------------------------------------------------------------------------------
// runtime
// ---------------------------------------------------------------------------------------------

static void runtime_init_twice_same_config_ok() {
    char * err = nullptr;
    LB_CHECK(lb_runtime_init(runtime_config().c_str(), &err) == LB_OK);
    LB_CHECK(err == nullptr);
    LB_CHECK(lb_runtime_init(runtime_config().c_str(), &err) == LB_OK);
    LB_CHECK(err == nullptr);
}

static void runtime_init_different_config_fails() {
    char * err = nullptr;
    LB_CHECK(lb_runtime_init(runtime_config("warn").c_str(), &err) == LB_OK);
    LB_CHECK(lb_runtime_init(runtime_config("error").c_str(), &err) == LB_ERR_ALREADY_INITIALIZED);
    LB_CHECK(err != nullptr);
    LB_CHECK(json::parse(err).contains("error"));
    lb_string_free(err);
}

static void devices_lists_cpu() {
    init_runtime();
    char * s = lb_runtime_devices();
    LB_CHECK(s != nullptr);
    const json devices = json::parse(s);
    lb_string_free(s);
    LB_CHECK(devices.is_array());
    bool has_cpu = false;
    for (const auto & d : devices) has_cpu = has_cpu || d.value("type", "") == "cpu";
    LB_CHECK(has_cpu);
}

static int count_devices_of_type(const char * type) {
    char * s = lb_runtime_devices();
    LB_CHECK(s != nullptr);
    const json devices = json::parse(s);
    lb_string_free(s);
    int n = 0;
    for (const auto & d : devices) n += d.value("type", "") == type ? 1 : 0;
    return n;
}

// A failed init (no CPU backend in backend_dir) leaves the runtime retryable: a later init with a good config
// succeeds and registers exactly one CPU backend.
static void runtime_init_retry_after_failure() {
    char * err = nullptr;
    const std::string bad = json{{"backend_dir", "/nonexistent-llamabro-backends"}, {"log_level", "warn"}}.dump();
    const lb_status st = lb_runtime_init(bad.c_str(), &err);
    std::fprintf(stderr, "bad init: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_ERR_INTERNAL);
    LB_CHECK(err != nullptr);
    lb_string_free(err);
    init_runtime();
    LB_CHECK(count_devices_of_type("cpu") == 1);
    lb_model_free(load_test_model());
}

// Backends come only from the bridge's own list: ggml's directory scan and GGML_BACKEND_PATH must not add
// any (an app's process must not be steered by environment variables, as in config.cpp).
static void backend_path_env_ignored() {
    const std::string dir = env_or("LB_BACKEND_DIR", "");
    LB_CHECK(!dir.empty());
    // a CPU variant file of this host's build (apple_m1 on a Mac, haswell on x86 and so on): honoured, the variable
    // would load it beside the one the score picks and add a second CPU device
    std::vector<std::string> variants;
    for (const auto & e : std::filesystem::directory_iterator(dir)) {
        const std::string name = e.path().filename().string();
        if (name.rfind("libggml-cpu-", 0) == 0) variants.push_back(e.path().string());
    }
    LB_CHECK(!variants.empty());
    std::sort(variants.begin(), variants.end());
    const std::string other = variants.front();
    setenv("GGML_BACKEND_PATH", other.c_str(), 1);
    init_runtime();
    LB_CHECK(count_devices_of_type("cpu") == 1);
}

// The app's logger runs outside the bridge's lock: it may log or swap the logger itself without deadlocking,
// and llama's inference threads don't queue behind it.
static std::atomic<int> g_log_calls{0};
static void swap_logger_inside_callback(void *, lb_log_level, const char *) {
    g_log_calls++;
    lb_runtime_set_log(nullptr, nullptr);  // re-enters the bridge from inside the callback
}

// A file that exists but isn't a GGUF; the caller removes it.
static std::string junk_file() {
    char path[] = "/tmp/lb-junk-XXXXXX";
    const int fd = mkstemp(path);
    LB_CHECK(fd >= 0);
    FILE * f = fdopen(fd, "w");
    std::fputs("not a model", f);
    std::fclose(f);
    return path;
}

// lb_runtime_set_log returns only once calls of the old callback on other threads have returned, so the caller may
// free the old `user` (JNI deletes its global reference). The callback stays busy after it is let go: a set_log that
// didn't wait would see it unfinished.
static std::atomic<bool> g_slow_entered{false};
static std::atomic<bool> g_slow_release{false};
static std::atomic<bool> g_slow_finished{false};
static void slow_logger(void *, lb_log_level, const char *) {
    if (g_slow_entered.exchange(true)) return;  // only the first call is slow
    while (!g_slow_release.load()) std::this_thread::yield();
    std::this_thread::sleep_for(std::chrono::milliseconds(50));
    g_slow_finished = true;
}

static void set_log_waits_for_calls_on_other_threads() {
    init_runtime();
    lb_runtime_set_log(slow_logger, nullptr);
    const std::string junk = junk_file();
    std::thread loader([&] {
        lb_model * model = nullptr;
        char * err = nullptr;
        const json cfg = {{"model_path", junk}, {"n_ctx", 512}};
        lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err);
        lb_string_free(err);
    });
    while (!g_slow_entered.load()) std::this_thread::yield();
    bool finished_at_return = false;
    std::thread swapper([&] {
        lb_runtime_set_log(nullptr, nullptr);
        finished_at_return = g_slow_finished.load();
    });
    g_slow_release = true;
    swapper.join();
    loader.join();
    std::remove(junk.c_str());
    LB_CHECK(finished_at_return);
}

static void log_callback_can_reenter() {
    init_runtime();
    lb_runtime_set_log(swap_logger_inside_callback, nullptr);
    lb_model * model = nullptr;
    char * err = nullptr;
    // n_ctx fixed: skips the GGUF header read, so llama itself logs the failed load
    const std::string junk = junk_file();
    const json cfg = {{"model_path", junk}, {"n_ctx", 512}};
    LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err) == LB_ERR_LOAD_FAILED);
    lb_string_free(err);
    std::remove(junk.c_str());
    LB_CHECK(g_log_calls.load() >= 1);
}

static void version_names_build() {
    LB_CHECK(std::string(lb_version()) == "llamabro " LB_TEST_VERSION " llama.cpp " LB_TEST_LLAMA_BUILD);
}

// ---------------------------------------------------------------------------------------------
// model load, info, free
// ---------------------------------------------------------------------------------------------

static void model_load_auto_ctx() {
    lb_model * model = load_test_model();
    const json info = model_info(model);
    const int n_ctx = info.at("n_ctx").get<int>();
    const int n_ctx_train = info.at("n_ctx_train").get<int>();
    LB_CHECK(n_ctx == std::min(8192, n_ctx_train));
    LB_CHECK(!info.at("metadata").value("general.architecture", "").empty());
    LB_CHECK(info.at("props").at("total_slots").get<int>() == 1);
    lb_model_free(model);
}

// ContextSize's cap is per slot (as upstream's fit): two slots get twice the context, each slot the cap
static void auto_ctx_cap_is_per_slot() {
    lb_model * model = load_test_model(json{{"n_parallel", 2}, {"n_ctx_cap", 2048}});
    const json info = model_info(model);
    LB_CHECK(info.at("n_ctx").get<int>() == 2 * std::min(2048, info.at("n_ctx_train").get<int>()));
    LB_CHECK(info.at("props").at("total_slots").get<int>() == 2);
    lb_model_free(model);
}

// build-info.cmake must describe the llama.cpp submodule, not the repo the copy sits in (F24)
static void props_build_info_names_llama_build() {
    lb_model * model = load_test_model({{"n_ctx", 512}});
    const std::string build_info = model_info(model).at("props").value("build_info", "");
    std::fprintf(stderr, "build_info: %s\n", build_info.c_str());
    LB_CHECK(build_info.find(LB_TEST_LLAMA_BUILD) != std::string::npos);
    LB_CHECK(build_info.find(LB_TEST_LLAMA_COMMIT) != std::string::npos);
    lb_model_free(model);
}

// A config lb_parse_model_config refuses: the caller's mistake (LB_ERR_INVALID_ARG), with no code; its message
static std::string config_refusal(const json & cfg) {
    common_params p;
    const lb_result<void> parsed = lb_parse_model_config(cfg, p);
    LB_CHECK(!parsed.ok());
    LB_CHECK(parsed.error().status == LB_ERR_INVALID_ARG && parsed.error().code == nullptr);
    return parsed.error().message;
}

static void config_defaults_applied() {
    common_params p;
    LB_CHECK(lb_parse_model_config(json{{"model_path", "x"}}, p).ok());
    LB_CHECK(p.model.path == "x");
    LB_CHECK(p.n_parallel == 1);
    LB_CHECK(p.cache_ram_mib == 1024);
    LB_CHECK(p.n_ctx_checkpoints == 8);
    LB_CHECK(p.n_batch == 512);
    LB_CHECK(p.n_ubatch == 512);
    LB_CHECK(p.ctx_shift == false);
    LB_CHECK(p.sleep_idle_seconds == -1);
    LB_CHECK(p.load_mode == LLAMA_LOAD_MODE_NONE);  // F58, D30
    // no device given is CPU only, never llama.cpp's "every GPU" default (F32)
    LB_CHECK(p.devices.size() == 1 && p.devices[0] == nullptr);
    LB_CHECK(p.mmproj_use_gpu == false);
    LB_CHECK(p.fit_params == false);  // context and placement are explicit (D33)
}

static void mmproj_device_overrides_the_model_device() {
    // upstream's -mmdev: absent follows the model's device; "none" is the CPU; a CPU device name is refused
    init_runtime();  // the CPU backend registered, so "CPU" is refused as a CPU device, not as an unknown one
    common_params p;
    LB_CHECK(lb_parse_model_config(json{{"model_path", "x"}, {"mmproj_device", "none"}}, p).ok());
    LB_CHECK(p.mmproj_use_gpu == false && p.mmproj_device == nullptr);
    LB_CHECK(config_refusal(json{{"model_path", "x"}, {"mmproj_device", "CPU"}}) == "invalid mmproj_device: CPU");
    LB_CHECK(config_refusal(json{{"model_path", "x"}, {"mmproj_device", "NoSuchDevice"}}) ==
             "invalid mmproj_device: NoSuchDevice");
    LB_CHECK(config_refusal(json{{"model_path", "x"}, {"mmproj_device", ""}}) ==
             "mmproj_device must be \"none\" or a device name");
}

static void model_load_missing_file_fails() {
    init_runtime();
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st =
        lb_model_load(json{{"model_path", "/nonexistent.gguf"}}.dump().c_str(), nullptr, nullptr, &model, &err);
    LB_CHECK(st == LB_ERR_LOAD_FAILED);
    LB_CHECK(model == nullptr);
    LB_CHECK(err != nullptr && std::strstr(err, "\"error\"") != nullptr);
    LB_CHECK(json::parse(err).value("code", "") == "file_not_found");
    lb_string_free(err);
}

// llama.cpp only logs why; the error carries its line (F51), with or without an app logger, and with no code
static void model_load_bad_file_has_reason() {
    init_runtime();
    const std::string junk = junk_file();
    for (const char * ctx : {"auto", "fixed"}) {
        lb_model * model = nullptr;
        char * err = nullptr;
        json cfg = {{"model_path", junk}};
        if (std::string(ctx) == "fixed") cfg["n_ctx"] = 512;
        LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err) == LB_ERR_LOAD_FAILED);
        const json e = json::parse(err);
        std::fprintf(stderr, "%s: %s\n", ctx, e.dump().c_str());
        LB_CHECK(e.at("error").get<std::string>().find("invalid magic") != std::string::npos);
        LB_CHECK(!e.contains("code"));
        lb_string_free(err);
    }
    std::remove(junk.c_str());
}

static void model_load_unknown_key_fails() {
    init_runtime();
    lb_model * model = nullptr;
    char * err = nullptr;
    const json cfg = {{"model_path", test_model()}, {"n_ctxx", 1}};
    LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(model == nullptr);
    LB_CHECK(err != nullptr && std::strstr(err, "n_ctxx") != nullptr);
    lb_string_free(err);
}

static void model_free_right_after_load() {
    for (int i = 0; i < 3; i++) {
        lb_model * model = load_test_model({{"n_ctx", 512}});
        lb_model_free(model);
    }
}

// lb_model_free stops the server's loop by asking once, also when the worker has not reached start_loop() yet. That
// rests on the queue keeping a stop asked before its loop starts (upstream #33901, in the pin since b13151; D271).
// Before it, start_loop() set the running flag again and this loop would wait for tasks: the second terminate() below
// then ends it, so the check fails instead of the test hanging.
static void queue_keeps_a_stop_asked_before_its_loop() {
    server_queue queue;
    queue.on_new_task([](server_task &&, bool) { return true; });
    queue.on_update_slots([] {});
    queue.terminate();
    std::future<void> loop = std::async(std::launch::async, [&queue] { queue.start_loop(); });
    const bool returned = loop.wait_for(std::chrono::seconds(5)) == std::future_status::ready;
    if (!returned) queue.terminate();
    loop.get();
    LB_CHECK(returned);
}

// A load stops when its progress callback returns false (D67, F145): LB_ERR_CANCELLED, nothing returned, and the
// callback is not called again. The same file then loads normally, so the stopped load left nothing behind.
struct load_stopper {
    float stop_past;  // stop at the first call whose progress is past this
    std::vector<float> seen;
};

static constexpr float kNeverStop = 2.0f;  // progress never passes 1

static bool load_stopper_cb(void * user, float progress) {
    auto * s = static_cast<load_stopper *>(user);
    s->seen.push_back(progress);
    return progress <= s->stop_past;
}

static lb_status load_with_stopper(load_stopper & s, lb_model ** model, char ** err,
                                   const json & extra = json::object()) {
    json cfg = {{"model_path", test_model()}, {"n_ctx", 512}};
    for (const auto & item : extra.items()) cfg[item.key()] = item.value();
    return lb_model_load(cfg.dump().c_str(), load_stopper_cb, &s, model, err);
}

// llama.cpp logs "cancelled model load" (src/llama.cpp, llama_model_load_from_file) only when the progress callback
// made it stop reading weights, which only patch 0003's hook can do; the bridge's own check after the load can't
static std::atomic<bool> g_weight_read_aborted{false};
static void watch_for_aborted_read(void *, lb_log_level, const char * text) {
    if (text && std::strstr(text, "cancelled model load")) g_weight_read_aborted = true;
}

// read_aborted: whether the stop must end the weight read itself, or arrives after it (and the bridge frees the model)
static void check_load_stops(float stop_past, bool read_aborted, const json & extra = json::object()) {
    char * init_err = nullptr;
    // llama logs it at info, which common/log.cpp counts as trace: only "debug" lets it through
    LB_CHECK(lb_runtime_init(runtime_config("debug").c_str(), &init_err) == LB_OK);
    lb_runtime_set_log(watch_for_aborted_read, nullptr);
    load_stopper s{stop_past, {}};
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st = load_with_stopper(s, &model, &err, extra);
    std::fprintf(stderr, "status %d after %zu progress calls, last %.3f\n", st, s.seen.size(),
                 s.seen.empty() ? -1.0f : s.seen.back());
    LB_CHECK(st == LB_ERR_CANCELLED);
    LB_CHECK(model == nullptr);
    LB_CHECK(err != nullptr && std::strstr(err, "model load cancelled"));
    lb_string_free(err);
    err = nullptr;
    LB_CHECK(!s.seen.empty());
    LB_CHECK(s.seen.back() > stop_past);  // the call that said stop was the last one
    for (size_t i = 0; i + 1 < s.seen.size(); i++) LB_CHECK(s.seen[i] <= stop_past);
    LB_CHECK(g_weight_read_aborted.load() == read_aborted);

    load_stopper keep{kNeverStop, {}};
    LB_CHECK(load_with_stopper(keep, &model, &err) == LB_OK);
    LB_CHECK(model != nullptr);
    lb_model_free(model);
}

static void load_stops_when_progress_says_false() {
    check_load_stops(-0.5f, true);  // every progress is past -0.5: the first call stops
}

static void load_stops_midway() { check_load_stops(0.3f, true); }

// MTP loads no file: upstream reports its stage's 0 and 1 itself and ignores the answer, so a stop on the last tick
// arrives after every weight is read. The load finishes, then the bridge frees the model (D67)
static void load_stops_after_the_weights() { check_load_stops(0.99f, false, {{"speculative", {{"type", "mtp"}}}}); }

static void load_runs_when_progress_says_true() {
    init_runtime();
    load_stopper s{kNeverStop, {}};
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st = load_with_stopper(s, &model, &err);
    if (st != LB_OK) std::fprintf(stderr, "lb_model_load: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_OK);
    LB_CHECK(model != nullptr);
    LB_CHECK(!s.seen.empty());
    LB_CHECK(s.seen.back() == 1.0f);
    lb_model_free(model);
}

// ---------------------------------------------------------------------------------------------
// requests, streaming, cancel
// ---------------------------------------------------------------------------------------------

using clk = std::chrono::steady_clock;

// Records every callback. Thread-safe; tests wait on it.
struct collector {
    std::mutex mtx;
    std::condition_variable cv;
    std::vector<std::string> chunks;
    std::vector<int> statuses;
    std::vector<clk::time_point> t_chunks;  // arrival of each chunk
    int n_terminal = 0;
    int terminal = -1;                      // lb_event of the terminal event
    bool chunk_after_terminal = false;
    clk::time_point t_terminal;
    lb_request * free_in_callback = nullptr;  // request_free_inside_callback

    static void cb(void * user, lb_event ev, int status, const char * data, size_t len) {
        auto * c = static_cast<collector *>(user);
        lb_request * to_free = nullptr;
        {
            std::lock_guard<std::mutex> lk(c->mtx);
            if (ev == LB_EVENT_CHUNK) {
                if (c->n_terminal > 0) c->chunk_after_terminal = true;
                c->chunks.emplace_back(data, len);
                c->statuses.push_back(status);
                c->t_chunks.push_back(clk::now());
            } else {
                LB_CHECK(data == nullptr);
                c->n_terminal++;
                c->terminal = ev;
                c->t_terminal = clk::now();
                to_free = c->free_in_callback;
            }
        }
        if (to_free) lb_request_free(to_free);
        c->cv.notify_all();
    }

    void wait_chunks(size_t n) {
        std::unique_lock<std::mutex> lk(mtx);
        LB_CHECK(cv.wait_for(lk, std::chrono::seconds(120), [&] { return chunks.size() >= n || n_terminal > 0; }));
        LB_CHECK(chunks.size() >= n);
    }
    // waits for n chunks that contain needle
    void wait_chunks_containing(const std::string & needle, size_t n) {
        std::unique_lock<std::mutex> lk(mtx);
        const auto count = [&] {
            size_t k = 0;
            for (const auto & ch : chunks) k += ch.find(needle) != std::string::npos;
            return k;
        };
        LB_CHECK(cv.wait_for(lk, std::chrono::seconds(120), [&] { return count() >= n || n_terminal > 0; }));
        LB_CHECK(count() >= n);
    }
    // median gap between consecutive chunks that contain needle (all chunks when it is empty), in ms
    double median_gap_ms(const std::string & needle = "") {
        std::lock_guard<std::mutex> lk(mtx);
        std::vector<clk::time_point> ts;
        for (size_t i = 0; i < chunks.size(); i++) {
            if (needle.empty() || chunks[i].find(needle) != std::string::npos) ts.push_back(t_chunks[i]);
        }
        std::vector<double> gaps;
        for (size_t i = 1; i < ts.size(); i++) {
            gaps.push_back(std::chrono::duration<double, std::milli>(ts[i] - ts[i - 1]).count());
        }
        LB_CHECK(!gaps.empty());
        std::sort(gaps.begin(), gaps.end());
        return gaps[gaps.size() / 2];
    }
    size_t chunk_count() {
        std::lock_guard<std::mutex> lk(mtx);
        return chunks.size();
    }
    void wait_terminal() {
        std::unique_lock<std::mutex> lk(mtx);
        LB_CHECK(cv.wait_for(lk, std::chrono::seconds(300), [&] { return n_terminal > 0; }));
    }
};

// deterministic chat body: temperature 0, seed 1, no thinking
static json chat_body(const std::string & user, int max_tokens, bool stream) {
    json msg = json::object();
    msg["role"] = "user";
    msg["content"] = user;
    json messages = json::array();
    messages.push_back(msg);
    json kwargs = json::object();
    kwargs["enable_thinking"] = false;
    json body = json::object();
    body["messages"] = messages;
    body["max_tokens"] = max_tokens;
    body["temperature"] = 0;
    body["seed"] = 1;
    body["stream"] = stream;
    body["chat_template_kwargs"] = kwargs;
    return body;
}

static std::string long_prompt(int approx_tokens) {
    std::string s = "Repeat nothing. ";
    for (int i = 0; i < approx_tokens / 10; i++) s += "The quick brown fox jumps over the lazy dog. ";
    return s;
}

static lb_request * start(lb_model * m, const char * endpoint, const json & body, collector & c) {
    const std::string b = body.dump();
    lb_request * req = nullptr;
    char * err = nullptr;
    const lb_status st = lb_model_request(m, endpoint, nullptr, b.data(), b.size(), collector::cb, &c, &req, &err);
    LB_CHECK(st == LB_OK);
    LB_CHECK(req != nullptr && err == nullptr);
    return req;
}

// concatenated choices[0].delta.content of an SSE stream
static std::string stream_content(const std::vector<std::string> & chunks) {
    std::string out;
    for (const auto & ch : chunks) {
        size_t pos = 0;
        while ((pos = ch.find("data: ", pos)) != std::string::npos) {
            const size_t end = ch.find("\n\n", pos);
            const std::string payload =
                ch.substr(pos + 6, end == std::string::npos ? std::string::npos : end - pos - 6);
            pos = end == std::string::npos ? ch.size() : end;
            if (payload == "[DONE]") continue;
            const json j = json::parse(payload);
            if (!j.contains("choices") || j.at("choices").empty()) continue;
            const json & delta = j.at("choices").at((size_t) 0).value("delta", json::object());
            if (delta.contains("content") && delta.at("content").is_string())
                out += delta.at("content").get<std::string>();
        }
    }
    return out;
}

static void chat_nonstream_ok() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = start(m, "chat", chat_body("Say hi", 8, false), c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE && c.n_terminal == 1);
    LB_CHECK(c.chunks.size() == 1 && c.statuses[0] == 200);
    const json body = json::parse(c.chunks[0]);
    LB_CHECK(!body.at("choices").at((size_t) 0).at("message").value("content", "").empty());
    lb_request_free(req);
    lb_model_free(m);
}

static void chat_stream_ends_with_done_marker() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = start(m, "chat", chat_body("Say hi", 8, true), c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE && c.n_terminal == 1);
    LB_CHECK(!c.chunks.empty());
    for (const auto & ch : c.chunks) LB_CHECK(ch.rfind("data: ", 0) == 0);
    LB_CHECK(c.chunks.back() == "data: [DONE]\n\n");
    LB_CHECK(!c.chunk_after_terminal);
    lb_request_free(req);
    lb_model_free(m);
}

// Cancel latency is bounded by the stream's own pace, not by milliseconds: a loaded machine slows the decode and the
// cancel alike. Nothing reaches the caller after a cancel (request.cpp drops it), so the chunks after it say nothing.
static void cancel_during_decode() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = start(m, "chat", chat_body("Write a long story about a dragon.", 512, true), c);
    c.wait_chunks(8);
    const double token_ms = c.median_gap_ms();
    const auto t_cancel = clk::now();
    lb_request_cancel(req);
    lb_request_cancel(req);  // idempotent
    c.wait_terminal();
    const double dt = std::chrono::duration<double, std::milli>(c.t_terminal - t_cancel).count();
    std::fprintf(stderr, "cancel -> terminal: %.0f ms, a token every %.0f ms\n", dt, token_ms);
    LB_CHECK(c.terminal == LB_EVENT_CANCELLED && c.n_terminal == 1);
    LB_CHECK(dt <= 5 * token_ms + 50);
    lb_request_free(req);
    lb_model_free(m);
}

// A cancel before the first result: the request still ends cancelled, once, and writes nothing.
static void cancel_before_first_result() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = start(m, "chat", chat_body(long_prompt(3000), 16, true), c);
    lb_request_cancel(req);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_CANCELLED && c.n_terminal == 1);
    LB_CHECK(c.chunks.empty());
    lb_request_free(req);
    lb_model_free(m);
}

// Typed chat always sends return_progress: each n_batch pass then yields a result, so the stream sees the
// cancel after one pass instead of at the 1 s polling tick (F23). Small batches keep a pass well under the tick
// (512 tokens of the 4B take about 6 s on a laptop CPU, longer than the tick, which would then always win). Progress
// chunks prove the prefill is under way and give the pass length; the bound, two passes, is under the tick unless the
// machine is so loaded that a pass outlasts it, and then the tick ends the stream inside the bound anyway.
static void cancel_during_prefill_with_progress() {
    lb_model * m = load_test_model({{"n_batch", 16}, {"n_ubatch", 16}});
    collector c;
    json body = chat_body(long_prompt(3000), 16, true);
    body["return_progress"] = true;
    lb_request * req = start(m, "chat", body, c);
    c.wait_chunks_containing("prompt_progress", 3);
    const double pass_ms = c.median_gap_ms("prompt_progress");
    const auto t_cancel = clk::now();
    lb_request_cancel(req);
    c.wait_terminal();
    const double dt = std::chrono::duration<double, std::milli>(c.t_terminal - t_cancel).count();
    std::fprintf(stderr, "cancel -> terminal: %.0f ms, a pass every %.0f ms\n", dt, pass_ms);
    LB_CHECK(c.terminal == LB_EVENT_CANCELLED && c.n_terminal == 1);
    LB_CHECK(stream_content(c.chunks).empty());
    LB_CHECK(dt <= 2 * pass_ms + 50);
    lb_request_free(req);
    lb_model_free(m);
}

static void context_exceeded_returns_counts() {
    lb_model * m = load_test_model({{"n_ctx", 256}});
    collector c;
    lb_request * req = start(m, "chat", chat_body(long_prompt(400), 8, false), c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE);
    LB_CHECK(c.chunks.size() == 1 && c.statuses[0] == 400);
    const json err = json::parse(c.chunks[0]).at("error");
    LB_CHECK(err.value("type", "") == "exceed_context_size_error");
    LB_CHECK(err.at("n_prompt_tokens").get<int>() > err.at("n_ctx").get<int>());
    lb_request_free(req);
    lb_model_free(m);
}

static void unknown_endpoint_invalid_arg() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = nullptr;
    char * err = nullptr;
    LB_CHECK(lb_model_request(m, "nope", nullptr, "{}", 2, collector::cb, &c, &req, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(err != nullptr && json::parse(err).at("error") == "unknown endpoint \"nope\"");
    lb_string_free(err);
    // refused before any request thread exists, so nothing can call back later
    LB_CHECK(req == nullptr);
    LB_CHECK(c.chunks.empty() && c.n_terminal == 0);
    lb_model_free(m);
}

static void two_requests_one_slot_both_complete() {
    lb_model * m = load_test_model();
    const json a = chat_body("Name three colors.", 24, true);
    const json b = chat_body("Name three animals.", 24, true);
    std::string alone_a, alone_b;
    for (int i = 0; i < 2; i++) {
        collector c;
        lb_request * req = start(m, "chat", i == 0 ? a : b, c);
        c.wait_terminal();
        LB_CHECK(c.terminal == LB_EVENT_DONE);
        (i == 0 ? alone_a : alone_b) = stream_content(c.chunks);
        lb_request_free(req);
    }
    collector ca, cb;
    lb_request * ra = start(m, "chat", a, ca);
    lb_request * rb = start(m, "chat", b, cb);
    ca.wait_terminal();
    cb.wait_terminal();
    LB_CHECK(ca.terminal == LB_EVENT_DONE && cb.terminal == LB_EVENT_DONE);
    LB_CHECK(!alone_a.empty() && !alone_b.empty());
    LB_CHECK(stream_content(ca.chunks) == alone_a);
    LB_CHECK(stream_content(cb.chunks) == alone_b);
    lb_request_free(ra);
    lb_request_free(rb);
    lb_model_free(m);
}

static void model_free_with_inflight_request() {
    lb_model * m = load_test_model();
    collector c;
    lb_request * req = start(m, "chat", chat_body("Write a long story about a dragon.", 512, true), c);
    c.wait_chunks(3);
    lb_model_free(m);
    {
        std::lock_guard<std::mutex> lk(c.mtx);
        LB_CHECK(c.n_terminal == 1 && c.terminal == LB_EVENT_CANCELLED);
    }
    lb_request_cancel(req);  // safe after the model is gone
    lb_request_free(req);
}

static void request_free_inside_callback() {
    lb_model * m = load_test_model();
    collector c;
    {
        std::lock_guard<std::mutex> lk(c.mtx);  // set before the request can finish
        lb_request * req = start(m, "chat", chat_body("Say hi", 4, true), c);
        c.free_in_callback = req;
    }
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE);
    lb_model_free(m);
}

// ---------------------------------------------------------------------------------------------
// Optional backends, loaded by name, never failing the runtime
// ---------------------------------------------------------------------------------------------

static lb_status init_with_backends(const json & backends, char ** err) {
    json cfg = json::parse(runtime_config());
    cfg["backends"] = backends;
    return lb_runtime_init(cfg.dump().c_str(), err);
}

// one entry of the runtime config's "backends"
static json backend_entry(const std::string & name, const std::string & file,
                          const std::map<std::string, std::string> & env = {}) {
    json b = json::object();
    b["name"] = name;
    b["files"] = json::array({file});
    if (!env.empty()) {
        json e = json::object();
        for (const auto & kv : env) e[kv.first] = kv.second;
        b["env"] = e;
    }
    return b;
}

static json one(const json & entry) {
    json list = json::array();
    list.push_back(entry);
    return list;
}

static json runtime_backends() {
    char * s = lb_runtime_backends();
    LB_CHECK(s != nullptr);
    json out = json::parse(s);
    lb_string_free(s);
    return out;
}

static json backend_named(const json & list, const std::string & name) {
    for (const auto & b : list) {
        if (b.value("name", "") == name) return b;
    }
    std::fprintf(stderr, "no backend %s in %s\n", name.c_str(), list.dump().c_str());
    std::exit(1);
}

static void backends_empty_before_init() { LB_CHECK(runtime_backends() == json::array()); }

static void optional_backend_failure_is_reported() {
    char * err = nullptr;
    LB_CHECK(init_with_backends(one(backend_entry("missing", "libllamabro-ggml-nonexistent.so")), &err) == LB_OK);
    LB_CHECK(err == nullptr);
    const json list = runtime_backends();
    LB_CHECK(list.size() == 2);
    LB_CHECK(list[0].value("name", "") == "cpu");
    const json cpu = backend_named(list, "cpu");
    LB_CHECK(cpu.at("loaded") == true);
    LB_CHECK(cpu.at("error").is_null());
    LB_CHECK(cpu.at("devices") == json::array({"CPU"}));
    const json missing = backend_named(list, "missing");
    LB_CHECK(missing.at("loaded") == false);
    LB_CHECK(missing.at("error").is_string());
    const std::string reason = missing.at("error").get<std::string>();
    LB_CHECK(reason.find("libllamabro-ggml-nonexistent.so") != std::string::npos);
    LB_CHECK(reason.find("dlopen") != std::string::npos);  // the linker's own reason, from ggml's log line
    LB_CHECK(missing.at("devices") == json::array());
    // CPU still loads and serves a model
    lb_model * model = nullptr;
    LB_CHECK(lb_model_load(json{{"model_path", test_model()}}.dump().c_str(), nullptr, nullptr, &model, &err) == LB_OK);
    lb_model_free(model);
}

static void backend_init_failure_is_reported() {
    char * err = nullptr;
    LB_CHECK(init_with_backends(one(backend_entry("test", LB_TEST_BACKEND_FILE, {{"LB_TEST_BACKEND_FAIL", "1"}})),
                                &err) == LB_OK);
    const json test = backend_named(runtime_backends(), "test");
    LB_CHECK(test.at("loaded") == false);
    LB_CHECK(test.at("error").get<std::string>().find("returned NULL") != std::string::npos);
    LB_CHECK(count_devices_of_type("cpu") == 1);
}

static void backend_env_set_before_load() {
    char * err = nullptr;
    LB_CHECK(init_with_backends(
                 one(backend_entry("test", LB_TEST_BACKEND_FILE, {{"LB_TEST_BACKEND_VALUE", "seen-by-init"}})), &err) ==
             LB_OK);
    const json test = backend_named(runtime_backends(), "test");
    LB_CHECK(test.at("loaded") == true);
    LB_CHECK(test.at("error").is_null());
    LB_CHECK(test.at("devices") == json::array());
    // the library stays loaded (ggml's registry holds it): ask it what its ggml_backend_init saw
    const std::string path = env_or("LB_BACKEND_DIR", "") + "/" + LB_TEST_BACKEND_FILE;
    void * h = dlopen(path.c_str(), RTLD_NOW | RTLD_NOLOAD);
    LB_CHECK(h != nullptr);
    auto seen = reinterpret_cast<const char * (*) (void)>(dlsym(h, "lb_test_backend_seen"));
    LB_CHECK(seen != nullptr);
    LB_CHECK(std::string(seen()) == "seen-by-init");
    dlclose(h);
}

// ---------------------------------------------------------------------------------------------
// A device that stops answering (F250, F251; patches 0010 and 0011)
// ---------------------------------------------------------------------------------------------

// The test backend, loaded; what it returns reports one stall, as the NPU's backend does after its reset
static void (*init_with_stalling_device())() {
    char * err = nullptr;
    LB_CHECK(init_with_backends(one(backend_entry("test", LB_TEST_BACKEND_FILE)), &err) == LB_OK);
    void * h = dlopen((env_or("LB_BACKEND_DIR", "") + "/" + LB_TEST_BACKEND_FILE).c_str(), RTLD_NOW | RTLD_NOLOAD);
    LB_CHECK(h != nullptr);
    auto stall = reinterpret_cast<void (*)()>(dlsym(h, "lb_test_backend_stall"));
    LB_CHECK(stall != nullptr);
    dlclose(h);  // ggml's registry holds it
    return stall;
}

static lb_status load_on_initialized(lb_progress_cb cb, void * user, lb_model ** out, std::string & error,
                                     json config = json::object()) {
    char * err = nullptr;
    config["model_path"] = test_model();
    const lb_status st = lb_model_load(config.dump().c_str(), cb, user, out, &err);
    error = err ? json::parse(err).at("error").get<std::string>() : "";
    lb_string_free(err);
    return st;
}

static json last_error(const collector & c) {
    LB_CHECK(!c.chunks.empty());
    const std::string & last = c.chunks.back();
    const size_t at = last.find('{');
    LB_CHECK(at != std::string::npos);
    const json j = json::parse(last.substr(at, last.rfind('}') + 1 - at));
    LB_CHECK(j.contains("error"));
    return j.at("error");
}

static json chat_reply(lb_model * m, const json & body) {
    collector c;
    lb_request * req = start(m, "chat", body, c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE && c.statuses[0] == 200);
    lb_request_free(req);
    return json::parse(c.chunks.at(0));
}

static std::string reply_text(const json & reply) {
    return reply.at("choices").at((size_t) 0).at("message").value("content", "");
}

// The reply that was running ends with an error naming the device, and the same model answers the next request as it
// did before, from nothing the stalled pass left behind.
static void device_stall_fails_the_reply() {
    auto stall = init_with_stalling_device();
    lb_model * m = nullptr;
    std::string error;
    LB_CHECK(load_on_initialized(nullptr, nullptr, &m, error) == LB_OK);
    const json question = chat_body("Name three colors.", 24, false);
    const std::string before = reply_text(chat_reply(m, question));
    LB_CHECK(!before.empty());

    collector c;
    lb_request * req = start(m, "chat", chat_body("Write a long story about a dragon.", 512, true), c);
    c.wait_chunks(8);
    stall();
    c.wait_terminal();
    const json e = last_error(c);
    LB_CHECK(e.value("type", "") == "device_error");
    LB_CHECK(e.value("message", "") == "LBTEST0 stopped answering and was reset");
    lb_request_free(req);

    const json after = chat_reply(m, question);
    LB_CHECK(reply_text(after) == before);
    LB_CHECK(after.at("timings").at("cache_n").get<int>() == 0);
    lb_model_free(m);
}

// The wait for a prompt batch can happen after its request has gone: the next request isn't failed for it, and what it
// left in the slot isn't reused.
static void device_stall_between_requests_is_not_reused() {
    auto stall = init_with_stalling_device();
    lb_model * m = nullptr;
    std::string error;
    LB_CHECK(load_on_initialized(nullptr, nullptr, &m, error) == LB_OK);
    const json question = chat_body("Name three colors.", 24, false);
    const std::string before = reply_text(chat_reply(m, question));
    stall();
    const json after = chat_reply(m, question);
    LB_CHECK(reply_text(after) == before);
    LB_CHECK(after.at("timings").at("cache_n").get<int>() == 0);
    lb_model_free(m);
}

// A slot whose prompt the device never finished is saved as empty, not with a state that isn't its tokens'.
static void device_stall_before_a_slot_save() {
    auto stall = init_with_stalling_device();
    const std::filesystem::path dir = std::filesystem::temp_directory_path() / ("lb-stall-" + std::to_string(getpid()));
    std::filesystem::create_directories(dir);
    lb_model * m = nullptr;
    std::string error;
    LB_CHECK(load_on_initialized(nullptr, nullptr, &m, error, {{"slot_save_path", dir.string() + "/"}}) == LB_OK);
    const auto save = [&]() -> json {
        collector c;
        lb_request * req = nullptr;
        const std::string body = json{{"filename", "slot.bin"}}.dump();
        LB_CHECK(lb_model_request(m, "slots_action", R"({"id_slot":"0","action":"save"})", body.data(), body.size(),
                                  collector::cb, &c, &req, nullptr) == LB_OK);
        c.wait_terminal();
        lb_request_free(req);
        LB_CHECK(c.statuses.back() == 200);
        return json::parse(c.chunks.back());
    };
    LB_CHECK(!reply_text(chat_reply(m, chat_body("Name three colors.", 24, false))).empty());
    LB_CHECK(save().at("n_saved").get<int>() > 0);
    stall();
    LB_CHECK(save().at("n_saved").get<int>() == 0);
    lb_model_free(m);
    std::filesystem::remove_all(dir);
}

// The warm-up's result isn't read, so only the count says it never came; the next load works.
static void device_stall_while_loading_fails_the_load() {
    static void (*stall)() = nullptr;
    static bool stalled = false;
    stall = init_with_stalling_device();
    lb_model * m = nullptr;
    std::string error;
    const lb_progress_cb cb = [](void *, float) -> bool {
        if (!stalled) stall();
        stalled = true;
        return true;
    };
    LB_CHECK(load_on_initialized(cb, nullptr, &m, error) == LB_ERR_LOAD_FAILED);
    LB_CHECK(m == nullptr && stalled);
    LB_CHECK(error.find("LBTEST0 stopped answering") != std::string::npos);
    LB_CHECK(load_on_initialized(nullptr, nullptr, &m, error) == LB_OK);
    LB_CHECK(!reply_text(chat_reply(m, chat_body("Say hi", 8, false))).empty());
    lb_model_free(m);
}

static void runtime_init_twice_same_config_with_backends_ok() {
    char * err = nullptr;
    const json backends = one(backend_entry("test", LB_TEST_BACKEND_FILE));
    LB_CHECK(init_with_backends(backends, &err) == LB_OK);
    LB_CHECK(init_with_backends(backends, &err) == LB_OK);
    LB_CHECK(err == nullptr);
    LB_CHECK(runtime_backends().size() == 2);  // cpu and test, not loaded twice
    LB_CHECK(init_with_backends(json::array(), &err) == LB_ERR_ALREADY_INITIALIZED);
    lb_string_free(err);
}

static void backends_config_invalid() {
    std::vector<json> bad;
    bad.push_back(json("x"));           // not an array
    bad.push_back(json::array({"x"}));  // an entry that isn't an object
    json no_name = backend_entry("a", "a.so");
    no_name.erase("name");
    bad.push_back(one(no_name));
    json files_string = backend_entry("a", "a.so");
    files_string["files"] = "a.so";
    bad.push_back(one(files_string));
    json empty_files = backend_entry("a", "a.so");
    empty_files["files"] = json::array();
    bad.push_back(one(empty_files));
    json env_number = backend_entry("a", "a.so");
    json e = json::object();
    e["K"] = 1;
    env_number["env"] = e;
    bad.push_back(one(env_number));
    json extra = backend_entry("a", "a.so");
    extra["extra"] = 1;
    bad.push_back(one(extra));
    bad.push_back(one(backend_entry("cpu", "a.so")));  // "cpu" is the built-in backend
    json dup = json::array();
    dup.push_back(backend_entry("a", "a.so"));
    dup.push_back(backend_entry("a", "b.so"));
    bad.push_back(dup);
    for (const json & b : bad) {
        char * err = nullptr;
        const lb_status st = init_with_backends(b, &err);
        if (st != LB_ERR_INVALID_ARG) std::fprintf(stderr, "accepted: %s\n", b.dump().c_str());
        LB_CHECK(st == LB_ERR_INVALID_ARG);
        LB_CHECK(err != nullptr);
        lb_string_free(err);
    }
    LB_CHECK(runtime_backends() == json::array());  // nothing initialised
}

// ---------------------------------------------------------------------------------------------
// Explicit devices
// ---------------------------------------------------------------------------------------------

static void model_devices_default_is_cpu() {
    lb_model * model = load_test_model();
    LB_CHECK(model_info(model).at("devices") == json::array({"CPU"}));
    lb_model_free(model);
}

static void model_devices_empty_is_cpu_and_no_scan() {
    // a backend named by GGML_BACKEND_PATH would be loaded by ggml's scan; with devices set, no load may scan (F35)
    const std::string dir = env_or("LB_BACKEND_DIR", "");
    setenv("GGML_BACKEND_PATH", (dir + "/" + LB_TEST_BACKEND_FILE).c_str(), 1);
    json extra = json::object();
    extra["devices"] = json::array();
    extra["n_gpu_layers"] = 0;
    lb_model * model = load_test_model(extra);
    LB_CHECK(model_info(model).at("devices") == json::array({"CPU"}));
    lb_model_free(model);
    LB_CHECK(ggml_backend_reg_count() == 1);  // only our CPU backend: no scan loaded the test backend behind our back
}

static void model_devices_invalid_names_fail() {
    init_runtime();
    for (const char * name : {"NOPE0", "CPU"}) {  // unknown, and the CPU itself (as parse_device_list)
        json cfg = {{"model_path", test_model()}};
        cfg["devices"] = json::array({name});
        lb_model * model = nullptr;
        char * err = nullptr;
        const lb_status st = lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err);
        LB_CHECK(st == LB_ERR_INVALID_ARG);
        LB_CHECK(model == nullptr);
        LB_CHECK(err != nullptr && std::strstr(err, name) != nullptr);
        lb_string_free(err);
    }
}

// ---------------------------------------------------------------------------------------------
// Automatic context fitted to a memory budget (D33)
// ---------------------------------------------------------------------------------------------

static common_params parsed_test_config() {
    common_params p;
    LB_CHECK(lb_parse_model_config(json{{"model_path", test_model()}}, p).ok());
    return p;
}

// lb_fit_auto_ctx's report for a budget the model fits
static json fitted(common_params & p, int64_t budget_bytes, uint32_t n_ctx_cap = 0) {
    const lb_result<ctx_choice> fit = lb_fit_auto_ctx(p, budget_bytes, n_ctx_cap);
    LB_CHECK(fit.ok() && fit.value().fits);
    return fit.value().report;
}

static void auto_ctx_fits_budget() {
    init_runtime();
    constexpr int64_t MiB = 1024 * 1024;
    // huge budget: the training context
    common_params p = parsed_test_config();
    json report = fitted(p, 1024 * 1024 * MiB);
    const uint32_t n_train = report.at("n_ctx_train").get<uint32_t>();
    LB_CHECK(p.n_ctx == (int32_t) n_train);
    const int64_t used_min = report.at("used_min_mib").get<int64_t>(),
                  used_max = report.at("used_max_mib").get<int64_t>();
    LB_CHECK(used_min > 0 && used_max > used_min);
    // half way between the two measurements: in between, aligned to 256
    common_params q = parsed_test_config();
    fitted(q, (used_min + (used_max - used_min) / 2) * MiB);
    LB_CHECK(q.n_ctx > 4096 && q.n_ctx < (int32_t) n_train && q.n_ctx % 256 == 0);
    // a ceiling (ContextSize.Auto's 16384, D34) bounds it however much memory there is
    common_params c = parsed_test_config();
    report = fitted(c, 1024 * 1024 * MiB, 16384);
    LB_CHECK(c.n_ctx == 16384);
    LB_CHECK(report.at("n_ctx_cap").get<uint32_t>() == 16384);
    // less than the minimum context needs: an answer that it doesn't fit, not a smaller context, and not an error
    // (D213); the context is left unset, the report has the minimum's numbers
    common_params r = parsed_test_config();
    const int32_t unset = r.n_ctx;
    const lb_result<ctx_choice> short_of = lb_fit_auto_ctx(r, (used_min - 1) * MiB);
    LB_CHECK(short_of.ok() && !short_of.value().fits);
    LB_CHECK(r.n_ctx == unset);
    LB_CHECK(short_of.value().report.at("used_min_mib").get<int64_t>() == used_min);
    LB_CHECK(short_of.value().report.at("budget_mib").get<int64_t>() == used_min - 1);
    LB_CHECK(!short_of.value().report.contains("n_ctx"));
}

static void auto_ctx_budget_load_and_insufficient_error() {
    init_runtime();
    // a budget just above what the minimum context needs gives about that context, and the model loads with it
    common_params p = parsed_test_config();
    const json report = fitted(p, 1024LL * 1024 * 1024 * 1024);
    const int64_t used_min = report.at("used_min_mib").get<int64_t>();
    json extra = json::object();
    extra["memory_budget_mib"] = used_min + 16;
    lb_model * model = load_test_model(extra);
    const json info = model_info(model);
    LB_CHECK(info.at("ctx_fit").at("n_ctx").get<int>() == info.at("n_ctx").get<int>());
    LB_CHECK(info.at("n_ctx").get<int>() >= 4096 && info.at("n_ctx").get<int>() < 8192);
    lb_model_free(model);
    // a budget below it: LB_ERR_LOAD_FAILED with code insufficient_memory, nothing allocated
    json cfg = {{"model_path", test_model()}};
    cfg["memory_budget_mib"] = used_min / 2;
    lb_model * none = nullptr;
    char * e = nullptr;
    LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &none, &e) == LB_ERR_LOAD_FAILED);
    LB_CHECK(none == nullptr);
    LB_CHECK(json::parse(e).value("code", "") == "insufficient_memory");
    lb_string_free(e);
}

// ---------------------------------------------------------------------------------------------
// MTP only where the model has a head
// ---------------------------------------------------------------------------------------------

static bool has_mtp(const common_params & p) {
    return std::find(p.speculative.types.begin(), p.speculative.types.end(), COMMON_SPECULATIVE_TYPE_DRAFT_MTP) !=
           p.speculative.types.end();
}

// ---------------------------------------------------------------------------------------------
// D35: n-gram speculation (ngram-mod with upstream's --spec-default values), alone or before MTP (F72)
// ---------------------------------------------------------------------------------------------

static void ngram_config_maps_to_ngram_mod() {
    common_params alone;
    LB_CHECK(
        lb_parse_model_config(json{{"model_path", test_model()}, {"speculative", {{"type", "ngram"}}}}, alone).ok());
    // --spec-type appends to upstream's default list ({none}), as llama-server does with the same flag
    LB_CHECK(std::find(alone.speculative.types.begin(), alone.speculative.types.end(),
                       COMMON_SPECULATIVE_TYPE_NGRAM_MOD) != alone.speculative.types.end());
    LB_CHECK(!has_mtp(alone));
    LB_CHECK(alone.speculative.ngram_mod.n_match == 24);
    LB_CHECK(alone.speculative.ngram_mod.n_min == 48);
    LB_CHECK(alone.speculative.ngram_mod.n_max == 64);

    common_params with_mtp;
    LB_CHECK(lb_parse_model_config(
                 json{{"model_path", test_model()}, {"speculative", {{"type", "ngram"}, {"mtp_n_max", 4}}}}, with_mtp)
                 .ok());
    LB_CHECK(std::find(with_mtp.speculative.types.begin(), with_mtp.speculative.types.end(),
                       COMMON_SPECULATIVE_TYPE_NGRAM_MOD) != with_mtp.speculative.types.end());
    LB_CHECK(has_mtp(with_mtp));
    LB_CHECK(with_mtp.speculative.draft.n_max == 4);
    LB_CHECK(with_mtp.speculative.ngram_mod.n_max == 64);  // MTP's limit doesn't cap the n-gram drafts

    LB_CHECK(config_refusal(json{{"model_path", test_model()}, {"speculative", {{"type", "ngram"}, {"n_max", 4}}}}) ==
             "unknown config key: speculative.n_max");
}

// a reply that copies its prompt: the case n-grams are for. Greedy output must not change.
static std::pair<std::string, int> ngram_copy_reply(lb_model * m) {
    std::string text;
    for (int i = 1; i <= 12; i++)
        text += "Line " + std::to_string(i) + ": the build copies libllama.so into the jniLibs folder for arm64-v8a. ";
    collector c;
    lb_request * req =
        start(m, "chat", chat_body("Repeat the following text exactly, and nothing else:\n\n" + text, 160, false), c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE && c.chunks.size() == 1 && c.statuses[0] == 200);
    const json body = json::parse(c.chunks[0]);
    lb_request_free(req);
    return {body.at("choices").at((size_t) 0).at("message").value("content", ""),
            body.at("timings").value("draft_n_accepted", 0)};
}

static void ngram_drafts_and_keeps_the_reply() {
    lb_model * plain = load_test_model();
    const auto off = ngram_copy_reply(plain);
    lb_model_free(plain);
    lb_model * ngram = load_test_model(json{{"speculative", {{"type", "ngram"}}}});
    const auto on = ngram_copy_reply(ngram);
    LB_CHECK(model_info(ngram).at("speculative") == "none");  // "speculative" names MTP only
    lb_model_free(ngram);
    LB_CHECK(off.second == 0);
    LB_CHECK(on.second > 0);
    LB_CHECK(on.first == off.first);
}

// ---------------------------------------------------------------------------------------------
// A separate DFlash draft model and its memory projection (D41)
// ---------------------------------------------------------------------------------------------

static json dflash_config() {
    return {{"model_path", test_model()}, {"draft_path", test_dflash()}, {"speculative", {{"type", "dflash"}}}};
}

static void dflash_config_maps_to_draft_dflash() {
    common_params p;
    LB_CHECK(lb_parse_model_config(dflash_config(), p).ok());
    LB_CHECK(std::find(p.speculative.types.begin(), p.speculative.types.end(), COMMON_SPECULATIVE_TYPE_DRAFT_DFLASH) !=
             p.speculative.types.end());
    LB_CHECK(p.speculative.draft.mparams.path == test_dflash());
    LB_CHECK(p.speculative.draft.n_max == 15);
    LB_CHECK(p.flash_attn_type == LLAMA_FLASH_ATTN_TYPE_ENABLED);
}

static void dflash_without_draft_fails() {
    LB_CHECK(config_refusal(json{{"model_path", test_model()}, {"speculative", {{"type", "dflash"}}}}) ==
             "speculative.type dflash needs draft_path");
}

static void draft_path_without_dflash_fails() {
    LB_CHECK(config_refusal(json{{"model_path", test_model()}, {"draft_path", test_dflash()}}) ==
             "draft_path needs speculative.type dflash");
    LB_CHECK(config_refusal(json{{"model_path", test_model()},
                                 {"draft_path", test_dflash()},
                                 {"speculative", {{"type", "mtp"}}}}) == "draft_path needs speculative.type dflash");
}

static void dflash_missing_file_is_file_not_found() {
    init_runtime();
    json cfg = dflash_config();
    cfg["draft_path"] = "/nonexistent-dflash.gguf";
    lb_model * model = nullptr;
    char * err = nullptr;
    LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err) == LB_ERR_LOAD_FAILED);
    LB_CHECK(model == nullptr);
    LB_CHECK(json::parse(err).value("code", "") == "file_not_found");
    lb_string_free(err);
}

static void dflash_loads_and_drafts() {
    json config = dflash_config();
    config["n_ctx"] = 4096;
    lb_model * model = load_test_model(config);
    LB_CHECK(model_info(model).at("speculative") == "dflash");
    collector c;
    const std::string document = "The document lists backends CUDA for NVIDIA GPUs, Metal for Apple GPUs, and ";
    const std::string instruction =
        "List every backend the document above describes as a JSON array of objects "
        "with the keys \"name\", \"cmake_flag\" and \"platforms\" (an array of strings). Output only the JSON.";
    json body = chat_body(document + "\n\n" + instruction, 64, false);
    body["seed"] = 42;
    lb_request * req = start(model, "chat", body, c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE && c.chunks.size() == 1 && c.statuses[0] == 200);
    const json response = json::parse(c.chunks[0]);
    LB_CHECK(!response.at("choices").at((size_t) 0).at("message").value("content", "").empty());
    LB_CHECK(response.at("timings").value("draft_n", 0) > 0);
    lb_request_free(req);
    lb_model_free(model);
}

static void fit_counts_the_draft() {
    init_runtime();
    constexpr int64_t MiB = 1024 * 1024;
    const int64_t huge_budget = 1024LL * 1024 * 1024 * 1024;
    common_params plain = parsed_test_config();
    const json plain_report = fitted(plain, huge_budget);
    common_params draft;
    LB_CHECK(lb_parse_model_config(dflash_config(), draft).ok());
    const json draft_report = fitted(draft, huge_budget);
    FILE * f = std::fopen(test_dflash().c_str(), "rb");
    LB_CHECK(f != nullptr);
    LB_CHECK(std::fseek(f, 0, SEEK_END) == 0);
    const int64_t draft_size_mib = std::ftell(f) / MiB;
    std::fclose(f);
    LB_CHECK(draft_report.at("used_min_mib").get<int64_t>() >=
             plain_report.at("used_min_mib").get<int64_t>() + (draft_size_mib * 9 / 10));
    LB_CHECK(draft_report.at("draft_mib_min").get<int64_t>() > 0);
    std::fprintf(stderr, "fit min: plain=%lld MiB, with draft=%lld MiB, draft=%lld MiB\n",
                 (long long) plain_report.at("used_min_mib").get<int64_t>(),
                 (long long) draft_report.at("used_min_mib").get<int64_t>(),
                 (long long) draft_report.at("draft_mib_min").get<int64_t>());
}

// D293: a DFlash draft shares its target's compute buffers on the CPU, so the estimate counts them once, as upstream's
// fit does; before, it added the draft's own compute buffers as well. The old count is rebuilt here from upstream's
// measurement of the draft alone, paired with a target probe as the bridge pairs it.
static void fit_counts_shared_draft_compute_once() {
    init_runtime();
    constexpr uint32_t n_ctx = 4096;
    common_params p;
    LB_CHECK(lb_parse_model_config(dflash_config(), p).ok());
    int64_t draft_bytes = 0;
    lb_measure_ctx(p, n_ctx, nullptr, &draft_bytes);

    llama_model_params mparams = common_model_params_to_llama(p);
    mparams.no_alloc = true;
    mparams.load_mode = LLAMA_LOAD_MODE_NONE;
    llama_context_params cparams = common_context_params_to_llama(p);
    cparams.n_ctx = n_ctx;
    llama_model_ptr target(llama_model_load_from_file(p.model.path.c_str(), mparams));
    LB_CHECK(target != nullptr);
    llama_context_ptr target_ctx(llama_init_from_model(target.get(), cparams));
    LB_CHECK(target_ctx != nullptr);
    common_params p_dft = common_base_params_to_speculative(p);
    llama_model_params dft_mparams = common_model_params_to_llama(p_dft);
    llama_context_params dft_cparams = common_context_params_to_llama(p_dft);
    dft_cparams.n_ctx = n_ctx;
    dft_cparams.n_rs_seq = 0;
    dft_cparams.ctx_other = target_ctx.get();
    int64_t alone = 0;
    int64_t alone_compute = 0;
    for (const auto & row : common_fit_measure(p_dft.model.get_paths(), &dft_mparams, &dft_cparams, nullptr, nullptr,
                                               GGML_LOG_LEVEL_ERROR)) {
        alone += static_cast<int64_t>(row.model + row.context + row.compute);
        alone_compute += static_cast<int64_t>(row.compute);
    }
    std::fprintf(stderr, "draft at %u: counted %lld bytes, alone %lld, its compute %lld\n", n_ctx,
                 (long long) draft_bytes, (long long) alone, (long long) alone_compute);
    LB_CHECK(alone_compute > 0);
    LB_CHECK(draft_bytes < alone);
    LB_CHECK(draft_bytes >= alone - alone_compute);
}

// The process's peak memory in MiB, and the peak compressed: the most of it the host's compressor ever held at once
// (task_vm_info's compressed_peak, a lifetime peak, not the amount at the footprint's peak). On macOS the footprint
// ledger's peak, not ru_maxrss: macOS compresses resident pages when the host is short of memory, and they leave the
// resident set but stay in the footprint, so the peak RSS drifted from 5,081 to 5,781 MiB between runs and fell to
// 4,558 under pressure (F160). The weights are read into memory, not mapped (F58), so the footprint holds them. Linux
// has no compressor by default; its peak RSS stays.
struct peak_memory {
    double mib;
    double compressed_mib;
};

static peak_memory measure_peak_memory() {
    rusage usage{};
    LB_CHECK(getrusage(RUSAGE_SELF, &usage) == 0);
#ifdef __APPLE__
    constexpr double MiB = 1024.0 * 1024.0;
    task_vm_info_data_t info{};
    mach_msg_type_number_t count = TASK_VM_INFO_COUNT;
    LB_CHECK(task_info(mach_task_self(), TASK_VM_INFO, (task_info_t) &info, &count) == KERN_SUCCESS);
    LB_CHECK(count >= TASK_VM_INFO_REV3_COUNT);  // the revision that added ledger_phys_footprint_peak
    std::fprintf(stderr, "peak RSS %.0f MiB, peak footprint %.0f MiB, peak compressed %.0f MiB\n",
                 (double) usage.ru_maxrss / MiB, (double) info.ledger_phys_footprint_peak / MiB,
                 (double) info.compressed_peak / MiB);
    return {(double) info.ledger_phys_footprint_peak / MiB, (double) info.compressed_peak / MiB};
#else
    return {(double) usage.ru_maxrss / 1024.0, 0.0};  // KiB on Linux
#endif
}

// The projection against a real load (F90): the process's peak memory after loading Qwen3.5 and
// the DFlash draft at 4096 tokens and answering once. Measured 5,793 projected vs 5,587-5,770 MiB peak footprint
// at b12352 (1.00-1.04, F160; F90's lb-run run peaked at 5,576 RSS). Since b12479 the load's staging buffer gives
// its pages back on Apple as soon as it is freed, so the peak is 5,150 MiB (1.125, F164). The target's recurrent
// state counted twice (+754 MiB) would give about 1.27, above the bound. Since D293 the draft's compute buffers, which
// share the target's, count once: 4,565 projected against a 4,390 MiB peak at b13458 (1.04). Under heavy host
// pressure the footprint can still drop (F160). Runs alone in its process.
static void dflash_fit_matches_load_rss() {
    init_runtime();
    common_params draft;
    LB_CHECK(lb_parse_model_config(dflash_config(), draft).ok());
    const json report = fitted(draft, 1024LL * 1024 * 1024 * 1024);
    const double projected = (double) report.at("used_min_mib").get<int64_t>();
    json config = dflash_config();
    config["n_ctx"] = 4096;
    lb_model * model = load_test_model(config);
    collector c;
    lb_request * req = start(model, "chat", chat_body("Say hello in five words.", 16, false), c);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE);
    const peak_memory peak = measure_peak_memory();
    const double ratio = projected / peak.mib;
    std::fprintf(stderr, "dflash fit: projected %.0f MiB, peak %.0f MiB, ratio %.3f\n", projected, peak.mib, ratio);
    if ((ratio < 0.95 || ratio > 1.20) && peak.compressed_mib > peak.mib / 10) {
        std::fprintf(stderr,
                     "the host was short of memory: a peak of %.0f MiB of this process compressed, which can "
                     "hide pages from the footprint too (F160); run it again on a quiet machine\n",
                     peak.compressed_mib);
    }
    LB_CHECK(ratio >= 0.95 && ratio <= 1.20);
    lb_request_free(req);
    lb_model_free(model);
}

// ---------------------------------------------------------------------------------------------
// Load-time features (F69): KV-cache type, embeddings and rerank, LoRA. Same models and checks as upstream's
// tools/server/tests/unit/test_embedding.py, test_rerank.py and test_lora.py (sdk/scripts/fetch-test-models.sh).
// ---------------------------------------------------------------------------------------------

static std::string upstream_test_model(const char * file) {
    const char * home = std::getenv("HOME");
    const std::string path =
        env_or("LB_TEST_MODELS_DIR", std::string(home ? home : "") + "/Downloads/llamabro-test") + "/" + file;
    if (FILE * f = std::fopen(path.c_str(), "rb")) {
        std::fclose(f);
    } else {
        std::fprintf(stderr, "%s not found: run sdk/scripts/fetch-test-models.sh (or set LB_TEST_MODELS_DIR)\n",
                     path.c_str());
        std::exit(1);
    }
    return path;
}

static lb_model * load_at(const std::string & path, const json & extra) {
    init_runtime();
    json cfg = extra;
    cfg["model_path"] = path;
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st = lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err);
    if (st != LB_OK) std::fprintf(stderr, "lb_model_load: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_OK);
    return model;
}

// one non-streaming request: the HTTP status and the parsed body
static std::pair<int, json> call(lb_model * m, const char * endpoint, const json & body) {
    collector c;
    lb_request * req = start(m, endpoint, body, c);
    c.wait_terminal();
    lb_request_free(req);
    std::string all;
    for (const auto & ch : c.chunks) all += ch;
    return {c.statuses.empty() ? 0 : c.statuses.front(), json::parse(all)};
}

static void load_features_parsed() {
    common_params p;
    json cfg = {{"model_path", "x"}, {"kv_cache_type", "q8_0"}, {"embeddings", true}, {"pooling", "mean"}};
    cfg["lora"] = json::array({json{{"path", "/a,b:c.gguf"}, {"scale", 0.5}}, json{{"path", "/d.gguf"}}});
    LB_CHECK(lb_parse_model_config(cfg, p).ok());
    LB_CHECK(p.cache_type_k == GGML_TYPE_Q8_0 && p.cache_type_v == GGML_TYPE_Q8_0);
    LB_CHECK(p.embedding && p.pooling_type == LLAMA_POOLING_TYPE_MEAN);
    LB_CHECK(p.lora_adapters.size() == 2);
    LB_CHECK(p.lora_adapters[0].path == "/a,b:c.gguf" && p.lora_adapters[0].scale == 0.5f);  // no csv or colon parsing
    LB_CHECK(p.lora_adapters[1].scale == 1.0f);

    common_params r;
    LB_CHECK(lb_parse_model_config(json{{"model_path", "x"}, {"reranking", true}}, r).ok());
    LB_CHECK(r.embedding && r.pooling_type == LLAMA_POOLING_TYPE_RANK);  // as --reranking

    common_params d;  // defaults: f16 KV, generation, no adapters (upstream's)
    LB_CHECK(lb_parse_model_config(json{{"model_path", "x"}}, d).ok());
    LB_CHECK(d.cache_type_k == GGML_TYPE_F16 && d.cache_type_v == GGML_TYPE_F16 && !d.embedding &&
             d.lora_adapters.empty());

    const json bad[] = {
        {{"model_path", "x"}, {"kv_cache_type", "q3_k"}},
        {{"model_path", "x"}, {"pooling", "max"}},
        {{"model_path", "x"}, {"embeddings", "yes"}},
        {{"model_path", "x"}, {"lora", json{{"path", "/a"}}}},
        {{"model_path", "x"}, {"lora", json::array({json{{"path", "/a"}, {"alpha", 1}}})}},
        {{"model_path", "x"}, {"lora", json::array({json{{"scale", 1}}})}},
    };
    for (const auto & b : bad) LB_CHECK(!config_refusal(b).empty());
}

static void embeddings_mean_pooling() {  // test_embedding_pooling_mean
    lb_model * m = load_at(upstream_test_model("bge-small-f16.gguf"),
                           json{{"embeddings", true}, {"pooling", "mean"}, {"n_ctx", 512}});
    auto [status, body] = call(m, "embeddings", json{{"input", "I believe the meaning of life is"}});
    LB_CHECK(status == 200);
    LB_CHECK(body.at("data").size() == 1);
    const auto & e = body.at("data")[0].at("embedding");
    LB_CHECK(e.size() > 1);
    double sq = 0;
    for (const auto & x : e) sq += x.get<double>() * x.get<double>();
    LB_CHECK(std::abs(sq - 1) < 1e-3);  // normalized
    lb_model_free(m);
}

static void embeddings_off_by_default() {  // the gate F69 found: a chat model loaded as before refuses
    lb_model * m = load_at(upstream_test_model("stories15M_MOE-F16.gguf"), json{{"n_ctx", 512}});
    auto [status, body] = call(m, "embeddings", json{{"input", "hello"}});
    LB_CHECK(status == 501);
    lb_model_free(m);
}

// GGUF metadata is untrusted bytes: a name that isn't UTF-8 must come back replaced, not end the process (an
// exception from the JSON writer would cross the C API into std::terminate)
static void model_info_survives_invalid_utf8_metadata() {
    const std::string source = upstream_test_model("stories15M_MOE-F16.gguf");
    gguf_init_params options = {true, nullptr};
    gguf_context * header = gguf_init_from_file(source.c_str(), options);
    LB_CHECK(header != nullptr);
    const size_t data_offset = gguf_get_data_offset(header);
    gguf_set_val_str(header, "general.name", "stories \xff\xfe");
    std::vector<char> meta(gguf_get_meta_size(header));
    gguf_get_meta_data(header, meta.data());
    gguf_free(header);

    const auto path = std::filesystem::temp_directory_path() / ("lb-bad-utf8-" + std::to_string(getpid()) + ".gguf");
    {
        std::ifstream input(source, std::ios::binary);
        std::ofstream output(path, std::ios::binary);
        LB_CHECK(input.good() && output.good());
        output.write(meta.data(), (std::streamsize) meta.size());
        input.seekg((std::streamoff) data_offset);
        output << input.rdbuf();
    }
    lb_model * m = load_at(path.string(), json{{"n_ctx", 512}});
    const json parsed = model_info(m);
    LB_CHECK(parsed.at("metadata").at("general.name").get<std::string>().rfind("stories ", 0) == 0);
    lb_model_free(m);
    std::filesystem::remove(path);
}

static void rerank_orders_documents() {  // test_rerank
    lb_model * m =
        load_at(upstream_test_model("jina-reranker-tiny-f16.gguf"), json{{"reranking", true}, {"n_ctx", 512}});
    const json docs = json::array({
        "A machine is a physical system that uses power to apply forces and control movement to perform an action. The term is commonly applied to artificial devices, such as those employing engines or motors, but also to natural biological macromolecules, such as molecular machines.",
        "Learning is the process of acquiring new understanding, knowledge, behaviors, skills, values, attitudes, and preferences. The ability to learn is possessed by humans, non-human animals, and some machines; there is also evidence for some kind of learning in certain plants.",
        "Machine learning is a field of study in artificial intelligence concerned with the development and study of statistical algorithms that can learn from data and generalize to unseen data, and thus perform tasks without explicit instructions.",
        "Paris, capitale de la France, est une grande ville européenne et un centre mondial de l'art, de la mode, de la gastronomie et de la culture. Son paysage urbain du XIXe siècle est traversé par de larges boulevards et la Seine.",
    });
    auto [status, body] = call(m, "rerank", json{{"query", "Machine learning is"}, {"documents", docs}});
    LB_CHECK(status == 200);
    const auto & results = body.at("results");
    LB_CHECK(results.size() == 4);
    json most = results[0], least = results[0];
    for (const auto & d : results) {
        if (d.at("relevance_score").get<double>() > most.at("relevance_score").get<double>()) most = d;
        if (d.at("relevance_score").get<double>() < least.at("relevance_score").get<double>()) least = d;
    }
    LB_CHECK(most.at("index") == 2);
    LB_CHECK(least.at("index") == 3);
    lb_model_free(m);
}

static bool matches(const std::string & s, const char * re) { return std::regex_search(s, std::regex(re)); }

static void lora_scale_changes_output() {  // test_lora_per_request
    json lora = json::array({json{{"path", upstream_test_model("moe_shakespeare15M.gguf")}}});
    lb_model * m = load_at(upstream_test_model("stories15M_MOE-F16.gguf"), json{{"lora", lora}, {"n_ctx", 512}});
    const std::pair<double, const char *> cases[] = {
        {0.0, "(bright|day|many|happy)+"},
        {0.3, "(special|thing|gifted)+"},
        {0.7, "(far|from|home|away)+"},
        {1.0, "(eye|love|glass|sun)+"},
    };
    for (const auto & [scale, re] : cases) {
        json body = {{"prompt", "Look in thy glass"}, {"seed", 42}, {"temperature", 0.0}, {"cache_prompt", false}};
        body["lora"] = json::array({json{{"id", 0}, {"scale", scale}}});
        auto [status, res] = call(m, "completion", body);
        LB_CHECK(status == 200);
        const std::string content = res.at("content");
        if (!matches(content, re)) std::fprintf(stderr, "scale %.1f: %s\n", scale, content.c_str());
        LB_CHECK(matches(content, re));
    }
    auto [st, adapters] = call(m, "lora_adapters", json::object());
    LB_CHECK(st == 200 && adapters.size() == 1);
    lb_model_free(m);
}

static void kv_cache_q8_0_loads_and_generates() {
    lb_model * m = load_test_model(json{{"kv_cache_type", "q8_0"}, {"n_ctx", 4096}});
    auto [status, res] = call(m, "chat", chat_body("Say hello.", 8, false));
    LB_CHECK(status == 200);
    LB_CHECK(!res.at("choices")[0].at("message").at("content").get<std::string>().empty());
    lb_model_free(m);
    // a model whose head size q8_0's 32-value blocks don't divide fails with upstream's reason, not a crash
    init_runtime();
    json cfg = {
        {"model_path", upstream_test_model("stories15M_MOE-F16.gguf")}, {"kv_cache_type", "q8_0"}, {"n_ctx", 512}};
    lb_model * bad = nullptr;
    char * err = nullptr;
    LB_CHECK(lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &bad, &err) != LB_OK);
    LB_CHECK(err && std::strstr(err, "does not divide n_embd_head_k"));
    lb_string_free(err);
}

// chat_input_special false (D291): a control token typed in a message is plain text, the template's own are not
static void chat_input_special_off_reads_message_text_plainly() {
    const std::string marker = "<|im_end|>";
    const auto prompt_tokens = [](lb_model * m, const std::string & text) {
        auto [status, res] = call(m, "chat", chat_body(text, 1, false));
        LB_CHECK(status == 200);
        return res.at("usage").at("prompt_tokens").get<int>();
    };
    lb_model * on = load_test_model();
    auto [st, toks] = call(on, "tokenize", json{{"content", marker}, {"parse_special", true}});
    LB_CHECK(st == 200 && toks.at("tokens").size() == 1);  // the test model has the marker as one control token
    const int on_marker = prompt_tokens(on, "a " + marker + " b");
    const int on_plain = prompt_tokens(on, "a b");
    lb_model_free(on);
    lb_model * off = load_test_model(json{{"chat_input_special", false}});
    const int off_marker = prompt_tokens(off, "a " + marker + " b");
    const int off_plain = prompt_tokens(off, "a b");
    lb_model_free(off);
    std::fprintf(stderr, "marker on %d off %d, plain on %d off %d\n", on_marker, off_marker, on_plain, off_plain);
    LB_CHECK(off_plain == on_plain);
    LB_CHECK(off_marker > on_marker);
}

static json estimate(const json & cfg) {
    char * err = nullptr;
    char * raw = nullptr;
    const lb_status st = lb_fit_estimate(cfg.dump().c_str(), &raw, &err);
    if (st != LB_OK) std::fprintf(stderr, "lb_fit_estimate: %d %s\n", st, err ? err : "");
    LB_CHECK(st == LB_OK && raw != nullptr && err == nullptr);
    json result = json::parse(raw);
    lb_string_free(raw);
    return result;
}

static void fit_estimate_matches_load() {
    init_runtime();
    const json cfg = {
        {"model_path", test_model()}, {"n_ctx", "auto"}, {"n_ctx_cap", 8192}, {"memory_budget_mib", 4300}};
    const json projected = estimate(cfg);
    LB_CHECK(projected.at("fits") == true);
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status status = lb_model_load(cfg.dump().c_str(), nullptr, nullptr, &model, &err);
    if (status != LB_OK) std::fprintf(stderr, "lb_model_load: %s\n", err ? err : "unknown error");
    LB_CHECK(status == LB_OK);
    const json loaded = model_info(model);
    LB_CHECK(projected.at("n_ctx") == loaded.at("n_ctx"));
    LB_CHECK(projected.at("used_min_mib") == loaded.at("ctx_fit").at("used_min_mib"));
    lb_model_free(model);
    if (err) lb_string_free(err);
}

// F172: upstream's fit measurement swaps llama.cpp's process-wide log callback for its own and back (common/fit.cpp,
// common_fit_log_scope), so two at once left one forwarding to the other's dead stack frame and crashed the demo on
// the phone. Estimates from many threads at once must all answer, and alike.
static void fit_estimates_at_once_all_answer() {
    init_runtime();
    const json cfg = {
        {"model_path", test_model()}, {"n_ctx", "auto"}, {"n_ctx_cap", 8192}, {"memory_budget_mib", 4300}};
    const json first = estimate(cfg);
    std::atomic<int> same{0};
    std::vector<std::thread> threads;
    for (int t = 0; t < 8; t++) {
        threads.emplace_back([&] {
            for (int i = 0; i < 6; i++) {
                if (estimate(cfg).at("n_ctx") == first.at("n_ctx")) same++;
            }
        });
    }
    for (auto & t : threads) t.join();
    LB_CHECK(same.load() == 8 * 6);
}

static void fit_estimate_on_stub_equals_real() {
    init_runtime();
    const std::string downloads = models_dir() + "/";
    const std::vector<std::string> files = {
        "Qwen3.5-4B-Q4_K_M.gguf",
        "gemma-3-4b-it-qat-UD-Q4_K_XL.gguf",
        "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
    };
    const auto dir = std::filesystem::temp_directory_path() / ("llamabro-fit-estimate-" + std::to_string(getpid()));
    std::filesystem::create_directories(dir);
    for (const auto & name : files) {
        const auto source = downloads + name;
        LB_CHECK(std::filesystem::is_regular_file(source));
        gguf_init_params options = {true, nullptr};
        gguf_context * header = gguf_init_from_file(source.c_str(), options);
        LB_CHECK(header != nullptr);
        const size_t offset = gguf_get_data_offset(header);
        gguf_free(header);
        const auto stub = dir / name;
        std::ifstream input(source, std::ios::binary);
        std::ofstream output(stub, std::ios::binary);
        LB_CHECK(input.good() && output.good());
        std::vector<char> bytes(offset);
        input.read(bytes.data(), (std::streamsize) bytes.size());
        LB_CHECK(input.gcount() == (std::streamsize) bytes.size());
        output.write(bytes.data(), (std::streamsize) bytes.size());
        output.close();
        std::filesystem::resize_file(stub, std::filesystem::file_size(source));
        const json base = {{"n_ctx", "auto"}, {"n_ctx_cap", 8192}, {"memory_budget_mib", 100000}};
        json real_cfg = base;
        real_cfg["model_path"] = source;
        json stub_cfg = base;
        stub_cfg["model_path"] = stub.string();
        const json real = estimate(real_cfg);
        const json sparse = estimate(stub_cfg);
        LB_CHECK(real.at("used_min_mib") == sparse.at("used_min_mib"));
        LB_CHECK(real.at("used_max_mib") == sparse.at("used_max_mib"));
    }
    std::filesystem::remove_all(dir);
}

// ---------------------------------------------------------------------------------------------
// Attachments (D84) and transcription (F55): upstream's own audio test model (tools/server/tests/utils.py
// ServerPreset.tinylfm3omni, fetch-test-models.sh) and the committed clip (sdk/scripts/fixtures/clip.wav)
// ---------------------------------------------------------------------------------------------

int lb_attachments_live();  // request.cpp, declared in model.h

static std::string test_clip() {
    const std::string path = env_or("LB_TEST_CLIP", "");
    if (path.empty() || !std::filesystem::exists(path)) {
        std::fprintf(stderr, "test clip not found at '%s': set LB_TEST_CLIP to sdk/scripts/fixtures/clip.wav\n",
                     path.c_str());
        std::exit(1);
    }
    return path;
}

static std::vector<uint8_t> file_bytes(const std::string & path) {
    std::ifstream in(path, std::ios::binary);
    LB_CHECK(in.good());
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
}

static lb_model * load_omni() {
    return load_at(
        upstream_test_model("tinyLFM3-Omni-for-testing-Q2_K.gguf"),
        {{"mmproj_path", upstream_test_model("mmproj-tinyLFM3-Omni-for-testing-Q2_K.gguf")}, {"n_ctx", 2048}});
}

static lb_attachment att_path(const char * name, const char * mime, const std::string & path) {
    return lb_attachment{name, mime, path.c_str(), -1, nullptr, 0};
}
static lb_attachment att_fd(const char * name, const char * mime, int fd) {
    return lb_attachment{name, mime, nullptr, fd, nullptr, 0};
}
static lb_attachment att_bytes(const char * name, const char * mime, const std::vector<uint8_t> & data) {
    return lb_attachment{name, mime, nullptr, -1, data.data(), data.size()};
}

static lb_status start_with(lb_model * m, const char * endpoint, const json & body,
                            const std::vector<lb_attachment> & atts, collector & c, lb_request ** req,
                            char ** err = nullptr) {
    const std::string b = body.dump();
    return lb_model_request_with(m, endpoint, nullptr, b.data(), b.size(), atts.data(), atts.size(), collector::cb, &c,
                                 req, err);
}

// one non-streaming request with attachments: the HTTP status and the parsed body
static std::pair<int, json> call_with(lb_model * m, const char * endpoint, const json & body,
                                      const std::vector<lb_attachment> & atts) {
    collector c;
    lb_request * req = nullptr;
    LB_CHECK(start_with(m, endpoint, body, atts, c, &req) == LB_OK);
    LB_CHECK(req != nullptr);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE);
    lb_request_free(req);
    std::string all;
    for (const auto & ch : c.chunks) all += ch;
    return {c.statuses.empty() ? 0 : c.statuses.front(), json::parse(all)};
}

// form fields as upstream's form-data parsing gives them: strings (server-http.cpp, convert_transcriptions_to_chatcmpl);
// reasoning left in the text, where the test model's output goes
static json transcription_form() {
    return json{{"temperature", "0"}, {"max_tokens", "16"}, {"reasoning_format", "none"}};
}

static json audio_chat(const std::string & data) {
    json parts = json::array();
    parts.push_back(json{{"type", "text"}, {"text", "What is said here?"}});
    parts.push_back(json{{"type", "input_audio"}, {"input_audio", json{{"data", data}, {"format", "wav"}}}});
    json body = chat_body("", 8, false);
    body["messages"][0]["content"] = parts;
    body["cache_prompt"] = false;
    return body;
}

static void check_400(const std::pair<int, json> & r, const std::string & needle) {
    if (r.first != 400 || r.second.dump().find(needle) == std::string::npos) {
        std::fprintf(stderr, "expected 400 with '%s', got %d %s\n", needle.c_str(), r.first, r.second.dump().c_str());
    }
    LB_CHECK(r.first == 400);
    LB_CHECK(r.second.at("error").at("type") == "invalid_request_error");
    LB_CHECK(r.second.at("error").at("message").get<std::string>().find(needle) != std::string::npos);
}

static std::string chat_text(const json & r) { return r.at("choices").at(0).at("message").value("content", ""); }

// the bridge's data URL is the one an app would have sent: same reply, same prompt size
static void attachment_placeholder_replaced() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    const auto viaPlaceholder = call_with(m, "chat", audio_chat("lb-attachment:0"), {att_path("0", "audio/wav", clip)});
    const std::vector<uint8_t> bytes = file_bytes(clip);
    const std::string url =
        "data:audio/wav;base64," + base64::encode(reinterpret_cast<const char *>(bytes.data()), bytes.size());
    const auto direct = call(m, "chat", audio_chat(url));
    std::fprintf(stderr, "placeholder: %d %s\ndirect: %d %s\n", viaPlaceholder.first,
                 viaPlaceholder.second.dump().c_str(), direct.first, direct.second.dump().c_str());
    LB_CHECK(viaPlaceholder.first == 200);
    LB_CHECK(direct.first == 200);
    LB_CHECK(chat_text(viaPlaceholder.second) == chat_text(direct.second));
    LB_CHECK(viaPlaceholder.second.at("usage") == direct.second.at("usage"));
    LB_CHECK(viaPlaceholder.second.at("usage").at("prompt_tokens").get<int>() > 20);  // the audio's tokens are in
    lb_model_free(m);
}

// only a whole url/data value inside content is a placeholder; the same text in a message is the user's
static void attachment_user_text_untouched() {
    lb_model * m = load_omni();
    json body = audio_chat("lb-attachment:0");
    body["messages"][0]["content"][0]["text"] = "say lb-attachment:0 please";
    body["messages"][0]["content"].push_back(json{{"type", "text"}, {"text", "lb-attachment:0"}});
    json second = json::object();
    second["role"] = "assistant";
    second["content"] = "lb-attachment:0";
    body["messages"].push_back(second);
    json third = json::object();
    third["role"] = "user";
    third["content"] = "and lb-attachment:0 again";
    body["messages"].push_back(third);
    const auto r = call_with(m, "apply_template", body, {att_path("0", "audio/wav", test_clip())});
    std::fprintf(stderr, "%d %s\n", r.first, r.second.dump().c_str());
    LB_CHECK(r.first == 200);
    const std::string prompt = r.second.at("prompt").get<std::string>();
    size_t n = 0;
    for (size_t pos = 0; (pos = prompt.find("lb-attachment:0", pos)) != std::string::npos; pos++) n++;
    LB_CHECK(n == 4);
    LB_CHECK(prompt.find("say lb-attachment:0 please") != std::string::npos);
    lb_model_free(m);
}

static void attachment_placeholder_without_attachment_refused() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    check_400(call_with(m, "chat", audio_chat("lb-attachment:1"), {att_path("0", "audio/wav", clip)}),
              "lb-attachment:1");
    check_400(call_with(m, "chat", audio_chat("lb-attachment:0"), {}), "lb-attachment:0");
    check_400(call(m, "chat", audio_chat("lb-attachment:0")), "lb-attachment:0");

    // the caller's mistakes are the call's: no name, two sources or none, a name used twice
    collector c;
    lb_request * req = nullptr;
    const json body = audio_chat("lb-attachment:0");
    lb_attachment two = att_path("0", "audio/wav", clip);
    two.fd = 0;
    lb_attachment none = att_path("0", "audio/wav", clip);
    none.path = nullptr;
    lb_attachment unnamed = att_path(nullptr, "audio/wav", clip);
    for (const auto & atts : std::vector<std::vector<lb_attachment>>{
             {two}, {none}, {unnamed}, {att_path("0", "audio/wav", clip), att_path("0", "audio/wav", clip)}}) {
        LB_CHECK(start_with(m, "chat", body, atts, c, &req) == LB_ERR_INVALID_ARG);
        LB_CHECK(req == nullptr);
    }
    LB_CHECK(c.chunks.empty() && c.n_terminal == 0);
    lb_model_free(m);
}

// An ADTS AAC header (MPEG-4, layer bits 00) has MP3's sync word: upstream's check passes it and its decoder then
// fails with a 500, so the bridge refuses it first, as a bad request.
static void attachment_adts_aac_refused() {
    lb_model * m = load_omni();
    const std::vector<uint8_t> adts = {0xFF, 0xF1, 0x50, 0x80, 0x02, 0x1F, 0xFC,
                                       0x21, 0x00, 0x49, 0x90, 0x02, 0x19, 0x00};
    check_400(call_with(m, "chat", audio_chat("lb-attachment:0"), {att_bytes("0", "audio/aac", adts)}),
              "WAV, MP3 or FLAC");
    check_400(call_with(m, "transcriptions", transcription_form(), {att_bytes("file", "audio/wav", adts)}),
              "WAV, MP3 or FLAC");
    lb_model_free(m);
}

// A clip of one sample: upstream asserted on it and aborted the app's process until #34578 (b13338, D290), and now
// fails the request instead. The model stays usable after it.
static std::vector<uint8_t> one_sample_wav() {
    std::vector<uint8_t> w;
    const auto put = [&w](uint32_t v, int n) {
        for (int i = 0; i < n; i++) w.push_back(static_cast<uint8_t>(v >> (8 * i)));
    };
    const auto tag = [&w](const char * t) { w.insert(w.end(), t, t + 4); };
    tag("RIFF");
    put(36 + 2, 4);
    tag("WAVE");
    tag("fmt ");
    put(16, 4);
    put(1, 2);          // PCM
    put(1, 2);          // mono
    put(16000, 4);      // sample rate
    put(16000 * 2, 4);  // byte rate
    put(2, 2);          // block align
    put(16, 2);         // bits per sample
    tag("data");
    put(2, 4);
    put(0x1000, 2);
    return w;
}

static void attachment_one_sample_audio_fails_the_request() {
    lb_model * m = load_omni();
    const auto r = call_with(m, "chat", audio_chat("lb-attachment:0"), {att_bytes("0", "audio/wav", one_sample_wav())});
    std::fprintf(stderr, "one sample: %d %s\n", r.first, r.second.dump().c_str());
    LB_CHECK(r.first == 400);
    LB_CHECK(r.second.at("error").at("message").get<std::string>().find("tokenize") != std::string::npos);
    const auto ok = call_with(m, "chat", audio_chat("lb-attachment:0"), {att_path("0", "audio/wav", test_clip())});
    LB_CHECK(ok.first == 200);
    lb_model_free(m);
}

static void attachment_read_errors_are_400() {
    lb_model * m = load_omni();
    const auto dir = std::filesystem::temp_directory_path() / ("lb-att-" + std::to_string(getpid()));
    std::filesystem::create_directories(dir);
    const std::string text = (dir / "notes.wav").string();
    {
        std::ofstream(text) << "these are notes, not audio at all";
    }

    check_400(call_with(m, "transcriptions", transcription_form(),
                        {att_path("file", "audio/wav", (dir / "missing.wav").string())}),
              "missing.wav");
    check_400(call_with(m, "transcriptions", transcription_form(), {att_fd("file", "audio/wav", 4000)}),
              "descriptor 4000");
    check_400(call_with(m, "transcriptions", transcription_form(), {att_path("file", "audio/wav", text)}),
              "WAV, MP3 or FLAC");
    const std::vector<uint8_t> notes = file_bytes(text);
    check_400(call_with(m, "chat", audio_chat("lb-attachment:0"), {att_bytes("0", "audio/wav", notes)}),
              "WAV, MP3 or FLAC");
    // upstream's own refusal without the file (convert_transcriptions_to_chatcmpl)
    check_400(call(m, "transcriptions", transcription_form()), "No input file found");
    std::filesystem::remove_all(dir);
    lb_model_free(m);
}

// the whole response (text and token counts; it has no id or time), checked to have read the audio. The model is a
// random-weights test model (upstream's), so the text itself means nothing: equal answers are the check
static std::string transcribed(const std::pair<int, json> & r) {
    std::fprintf(stderr, "transcription: %d %s\n", r.first, r.second.dump().c_str());
    LB_CHECK(r.first == 200);
    LB_CHECK(!r.second.at("text").get<std::string>().empty());
    LB_CHECK(r.second.at("usage").at("input_tokens").get<int>() > 30);  // the prompt alone is far fewer
    // a repeat of the same request reuses the cache (F153), so the cached count is the one field that may differ
    json same = r.second;
    same["usage"].erase("input_tokens_details");
    return same.dump();
}

static void attachment_fd_read_and_left_open() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    const std::string by_path =
        transcribed(call_with(m, "transcriptions", transcription_form(), {att_path("file", "audio/wav", clip)}));

    // a seekable file: read from offset 0 with pread; the caller's offset and descriptor stay as they were
    const int fd = open(clip.c_str(), O_RDONLY);
    LB_CHECK(fd >= 0);
    LB_CHECK(lseek(fd, 100, SEEK_SET) == 100);
    LB_CHECK(transcribed(call_with(m, "transcriptions", transcription_form(), {att_fd("file", "audio/wav", fd)})) ==
             by_path);
    LB_CHECK(fcntl(fd, F_GETFD) != -1);
    LB_CHECK(lseek(fd, 0, SEEK_CUR) == 100);
    close(fd);

    // a pipe can't seek: read with read() until the writer closes it
    int p[2];
    LB_CHECK(pipe(p) == 0);
    const std::vector<uint8_t> bytes = file_bytes(clip);
    std::thread writer([&] {
        size_t off = 0;
        while (off < bytes.size()) {
            const ssize_t n = write(p[1], bytes.data() + off, bytes.size() - off);
            if (n <= 0) break;
            off += (size_t) n;
        }
        close(p[1]);
    });
    LB_CHECK(transcribed(call_with(m, "transcriptions", transcription_form(), {att_fd("file", "audio/wav", p[0])})) ==
             by_path);
    writer.join();
    LB_CHECK(fcntl(p[0], F_GETFD) != -1);
    close(p[0]);
    lb_model_free(m);
}

static void transcription_path_fd_bytes_same_text() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    const std::string by_path =
        transcribed(call_with(m, "transcriptions", transcription_form(), {att_path("file", "audio/wav", clip)}));
    const int fd = open(clip.c_str(), O_RDONLY);
    LB_CHECK(fd >= 0);
    const std::string by_fd =
        transcribed(call_with(m, "transcriptions", transcription_form(), {att_fd("file", "audio/wav", fd)}));
    close(fd);

    // the caller's bytes are copied before the call returns: scribbling over them right after changes nothing
    collector c;
    lb_request * req = nullptr;
    {
        std::vector<uint8_t> bytes = file_bytes(clip);
        LB_CHECK(start_with(m, "transcriptions", transcription_form(), {att_bytes("file", nullptr, bytes)}, c, &req) ==
                 LB_OK);
        std::fill(bytes.begin(), bytes.end(), 0);
    }
    c.wait_terminal();
    lb_request_free(req);
    std::string all;
    for (const auto & ch : c.chunks) all += ch;
    const std::string by_bytes = transcribed({c.statuses.front(), json::parse(all)});

    std::fprintf(stderr, "path '%s', fd '%s', bytes '%s'\n", by_path.c_str(), by_fd.c_str(), by_bytes.c_str());
    LB_CHECK(by_path == by_fd);
    LB_CHECK(by_path == by_bytes);
    lb_model_free(m);
}

// a request's attachment buffers are freed by its end, whether it ran, was cancelled or its model was freed
// A cancel that lands mid-decode frees the request's attachments before its terminal event. Each request streams a long
// reply (ignore_eos), and the test cancels only once chunks arrive, so the cancel, not the reply's end, ends it: the
// terminal event must be CANCELLED. A transcription holds its upload until the end; a chat's bytes are already in the
// body by the first chunk.
static void attachment_buffers_freed_on_cancel() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    const std::vector<uint8_t> bytes = file_bytes(clip);
    auto long_transcription = [] {
        json form = transcription_form();
        form["stream"] = "true";
        form["max_tokens"] = "1024";
        form["ignore_eos"] = true;
        return form;
    };
    LB_CHECK(lb_attachments_live() == 0);
    for (const char * endpoint : {"transcriptions", "chat"}) {
        const bool chat = std::strcmp(endpoint, "chat") == 0;
        json body = long_transcription();
        if (chat) {
            body = audio_chat("lb-attachment:0");
            body["stream"] = true;
            body["max_tokens"] = 1024;
            body["ignore_eos"] = true;
        }
        collector c;
        lb_request * req = nullptr;
        LB_CHECK(start_with(m, endpoint, body, {att_bytes(chat ? "0" : "file", "audio/wav", bytes)}, c, &req) == LB_OK);
        c.wait_chunks(4);
        {
            std::lock_guard<std::mutex> lk(c.mtx);
            LB_CHECK(c.n_terminal == 0);  // still decoding: the cancel below is what ends it
        }
        LB_CHECK(lb_attachments_live() == (chat ? 0 : 1));
        lb_request_cancel(req);
        c.wait_terminal();
        LB_CHECK(c.terminal == LB_EVENT_CANCELLED && c.n_terminal == 1);
        LB_CHECK(lb_attachments_live() == 0);
        lb_request_free(req);
    }
    // freeing the model cancels a transcription in flight; it ends cancelled, with its buffers freed
    collector c;
    lb_request * req = nullptr;
    LB_CHECK(start_with(m, "transcriptions", long_transcription(), {att_path("file", "audio/wav", clip)}, c, &req) ==
             LB_OK);
    c.wait_chunks(4);
    LB_CHECK(lb_attachments_live() == 1);
    lb_model_free(m);
    {
        std::lock_guard<std::mutex> lk(c.mtx);
        LB_CHECK(c.n_terminal == 1 && c.terminal == LB_EVENT_CANCELLED);
    }
    LB_CHECK(lb_attachments_live() == 0);
    lb_request_free(req);
}

static void read_fd_reads_whole_file_and_leaves_it_open() {
    init_runtime();
    const std::string clip = test_clip();
    const std::vector<uint8_t> want = file_bytes(clip);
    const int fd = open(clip.c_str(), O_RDONLY);
    LB_CHECK(fd >= 0);
    LB_CHECK(lseek(fd, 50, SEEK_SET) == 50);
    uint8_t * buf = nullptr;
    size_t len = 0;
    char * err = nullptr;
    LB_CHECK(lb_read_fd(fd, &buf, &len, &err) == LB_OK);
    LB_CHECK(err == nullptr);
    LB_CHECK(len == want.size() && std::memcmp(buf, want.data(), len) == 0);
    lb_buffer_free(buf);
    LB_CHECK(fcntl(fd, F_GETFD) != -1);
    LB_CHECK(lseek(fd, 0, SEEK_CUR) == 50);
    close(fd);

    LB_CHECK(lb_read_fd(4000, &buf, &len, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(buf == nullptr && err != nullptr);
    LB_CHECK(json::parse(err).at("error").get<std::string>().find("descriptor 4000") != std::string::npos);
    lb_string_free(err);

    // a NULL out or out_len is the caller's mistake, in the one error shape, before any read
    err = nullptr;
    LB_CHECK(lb_read_fd(0, nullptr, &len, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(err != nullptr && json::parse(err).at("error").get<std::string>() == "out is NULL");
    lb_string_free(err);
    err = nullptr;
    buf = nullptr;
    LB_CHECK(lb_read_fd(0, &buf, nullptr, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(buf == nullptr && err != nullptr);
    LB_CHECK(json::parse(err).at("error").get<std::string>() == "out_len is NULL");
    lb_string_free(err);
}

// only chat-completions routes get placeholders filled: Anthropic's source.data on /v1/messages is the caller's own,
// so the request answers exactly as without the attachment (no double data URL)
static void placeholder_untouched_on_other_routes() {
    lb_model * m = load_omni();
    const std::vector<uint8_t> bytes = file_bytes(test_clip());
    json block = json::object();
    block["type"] = "image";
    block["source"] = json{{"type", "base64"}, {"media_type", "image/png"}, {"data", "lb-attachment:0"}};
    json msg = json::object();
    msg["role"] = "user";
    msg["content"] = json::array();
    msg["content"].push_back(block);
    msg["content"].push_back(json{{"type", "text"}, {"text", "What is this?"}});
    json body = json::object();
    body["model"] = "x";
    body["max_tokens"] = 4;
    body["messages"] = json::array();
    body["messages"].push_back(msg);
    for (const char * endpoint : {"messages", "messages_count_tokens"}) {
        const auto with = call_with(m, endpoint, body, {att_bytes("0", "image/png", bytes)});
        const auto without = call(m, endpoint, body);
        std::fprintf(stderr, "%s with: %d %s\nwithout: %d %s\n", endpoint, with.first, with.second.dump().c_str(),
                     without.first, without.second.dump().c_str());
        LB_CHECK(with.first == without.first);
        if (with.first != 200) LB_CHECK(with.second == without.second);
        LB_CHECK(with.second.dump().find("Invalid uri") == std::string::npos);
    }
    lb_model_free(m);
}

// a placeholder-looking string outside messages[].content[] media fields (here a response_format schema's const, under
// a property named "content") is the caller's: the grammar makes the model write it back verbatim
static void placeholder_untouched_in_response_format() {
    lb_model * m = load_omni();
    const std::string clip = test_clip();
    json schema = json::object();
    schema["type"] = "object";
    schema["properties"] = json::object();
    schema["properties"]["content"] = json{{"const", json{{"url", "lb-attachment:0"}, {"data", "lb-attachment:0"}}}};
    schema["required"] = json::array({"content"});
    auto with_format = [&](json body) {
        json js = json::object();
        js["name"] = "r";
        js["schema"] = schema;
        body["response_format"] = json{{"type", "json_schema"}, {"json_schema", js}};
        body["max_tokens"] = 96;
        return body;
    };
    const auto via =
        call_with(m, "chat", with_format(audio_chat("lb-attachment:0")), {att_path("0", "audio/wav", clip)});
    const std::vector<uint8_t> bytes = file_bytes(clip);
    const std::string url =
        "data:audio/wav;base64," + base64::encode(reinterpret_cast<const char *>(bytes.data()), bytes.size());
    const auto direct = call(m, "chat", with_format(audio_chat(url)));
    std::fprintf(stderr, "via: %d %s\ndirect: %d %s\n", via.first, via.second.dump().c_str(), direct.first,
                 direct.second.dump().c_str());
    LB_CHECK(via.first == 200 && direct.first == 200);
    LB_CHECK(chat_text(via.second) == chat_text(direct.second));
    LB_CHECK(via.second.at("usage") == direct.second.at("usage"));
    const json reply = json::parse(chat_text(via.second));
    LB_CHECK(reply.at("content").at("url") == "lb-attachment:0");
    LB_CHECK(reply.at("content").at("data") == "lb-attachment:0");
    lb_model_free(m);
}

// embeddings read OAI content parts too (handle_embeddings_impl, tokenize_oai_content_array): a placeholder in a part's
// input_audio.data becomes the file's data URL, on both routes and in an array of entries; a plain text input that
// reads like a placeholder is the caller's
static void embeddings_placeholder_replaced() {
    lb_model * m = load_at(upstream_test_model("tinyLFM3-Omni-for-testing-Q2_K.gguf"),
                           {{"mmproj_path", upstream_test_model("mmproj-tinyLFM3-Omni-for-testing-Q2_K.gguf")},
                            {"n_ctx", 2048},
                            {"embeddings", true},
                            {"pooling", "mean"}});
    const std::string clip = test_clip();
    const std::vector<uint8_t> bytes = file_bytes(clip);
    const std::string url =
        "data:audio/wav;base64," + base64::encode(reinterpret_cast<const char *>(bytes.data()), bytes.size());
    auto entry = [](const std::string & data) {
        json parts = json::array();
        parts.push_back(json{{"type", "text"}, {"text", "a clip"}});
        parts.push_back(json{{"type", "input_audio"}, {"input_audio", json{{"data", data}, {"format", "wav"}}}});
        return json{{"content", parts}};
    };
    const auto via =
        call_with(m, "embeddings", json{{"input", entry("lb-attachment:0")}}, {att_path("0", "audio/wav", clip)});
    const auto direct = call(m, "embeddings", json{{"input", entry(url)}});
    std::fprintf(stderr, "via: %d %.200s\ndirect: %d %.200s\n", via.first, via.second.dump().c_str(), direct.first,
                 direct.second.dump().c_str());
    LB_CHECK(via.first == 200 && direct.first == 200);
    LB_CHECK(via.second.at("data") == direct.second.at("data"));
    LB_CHECK(via.second.at("usage") == direct.second.at("usage"));
    LB_CHECK(via.second.at("usage").at("prompt_tokens").get<int>() > 20);  // the audio's tokens are in

    // the native route, "content" holding an array of entries, the second one with the placeholder
    const json texts =
        json{{"content", json::array({json{{"content", json::array({json{{"type", "text"}, {"text", "x"}}})}},
                                      entry("lb-attachment:0")})}};
    const auto native = call_with(m, "embeddings_native", texts, {att_bytes("0", "audio/wav", bytes)});
    json direct_texts = texts;
    direct_texts["content"][1] = entry(url);
    const auto native_direct = call(m, "embeddings_native", direct_texts);
    LB_CHECK(native.first == 200 && native_direct.first == 200);
    LB_CHECK(native.second == native_direct.second);

    // a text input is not a media field: answered as without the attachment
    const auto text_via =
        call_with(m, "embeddings", json{{"input", "lb-attachment:0"}}, {att_path("0", "audio/wav", clip)});
    const auto text_direct = call(m, "embeddings", json{{"input", "lb-attachment:0"}});
    LB_CHECK(text_via.first == 200);
    LB_CHECK(text_via.second.at("data") == text_direct.second.at("data"));
    lb_model_free(m);
}

// ---------------------------------------------------------------------------------------------
// Prompt cache on hybrid memory with SWA layers (F153; patch 0004 until upstream's own fix in b12653, F180). tinyLFM3
// mixes full-attention, sliding-window and recurrent layers, as LFM3 does. Without the fix, llama-server restores only
// the checkpoint before the last user message, so each turn processes that whole message again (its audio too)
// ---------------------------------------------------------------------------------------------

// a user message of some 150 tokens, different every turn
static std::string user_note(int turn) {
    std::string s = "Note " + std::to_string(turn) + ", please keep it:";
    for (int i = 0; i < 40; i++) s += " item " + std::to_string(turn * 100 + i) + ",";
    return s;
}

static json conversation_body(const json & messages, int max_tokens, bool cache_prompt) {
    json body = chat_body("", max_tokens, false);
    body["messages"] = messages;
    body["cache_prompt"] = cache_prompt;
    return body;
}

// sends turns 1..n, each with a fixed reply in the history, and checks that every turn after the first reuses the
// previous prompt up to the checkpoint llama-server makes 4 tokens before its end, not just up to its last user message
static void check_cache_covers_previous_prompt(lb_model * m, const std::function<json(int)> & user_content, int n) {
    json messages = json::array();
    int prev_prompt = 0;
    for (int turn = 1; turn <= n; turn++) {
        messages.push_back(json{{"role", "user"}, {"content", user_content(turn)}});
        const auto r = call(m, "chat", conversation_body(messages, 4, true));
        LB_CHECK(r.first == 200);
        const int prompt = r.second.at("usage").at("prompt_tokens").get<int>();
        const int cached = r.second.at("timings").at("cache_n").get<int>();
        std::fprintf(stderr, "turn %d: prompt %d, cached %d (previous prompt %d)\n", turn, prompt, cached, prev_prompt);
        if (turn > 1) {
            LB_CHECK(cached >= prev_prompt - 8);
            LB_CHECK(cached < prompt);
        }
        prev_prompt = prompt;
        messages.push_back(json{{"role", "assistant"}, {"content", "Noted."}});
    }
}

// LB_TEST_LFM3_MODEL (a real LFM3 GGUF, with LB_TEST_LFM3_MMPROJ if it has an encoder) replaces the tiny model, for
// attended runs; not LB_TEST_MODEL, which check.sh always sets to the main model for the other tests
static lb_model * load_omni_long() {
    const std::string own = env_or("LB_TEST_LFM3_MODEL", "");
    if (!own.empty()) {
        json cfg = {{"n_ctx", 8192}};
        const std::string proj = env_or("LB_TEST_LFM3_MMPROJ", "");
        if (!proj.empty()) {
            cfg["mmproj_path"] = proj;
        }
        return load_at(own, cfg);
    }
    return load_at(
        upstream_test_model("tinyLFM3-Omni-for-testing-Q2_K.gguf"),
        {{"mmproj_path", upstream_test_model("mmproj-tinyLFM3-Omni-for-testing-Q2_K.gguf")}, {"n_ctx", 8192}});
}

static void hybrid_swa_cache_covers_last_message() {
    lb_model * m = load_omni_long();
    check_cache_covers_previous_prompt(m, [](int turn) { return json(user_note(turn)); }, 5);
    lb_model_free(m);
}

// a chat of short turns, under 500 tokens in all: without the patch nothing but the first token is reused, since every
// checkpoint and the live state lie within n_swa of the prompt's end, so each turn processes the whole chat again
static void hybrid_swa_cache_covers_short_chat() {
    lb_model * m = load_omni_long();
    check_cache_covers_previous_prompt(
        m, [](int turn) { return json("Short note " + std::to_string(turn) + "."); }, 12);
    lb_model_free(m);
}

// the live state: when the previous prompt and its reply are both a prefix of the new prompt, llama-server goes on from
// the slot's own memory, with no checkpoint. Without the patch that is refused by the same SWA threshold. Raw completions
// of token arrays make the reply part of the prefix exactly
static void hybrid_swa_cache_reuses_live_state() {
    lb_model * m = load_omni_long();
    auto tokenize = [&](const std::string & text) {
        const auto r = call(m, "tokenize", json{{"content", text}});
        LB_CHECK(r.first == 200);
        return r.second.at("tokens");
    };
    json prompt = tokenize("Short note 1.");
    size_t prev_reused = 0;  // the previous prompt and its reply but the last token, which was sampled, never decoded
    for (int turn = 1; turn <= 8; turn++) {
        const auto r = call(m, "completion",
                            json{{"prompt", prompt},
                                 {"n_predict", 8},
                                 {"temperature", 0},
                                 {"seed", 1},
                                 {"return_tokens", true},
                                 {"cache_prompt", true}});
        LB_CHECK(r.first == 200);
        const int cached = r.second.at("timings").at("cache_n").get<int>();
        const json gen = r.second.at("tokens");
        std::fprintf(stderr, "turn %d: prompt %zu, cached %d, generated %zu\n", turn, prompt.size(), cached,
                     gen.size());
        // beyond every checkpoint, which lie 4 or more tokens before the previous prompt's end
        if (turn > 1) LB_CHECK(cached == (int) prev_reused);
        LB_CHECK(!gen.empty());
        prev_reused = prompt.size() + gen.size() - 1;
        for (const auto & t : gen) prompt.push_back(t);
        for (const auto & t : tokenize(" Short note " + std::to_string(turn + 1) + ".")) prompt.push_back(t);
    }
    lb_model_free(m);
}

// voice notes: without the patch each turn encodes the previous turn's clip again
static void hybrid_swa_cache_covers_last_voice_note() {
    lb_model * m = load_omni_long();
    const std::vector<uint8_t> bytes = file_bytes(test_clip());
    const std::string url =
        "data:audio/wav;base64," + base64::encode(reinterpret_cast<const char *>(bytes.data()), bytes.size());
    check_cache_covers_previous_prompt(
        m,
        [&](int turn) {
            json parts = json::array();
            parts.push_back(json{{"type", "text"}, {"text", "Here is voice note " + std::to_string(turn) + "."}});
            if (turn < 4) {  // the last turn is text only, as a reply after voice notes
                parts.push_back(json{{"type", "input_audio"}, {"input_audio", json{{"data", url}, {"format", "wav"}}}});
            }
            return parts;
        },
        4);
    lb_model_free(m);
}

// the restored checkpoints change nothing in the output: over 8 greedy turns with the model's own replies, every reply
// equals the reply of the same conversation without the prompt cache, and so do the top-5 logprobs of each token, up to
// the noise of different batch splits (0.024 nat at most when measured, F153). The tiny model's output barely depends on
// the history (another first message moves them by 0.034), so this catches a broken state, not a subtle one
static void hybrid_swa_cache_replies_equal_uncached() {
    lb_model * m = load_omni_long();
    auto run = [&](bool cache_prompt) {
        std::vector<json> replies;
        json messages = json::array();
        int prev_prompt = 0;
        for (int turn = 1; turn <= 8; turn++) {
            messages.push_back(json{{"role", "user"}, {"content", user_note(turn)}});
            json body = conversation_body(messages, 16, cache_prompt);
            body["logprobs"] = true;
            body["top_logprobs"] = 5;
            const auto r = call(m, "chat", body);
            LB_CHECK(r.first == 200);
            const int cached = r.second.at("timings").at("cache_n").get<int>();
            const int prompt = r.second.at("usage").at("prompt_tokens").get<int>();
            // the previous prompt but a few tokens: the new resume points are used, not a fallback to an old checkpoint
            LB_CHECK(cache_prompt ? (turn == 1 || cached >= prev_prompt - 8) : cached == 0);
            prev_prompt = prompt;
            const json & choice = r.second.at("choices").at(0);
            std::fprintf(stderr, "cache_prompt %d, turn %d: cached %d of %d\n", cache_prompt, turn, cached,
                         r.second.at("usage").at("prompt_tokens").get<int>());
            replies.push_back(
                json{{"message", choice.at("message")}, {"logprobs", choice.at("logprobs").at("content")}});
            messages.push_back(json{{"role", "assistant"}, {"content", choice.at("message").value("content", "")}});
        }
        return replies;
    };
    const auto cached = run(true);
    const auto uncached = run(false);
    double max_diff = 0;
    for (size_t i = 0; i < cached.size(); i++) {
        if (cached[i].at("message") != uncached[i].at("message")) {
            std::fprintf(stderr, "turn %zu differs:\n  cached:   %s\n  uncached: %s\n", i + 1,
                         cached[i].at("message").dump().c_str(), uncached[i].at("message").dump().c_str());
        }
        LB_CHECK(cached[i].at("message") == uncached[i].at("message"));
        const json & a = cached[i].at("logprobs");
        const json & b = uncached[i].at("logprobs");
        LB_CHECK(a.size() == b.size() && !a.empty());
        for (size_t k = 0; k < a.size(); k++) {
            LB_CHECK(a[k].at("id") == b[k].at("id"));
            for (const auto & x : a[k].at("top_logprobs")) {
                for (const auto & y : b[k].at("top_logprobs")) {
                    if (x.at("id") == y.at("id")) {
                        max_diff =
                            std::max(max_diff, std::abs(x.at("logprob").get<double>() - y.at("logprob").get<double>()));
                    }
                }
            }
        }
    }
    std::fprintf(stderr, "largest top-5 logprob difference: %.4f\n", max_diff);
    LB_CHECK(max_diff < 0.1);
    lb_model_free(m);
}

// D84 amended (F157): with media_dir, a path attachment reaches llama-server as file:// through a link the bridge makes in
// that directory for the request's lifetime, instead of a base64 data URL. A caller-written file:// reaches only that
// directory, where the links have unguessable names.
static std::string make_media_dir() {
    char t[] = "/tmp/lb-media-XXXXXX";
    const char * d = mkdtemp(t);
    LB_CHECK(d != nullptr);
    return d;
}

static size_t dir_entries(const std::string & dir) {
    size_t n = 0;
    for (const auto & e : std::filesystem::directory_iterator(dir)) {
        (void) e;
        n++;
    }
    return n;
}

static lb_model * load_omni_media(const std::string & dir) {
    return load_at(upstream_test_model("tinyLFM3-Omni-for-testing-Q2_K.gguf"),
                   {{"mmproj_path", upstream_test_model("mmproj-tinyLFM3-Omni-for-testing-Q2_K.gguf")},
                    {"n_ctx", 2048},
                    {"media_dir", dir}});
}

static void media_dir_path_attachment_same_reply_as_bytes() {
    const std::string dir = make_media_dir();
    lb_model * m = load_omni_media(dir);
    const std::string clip = test_clip();
    const auto by_path = call_with(m, "chat", audio_chat("lb-attachment:0"), {att_path("0", "audio/wav", clip)});
    const auto by_bytes =
        call_with(m, "chat", audio_chat("lb-attachment:0"), {att_bytes("0", "audio/wav", file_bytes(clip))});
    LB_CHECK(by_path.first == 200 && by_bytes.first == 200);
    LB_CHECK(by_path.second["choices"][0]["message"]["content"] == by_bytes.second["choices"][0]["message"]["content"]);
    LB_CHECK(dir_entries(dir) == 0);
    lb_model_free(m);
    std::filesystem::remove_all(dir);
}

static void media_dir_link_lives_until_the_request_ends() {
    const std::string dir = make_media_dir();
    lb_model * m = load_omni_media(dir);
    const std::string clip = test_clip();
    json body = audio_chat("lb-attachment:0");
    body["stream"] = true;
    body["max_tokens"] = 32;
    {
        collector c;
        lb_request * req = nullptr;
        LB_CHECK(start_with(m, "chat", body, {att_path("0", "audio/wav", clip)}, c, &req) == LB_OK);
        c.wait_chunks(1);
        LB_CHECK(dir_entries(dir) == 1);  // the link, while llama-server may still read it
        // 128 random bits and a 64-bit counter, in hex (D87)
        for (const auto & e : std::filesystem::directory_iterator(dir)) {
            LB_CHECK(e.path().filename().string().size() == 32 + 16 + std::string(".wav").size());
        }
        c.wait_terminal();
        LB_CHECK(dir_entries(dir) == 0);
        lb_request_free(req);
    }
    {
        collector c;
        lb_request * req = nullptr;
        LB_CHECK(start_with(m, "chat", body, {att_path("0", "audio/wav", clip)}, c, &req) == LB_OK);
        lb_request_cancel(req);
        c.wait_terminal();
        LB_CHECK(dir_entries(dir) == 0);
        lb_request_free(req);
    }
    lb_model_free(m);
    std::filesystem::remove_all(dir);
}

static void media_dir_caller_file_url_reaches_only_the_media_dir() {
    const std::string dir = make_media_dir();
    lb_model * m = load_omni_media(dir);
    const std::string clip = std::filesystem::absolute(test_clip()).string();
    check_400(call_with(m, "chat", audio_chat("file://" + clip), {}), "file does not exist");
    check_400(call_with(m, "chat", audio_chat("file://../" + std::filesystem::path(clip).filename().string()), {}),
              "file path is not allowed");
    lb_model_free(m);
    std::filesystem::remove_all(dir);
}

// F156: on the CPU, /tts with a fixed seed gives the WAV upstream's graph gives, byte for byte. The hash was recorded
// from upstream's llama-server with no patches, so it guards the carried patches against changing speech. Re-taken at
// b13729: upstream's fused multiply-add in the Q4_K dot product (#33543) rounds differently (D297).
static void omni_tts_same_audio_as_upstream() {
    lb_model * m = load_omni();
    collector c;
    lb_request * req = nullptr;
    const std::string b =
        json{{"input", "The weather in Paris is cloudy."}, {"seed", 42}, {"response_format", "wav"}}.dump();
    LB_CHECK(lb_model_request(m, "tts", nullptr, b.data(), b.size(), collector::cb, &c, &req, nullptr) == LB_OK);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_DONE);
    lb_request_free(req);
    std::string wav;
    for (const auto & ch : c.chunks) wav += ch;
    LB_CHECK(!c.statuses.empty() && c.statuses.front() == 200);
    LB_CHECK(wav.size() > 44 && wav.compare(0, 4, "RIFF") == 0);
    uint64_t h = 1469598103934665603ull;
    for (unsigned char ch : wav) {
        h ^= ch;
        h *= 1099511628211ull;
    }
    std::fprintf(stderr, "tts: %zu bytes, fnv1a %016llx\n", wav.size(), (unsigned long long) h);
    LB_CHECK(h == 0x96d154f08c6e29d7ull);
    lb_model_free(m);
}

// ---------------------------------------------------------------------------------------------
// Realtime (D97): upstream's /v1/realtime conversation on an in-memory connection (lb_request_send). The contract
// (audio.jsonl r-*) checks the events equal a real WebSocket's; these check the C API's own promises.
// ---------------------------------------------------------------------------------------------

// waits for the next server event of `type` after index *from, and moves *from past it
static json rt_wait(collector & c, const std::string & type, size_t * from) {
    std::unique_lock<std::mutex> lk(c.mtx);
    json found;
    LB_CHECK(c.cv.wait_for(lk, std::chrono::seconds(300), [&] {
        for (; *from < c.chunks.size() && found.is_null(); (*from)++) {
            json ev = json::parse(c.chunks[*from]);
            if (ev.value("type", "") == type) found = std::move(ev);
        }
        return !found.is_null() || c.n_terminal > 0;
    }));
    if (found.is_null()) std::fprintf(stderr, "no %s event\n", type.c_str());
    LB_CHECK(!found.is_null());
    return found;
}

static void rt_send(lb_request * req, const json & ev) {
    const std::string msg = ev.dump();
    LB_CHECK(lb_request_send(req, msg.data(), msg.size(), nullptr) == LB_OK);
}

// the clip's PCM16 as input_audio_buffer.append events of 100 ms
static void rt_append_clip(lb_request * req) {
    const std::vector<uint8_t> wav = file_bytes(test_clip());
    size_t at = 12;
    while (at + 8 <= wav.size() && std::memcmp(wav.data() + at, "data", 4) != 0) {
        uint32_t n;
        std::memcpy(&n, wav.data() + at + 4, 4);
        at += 8 + n + (n & 1);
    }
    LB_CHECK(at + 8 <= wav.size());
    const char * pcm = reinterpret_cast<const char *>(wav.data() + at + 8);
    const size_t len = wav.size() - at - 8, chunk = 3200;  // 16 kHz, 16-bit
    for (size_t i = 0; i < len; i += chunk) {
        rt_send(req, json{{"type", "input_audio_buffer.append"},
                          {"audio", base64::encode(pcm + i, std::min(chunk, len - i))}});
    }
}

// one spoken turn and its reply, in text and speech; the client closing is a cancel, and nothing follows it
static void realtime_turn_in_memory() {
    lb_model * m = load_omni();
    collector c;
    lb_request * req = nullptr;
    LB_CHECK(lb_model_request(m, "realtime", nullptr, nullptr, 0, collector::cb, &c, &req, nullptr) == LB_OK);
    size_t at = 0;
    const json created = rt_wait(c, "session.created", &at);
    LB_CHECK(created.at("session").at("type") == "realtime");
    rt_send(req, json::parse(R"({"type": "session.update",
                                 "session": {"output_modalities": ["text", "audio"], "max_output_tokens": 32}})"));
    rt_wait(c, "session.updated", &at);
    rt_append_clip(req);
    rt_send(req, json{{"type", "input_audio_buffer.commit"}});
    rt_wait(c, "input_audio_buffer.committed", &at);
    rt_send(req, json{{"type", "response.create"}});
    const size_t start = at;
    const json done = rt_wait(c, "response.done", &at);
    int n_text = 0, n_audio = 0;
    {
        std::lock_guard<std::mutex> lk(c.mtx);
        for (size_t i = start; i < at; i++) {
            const std::string type = json::parse(c.chunks[i]).value("type", "");
            n_text += type == "response.output_text.delta";
            n_audio += type == "response.output_audio.delta";
        }
        for (const int st : c.statuses) LB_CHECK(st == 200);
    }
    std::fprintf(stderr, "realtime: %d text deltas, %d audio deltas, status %s\n", n_text, n_audio,
                 done.at("response").at("status").dump().c_str());
    LB_CHECK(n_text > 0 && n_audio > 0);

    lb_request_cancel(req);
    c.wait_terminal();
    LB_CHECK(c.terminal == LB_EVENT_CANCELLED);
    LB_CHECK(c.n_terminal == 1 && !c.chunk_after_terminal);
    const std::string late = json{{"type", "response.create"}}.dump();
    LB_CHECK(lb_request_send(req, late.data(), late.size(), nullptr) == LB_ERR_CANCELLED);
    lb_request_free(req);
    lb_model_free(m);
}

// a realtime session takes no body or attachments; lb_request_send is for realtime only
static void realtime_misuse_refused() {
    lb_model * m = load_omni();
    collector c;
    lb_request * req = nullptr;
    const std::string body = "{}";
    LB_CHECK(lb_model_request(m, "realtime", nullptr, body.data(), body.size(), collector::cb, &c, &req, nullptr) ==
             LB_ERR_INVALID_ARG);
    LB_CHECK(req == nullptr);
    const std::vector<uint8_t> bytes = {1, 2, 3};
    LB_CHECK(start_with(m, "realtime", json(), {att_bytes("0", "audio/wav", bytes)}, c, &req) == LB_ERR_INVALID_ARG);

    const std::string b = chat_body("Hi", 4, false).dump();
    LB_CHECK(lb_model_request(m, "chat", nullptr, b.data(), b.size(), collector::cb, &c, &req, nullptr) == LB_OK);
    LB_CHECK(lb_request_send(req, "{}", 2, nullptr) == LB_ERR_INVALID_ARG);
    LB_CHECK(lb_request_send(nullptr, "{}", 2, nullptr) == LB_ERR_INVALID_ARG);
    c.wait_terminal();
    lb_request_free(req);
    lb_model_free(m);
}

// freeing the model closes an open session (its read is woken), as it cancels any request
static void realtime_model_free_closes_session() {
    lb_model * m = load_omni();
    collector c;
    lb_request * req = nullptr;
    LB_CHECK(lb_model_request(m, "realtime", nullptr, nullptr, 0, collector::cb, &c, &req, nullptr) == LB_OK);
    size_t at = 0;
    rt_wait(c, "session.created", &at);
    lb_model_free(m);
    LB_CHECK(c.n_terminal == 1 && c.terminal == LB_EVENT_CANCELLED);
    lb_request_free(req);
}

// Every refusal of lb_model_request_with has its own message, and nothing is started or called back
static void request_refusals_have_their_own_messages() {
    lb_model * m = load_test_model();
    const std::string body = chat_body("Hi", 4, false).dump();
    const std::vector<uint8_t> bytes = {1, 2, 3};
    collector c;
    struct refusal {
        lb_model * model;
        const char * endpoint;
        const char * params;
        const char * body;
        std::vector<lb_attachment> atts;
        bool null_atts;
        lb_request_cb cb;
        bool null_out;
        std::string message;
    };
    lb_attachment two = att_bytes("0", "image/png", bytes);
    two.fd = 0;
    lb_attachment none = att_bytes("0", "image/png", bytes);
    none.data = nullptr;
    const std::vector<refusal> refusals = {
        {nullptr, "chat", nullptr, nullptr, {}, false, collector::cb, false, "model is NULL"},
        {m, nullptr, nullptr, nullptr, {}, false, collector::cb, false, "endpoint is NULL"},
        {m, "chat", nullptr, nullptr, {}, false, nullptr, false, "cb is NULL"},
        {m, "chat", nullptr, nullptr, {}, false, collector::cb, true, "out is NULL"},
        {m, "chat", nullptr, nullptr, {}, true, collector::cb, false, "atts is NULL but n_atts is 1"},
        {m, "nope", nullptr, nullptr, {}, false, collector::cb, false, "unknown endpoint \"nope\""},
        {m,
         "realtime",
         nullptr,
         "{}",
         {},
         false,
         collector::cb,
         false,
         "realtime takes no body or attachments: send events with lb_request_send"},
        {m,
         "chat",
         nullptr,
         nullptr,
         {att_bytes("", "image/png", bytes)},
         false,
         collector::cb,
         false,
         "attachment 0 has no name"},
        {m,
         "chat",
         nullptr,
         nullptr,
         {none},
         false,
         collector::cb,
         false,
         "attachment 0 (\"0\") has no source: set one of path, fd or data"},
        {m,
         "chat",
         nullptr,
         nullptr,
         {two},
         false,
         collector::cb,
         false,
         "attachment 0 (\"0\") has more than one source: set only one of path, fd or data"},
        {m,
         "chat",
         nullptr,
         nullptr,
         {att_bytes("0", nullptr, bytes)},
         false,
         collector::cb,
         false,
         "attachment 0 (\"0\") has no mime, which this endpoint needs"},
        {m,
         "chat",
         nullptr,
         nullptr,
         {att_bytes("a", "image/png", bytes), att_bytes("a", "image/png", bytes)},
         false,
         collector::cb,
         false,
         "attachment 1 (\"a\") repeats the name of attachment 0"},
        {m, "chat", "{", nullptr, {}, false, collector::cb, false, "params_json is not valid JSON: "},
        {m, "chat", "[]", nullptr, {}, false, collector::cb, false, "params_json must be a JSON object"},
        {m,
         "chat",
         R"({"id_slot": 0})",
         nullptr,
         {},
         false,
         collector::cb,
         false,
         "params_json \"id_slot\" must be a string"},
    };
    for (const refusal & r : refusals) {
        const char * b = r.body ? r.body : body.c_str();
        lb_request * req = nullptr;
        char * err = nullptr;
        const lb_status st = lb_model_request_with(
            r.model, r.endpoint, r.params, b, std::strlen(b), r.null_atts ? nullptr : r.atts.data(),
            r.null_atts ? 1 : r.atts.size(), r.cb, &c, r.null_out ? nullptr : &req, &err);
        LB_CHECK(err != nullptr);
        const std::string message = json::parse(err).at("error").get<std::string>();
        lb_string_free(err);
        if (st != LB_ERR_INVALID_ARG || message.rfind(r.message, 0) != 0) {
            std::fprintf(stderr, "status %d, \"%s\"; expected \"%s\"\n", st, message.c_str(), r.message.c_str());
        }
        LB_CHECK(st == LB_ERR_INVALID_ARG);
        LB_CHECK(message.rfind(r.message, 0) == 0);  // the JSON parser's own reason follows "not valid JSON: "
        LB_CHECK(req == nullptr);
    }
    // the reason is optional: the same refusal with error_json NULL
    lb_request * req = nullptr;
    LB_CHECK(lb_model_request(m, "nope", nullptr, "{}", 2, collector::cb, &c, &req, nullptr) == LB_ERR_INVALID_ARG);
    LB_CHECK(c.chunks.empty() && c.n_terminal == 0);

    // lb_request_send's refusals
    LB_CHECK(lb_model_request(m, "chat", nullptr, body.data(), body.size(), collector::cb, &c, &req, nullptr) == LB_OK);
    char * err = nullptr;
    LB_CHECK(lb_request_send(req, "{}", 2, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(err && json::parse(err).at("error") == "not a realtime request: only realtime takes client events");
    lb_string_free(err);
    LB_CHECK(lb_request_send(nullptr, "{}", 2, &err) == LB_ERR_INVALID_ARG);
    LB_CHECK(err && json::parse(err).at("error") == "req is NULL");
    lb_string_free(err);
    c.wait_terminal();
    lb_request_free(req);
    lb_model_free(m);
}

// A request started while lb_model_free is under way is LB_ERR_CLOSED, not a caller's mistake. A request whose
// callback is held keeps lb_model_free waiting (it waits for every terminal event), so the model stays valid while
// the test asks; lb_model_info says when the free has begun.
static void request_on_a_closing_model_is_closed() {
    lb_model * m = load_test_model();
    std::mutex mtx;
    std::condition_variable cv;
    bool entered = false;
    bool release = false;
    struct holder {
        std::mutex * mtx;
        std::condition_variable * cv;
        bool * entered;
        bool * release;
        static void cb(void * user, lb_event ev, int, const char *, size_t) {
            auto * h = static_cast<holder *>(user);
            std::unique_lock<std::mutex> lk(*h->mtx);
            *h->entered = true;  // a terminal event counts too, so a stream without a chunk fails the wait below
            h->cv->notify_all();
            if (ev == LB_EVENT_CHUNK) h->cv->wait(lk, [h] { return *h->release; });
        }
    } h{&mtx, &cv, &entered, &release};
    const std::string body = chat_body("Write a long story about a dragon.", 512, true).dump();
    lb_request * held = nullptr;
    LB_CHECK(lb_model_request(m, "chat", nullptr, body.data(), body.size(), holder::cb, &h, &held, nullptr) == LB_OK);
    {
        std::unique_lock<std::mutex> lk(mtx);
        LB_CHECK(cv.wait_for(lk, std::chrono::seconds(120), [&] { return entered; }));  // inside its first chunk
    }
    std::thread freer([m] { lb_model_free(m); });
    while (true) {  // until the free has begun: a few calls at most, each answered at once
        char * info = nullptr;
        char * err = nullptr;
        const lb_status st = lb_model_info(m, &info, &err);
        lb_string_free(info);
        if (st == LB_ERR_CLOSED) {
            LB_CHECK(err && json::parse(err).at("error") == "the model is being freed");
            lb_string_free(err);
            break;
        }
        LB_CHECK(st == LB_OK);
        std::this_thread::yield();
    }
    collector c;
    lb_request * req = nullptr;
    char * err = nullptr;
    LB_CHECK(lb_model_request(m, "chat", nullptr, body.data(), body.size(), collector::cb, &c, &req, &err) ==
             LB_ERR_CLOSED);
    LB_CHECK(err && json::parse(err).at("error") == "the model is being freed");
    lb_string_free(err);
    LB_CHECK(req == nullptr && c.chunks.empty() && c.n_terminal == 0);
    {
        std::lock_guard<std::mutex> lk(mtx);
        release = true;
    }
    cv.notify_all();
    freer.join();
    lb_request_free(held);
}

// ---------------------------------------------------------------------------------------------
// Each failure's status, message and code as the C API returns them: the bridge's helpers carry them to the boundary
// in an lb_error (D213), and the answers stay what they were
// ---------------------------------------------------------------------------------------------

struct api_error {
    lb_status status;
    json body;  // error_json, parsed; null when the call gave none
};

static api_error answer(lb_status st, char * err) {
    api_error e{st, err ? json::parse(err) : json()};
    lb_string_free(err);
    return e;
}

static api_error try_init(const std::string & cfg) {
    char * err = nullptr;
    const lb_status st = lb_runtime_init(cfg.c_str(), &err);
    return answer(st, err);
}

static api_error try_load(const std::string & cfg) {
    lb_model * model = nullptr;
    char * err = nullptr;
    const lb_status st = lb_model_load(cfg.c_str(), nullptr, nullptr, &model, &err);
    LB_CHECK(st == LB_OK || model == nullptr);
    lb_model_free(model);
    return answer(st, err);
}

static api_error try_fit(const std::string & cfg) {
    char * out = nullptr;
    char * err = nullptr;
    const lb_status st = lb_fit_estimate(cfg.c_str(), &out, &err);
    LB_CHECK(st == LB_OK || out == nullptr);
    lb_string_free(out);
    return answer(st, err);
}

// the status, the message (or its start, when the rest is the system's or the JSON parser's words) and the code
static void check_error(const api_error & e, lb_status status, const std::string & message, const char * code,
                        bool whole = true) {
    const std::string got = e.body.is_object() ? e.body.value("error", "") : "";
    const bool matches = whole ? got == message : got.rfind(message, 0) == 0;
    if (e.status != status || !matches) {
        std::fprintf(stderr, "status %d, %s; expected %d, \"%s\"\n", e.status, e.body.dump().c_str(), status,
                     message.c_str());
    }
    LB_CHECK(e.status == status);
    LB_CHECK(matches);
    LB_CHECK(code ? e.body.value("code", "") == code : !e.body.contains("code"));
}

static void calls_before_init_are_not_initialized() {
    const std::string cfg = json{{"model_path", "/nonexistent.gguf"}}.dump();
    check_error(try_load(cfg), LB_ERR_NOT_INITIALIZED, "lb_runtime_init has not been called", nullptr);
    check_error(try_fit(cfg), LB_ERR_NOT_INITIALIZED, "lb_runtime_init has not been called", nullptr);
}

static void runtime_init_refusals() {
    check_error(try_init("{"), LB_ERR_INVALID_ARG, "invalid config JSON: ", nullptr, false);
    check_error(try_init("[]"), LB_ERR_INVALID_ARG, "config must be a JSON object", nullptr);
    check_error(try_init(R"({"log_level": "loud"})"), LB_ERR_INVALID_ARG,
                "log_level must be debug, info, warn or error", nullptr);
    check_error(try_init(R"({"nope": 1})"), LB_ERR_INVALID_ARG, "unknown or mistyped config key: nope", nullptr);
    check_error(try_init(R"({"backends": "x"})"), LB_ERR_INVALID_ARG, "backends must be an array", nullptr);
    check_error(try_init(R"({"backends": [{"name": "a", "files": ["a.so"]}, {"name": "a", "files": ["b.so"]}]})"),
                LB_ERR_INVALID_ARG, "backend listed twice: a", nullptr);
    check_error(try_init(R"({"backends": [{"name": "a", "files": ["a.so"], "env": {"K": 1}}]})"), LB_ERR_INVALID_ARG,
                "backend env values must be strings: K", nullptr);
    // no CPU backend is the bridge's own failure, not the caller's
    check_error(try_init(json{{"backend_dir", "/nonexistent-llamabro-backends"}}.dump()), LB_ERR_INTERNAL,
                "no CPU backend could be loaded (", nullptr, false);
    LB_CHECK(runtime_backends() == json::array());  // nothing initialised
}

// lb_model_load and lb_fit_estimate check a config and its files the same way, so they fail alike
static void model_load_and_fit_estimate_fail_alike() {
    init_runtime();
    const std::string junk = junk_file();
    const std::string no_file = std::string(": ") + std::strerror(ENOENT);
    for (const bool load : {true, false}) {
        const auto attempt = [&](const json & cfg) { return load ? try_load(cfg.dump()) : try_fit(cfg.dump()); };
        check_error(load ? try_load("{") : try_fit("{"), LB_ERR_INVALID_ARG, "invalid config JSON: ", nullptr, false);
        check_error(attempt(json::array()), LB_ERR_INVALID_ARG,
                    load ? "model config must be a JSON object" : "config must be a JSON object", nullptr);
        check_error(attempt(json::object()), LB_ERR_INVALID_ARG, "model_path is required", nullptr);
        check_error(attempt(json{{"model_path", junk}, {"n_ctxx", 1}}), LB_ERR_INVALID_ARG,
                    "unknown config key: n_ctxx", nullptr);
        check_error(attempt(json{{"model_path", "/nonexistent.gguf"}}), LB_ERR_LOAD_FAILED,
                    "failed to load model: cannot open /nonexistent.gguf" + no_file, "file_not_found");
        check_error(attempt(json{{"model_path", junk}, {"mmproj_path", "/nonexistent-mmproj.gguf"}}),
                    LB_ERR_LOAD_FAILED, "failed to load model: cannot open /nonexistent-mmproj.gguf" + no_file,
                    "file_not_found");
        // a file that opens but has no GGUF header: the automatic context can't read its training context. A load
        // adds llama.cpp's logged reason (F51), so only the start is the same
        const std::string no_header = "cannot read GGUF header: " + junk;
        for (const json & cfg : {json{{"model_path", junk}}, json{{"model_path", junk}, {"memory_budget_mib", 4000}}}) {
            check_error(attempt(cfg), LB_ERR_LOAD_FAILED, load ? "failed to load model: " + no_header : no_header,
                        nullptr, !load);
        }
    }
    const std::string cfg = json{{"model_path", junk}}.dump();
    char * err = nullptr;
    lb_status st = lb_model_load(cfg.c_str(), nullptr, nullptr, nullptr, &err);
    check_error(answer(st, err), LB_ERR_INVALID_ARG, "out is NULL", nullptr);
    err = nullptr;
    st = lb_fit_estimate(cfg.c_str(), nullptr, &err);
    check_error(answer(st, err), LB_ERR_INVALID_ARG, "out_json is NULL", nullptr);
    std::remove(junk.c_str());
}

// Too small a budget is an estimate's answer ("fits": false, LB_OK) and a load's error (code insufficient_memory),
// worded from the same numbers
static void short_of_memory_is_an_answer_then_a_load_error() {
    init_runtime();
    const json cfg = {{"model_path", test_model()}, {"memory_budget_mib", 10}};
    const json fit = estimate(cfg);
    LB_CHECK(fit.at("fits") == false);
    LB_CHECK(fit.at("n_ctx").is_null() && fit.at("used_max_mib").is_null());
    LB_CHECK(fit.at("budget_mib") == 10);
    const int64_t used_min = fit.at("used_min_mib").get<int64_t>();
    LB_CHECK(used_min > 10);
    check_error(try_load(cfg.dump()), LB_ERR_LOAD_FAILED,
                "failed to load model: not enough memory: the model needs " + std::to_string(used_min) +
                    " MiB at the smallest context (" + std::to_string(fit.at("n_ctx_min").get<uint32_t>()) +
                    " tokens), 10 MiB available",
                "insufficient_memory");
}

// A path attachment that can't be opened or read is the request's 400, read whole or (with media_dir) checked by its
// first bytes, and leaves no buffer behind
static void attachment_unreadable_path_is_the_requests_400() {
    const std::string dir = make_media_dir();
    for (const bool linked : {false, true}) {
        lb_model * m = linked ? load_omni_media(dir) : load_omni();
        const json body = audio_chat("lb-attachment:0");
        check_400(call_with(m, "chat", body, {att_path("0", "audio/wav", "/nonexistent-clip.wav")}),
                  std::string("attachment \"0\": cannot open /nonexistent-clip.wav: ") + std::strerror(ENOENT));
        check_400(call_with(m, "chat", body, {att_path("0", "audio/wav", "/tmp")}),
                  std::string("attachment \"0\": cannot read /tmp: ") + std::strerror(EISDIR));
        LB_CHECK(lb_attachments_live() == 0);
        LB_CHECK(dir_entries(dir) == 0);
        lb_model_free(m);
    }
    std::filesystem::remove_all(dir);
}

// Gemma 4 with a JSON schema and thinking off: the grammar must not let the model write a thought first, or typed output
// with Think off runs out of tokens (upstream #30722, patch 0009, F223). Without the patch the grammar is the same with
// thinking on and off; with it, thinking off allows only an empty thought channel. No model needed: the template is
// llama.cpp's own copy of Gemma 4's.
static void gemma4_schema_grammar_gates_thinking() {
    std::ifstream file(std::string(LB_TEST_LLAMA_DIR) + "/models/templates/google-gemma-4-31B-it.jinja");
    LB_CHECK(file.good());
    std::stringstream text;
    text << file.rdbuf();
    common_chat_templates_ptr tmpls(common_chat_templates_init(nullptr, text.str()));
    common_chat_templates_inputs in;
    common_chat_msg user;
    user.role = "user";
    user.content = "Is a tomato a fruit?";
    in.messages = {user};
    in.json_schema = R"({"type":"object","properties":{"answer":{"type":"string"}},"required":["answer"]})";
    in.reasoning_format = COMMON_REASONING_FORMAT_AUTO;
    in.enable_thinking = true;
    const common_chat_params on = common_chat_templates_apply(tmpls.get(), in);
    in.enable_thinking = false;
    const common_chat_params off = common_chat_templates_apply(tmpls.get(), in);
    LB_CHECK(!on.grammar.empty());
    LB_CHECK(!off.grammar.empty());
    LB_CHECK(on.grammar != off.grammar);
}

int main(int argc, char ** argv) {
    const std::map<std::string, std::function<void()>> tests = {
        {"gemma4_schema_grammar_gates_thinking", gemma4_schema_grammar_gates_thinking},
        {"runtime_init_twice_same_config_ok", runtime_init_twice_same_config_ok},
        {"backends_empty_before_init", backends_empty_before_init},
        {"optional_backend_failure_is_reported", optional_backend_failure_is_reported},
        {"backend_init_failure_is_reported", backend_init_failure_is_reported},
        {"backend_env_set_before_load", backend_env_set_before_load},
        {"device_stall_fails_the_reply", device_stall_fails_the_reply},
        {"device_stall_between_requests_is_not_reused", device_stall_between_requests_is_not_reused},
        {"device_stall_before_a_slot_save", device_stall_before_a_slot_save},
        {"device_stall_while_loading_fails_the_load", device_stall_while_loading_fails_the_load},
        {"runtime_init_twice_same_config_with_backends_ok", runtime_init_twice_same_config_with_backends_ok},
        {"backends_config_invalid", backends_config_invalid},
        {"model_devices_default_is_cpu", model_devices_default_is_cpu},
        {"model_devices_empty_is_cpu_and_no_scan", model_devices_empty_is_cpu_and_no_scan},
        {"model_devices_invalid_names_fail", model_devices_invalid_names_fail},
        {"auto_ctx_fits_budget", auto_ctx_fits_budget},
        {"auto_ctx_budget_load_and_insufficient_error", auto_ctx_budget_load_and_insufficient_error},
        {"ngram_config_maps_to_ngram_mod", ngram_config_maps_to_ngram_mod},
        {"ngram_drafts_and_keeps_the_reply", ngram_drafts_and_keeps_the_reply},
        {"fit_estimate_matches_load", fit_estimate_matches_load},
        {"fit_estimates_at_once_all_answer", fit_estimates_at_once_all_answer},
        {"fit_estimate_on_stub_equals_real", fit_estimate_on_stub_equals_real},
        {"dflash_config_maps_to_draft_dflash", dflash_config_maps_to_draft_dflash},
        {"dflash_without_draft_fails", dflash_without_draft_fails},
        {"draft_path_without_dflash_fails", draft_path_without_dflash_fails},
        {"dflash_missing_file_is_file_not_found", dflash_missing_file_is_file_not_found},
        {"dflash_loads_and_drafts", dflash_loads_and_drafts},
        {"fit_counts_the_draft", fit_counts_the_draft},
        {"fit_counts_shared_draft_compute_once", fit_counts_shared_draft_compute_once},
        {"dflash_fit_matches_load_rss", dflash_fit_matches_load_rss},
        {"runtime_init_different_config_fails", runtime_init_different_config_fails},
        {"devices_lists_cpu", devices_lists_cpu},
        {"runtime_init_retry_after_failure", runtime_init_retry_after_failure},
        {"backend_path_env_ignored", backend_path_env_ignored},
        {"version_names_build", version_names_build},
        {"log_callback_can_reenter", log_callback_can_reenter},
        {"set_log_waits_for_calls_on_other_threads", set_log_waits_for_calls_on_other_threads},
        {"model_load_auto_ctx", model_load_auto_ctx},
        {"auto_ctx_cap_is_per_slot", auto_ctx_cap_is_per_slot},
        {"props_build_info_names_llama_build", props_build_info_names_llama_build},
        {"config_defaults_applied", config_defaults_applied},
        {"mmproj_device_overrides_the_model_device", mmproj_device_overrides_the_model_device},
        {"model_load_missing_file_fails", model_load_missing_file_fails},
        {"model_load_bad_file_has_reason", model_load_bad_file_has_reason},
        {"model_load_unknown_key_fails", model_load_unknown_key_fails},
        {"calls_before_init_are_not_initialized", calls_before_init_are_not_initialized},
        {"runtime_init_refusals", runtime_init_refusals},
        {"model_load_and_fit_estimate_fail_alike", model_load_and_fit_estimate_fail_alike},
        {"short_of_memory_is_an_answer_then_a_load_error", short_of_memory_is_an_answer_then_a_load_error},
        {"attachment_unreadable_path_is_the_requests_400", attachment_unreadable_path_is_the_requests_400},
        {"model_free_right_after_load", model_free_right_after_load},
        {"queue_keeps_a_stop_asked_before_its_loop", queue_keeps_a_stop_asked_before_its_loop},
        {"load_stops_when_progress_says_false", load_stops_when_progress_says_false},
        {"load_stops_midway", load_stops_midway},
        {"load_stops_after_the_weights", load_stops_after_the_weights},
        {"load_runs_when_progress_says_true", load_runs_when_progress_says_true},
        {"chat_nonstream_ok", chat_nonstream_ok},
        {"chat_stream_ends_with_done_marker", chat_stream_ends_with_done_marker},
        {"cancel_during_decode", cancel_during_decode},
        {"cancel_before_first_result", cancel_before_first_result},
        {"cancel_during_prefill_with_progress", cancel_during_prefill_with_progress},
        {"context_exceeded_returns_counts", context_exceeded_returns_counts},
        {"unknown_endpoint_invalid_arg", unknown_endpoint_invalid_arg},
        {"request_refusals_have_their_own_messages", request_refusals_have_their_own_messages},
        {"request_on_a_closing_model_is_closed", request_on_a_closing_model_is_closed},
        {"two_requests_one_slot_both_complete", two_requests_one_slot_both_complete},
        {"model_free_with_inflight_request", model_free_with_inflight_request},
        {"request_free_inside_callback", request_free_inside_callback},
        {"load_features_parsed", load_features_parsed},
        {"embeddings_mean_pooling", embeddings_mean_pooling},
        {"embeddings_off_by_default", embeddings_off_by_default},
        {"model_info_survives_invalid_utf8_metadata", model_info_survives_invalid_utf8_metadata},
        {"rerank_orders_documents", rerank_orders_documents},
        {"lora_scale_changes_output", lora_scale_changes_output},
        {"kv_cache_q8_0_loads_and_generates", kv_cache_q8_0_loads_and_generates},
        {"chat_input_special_off_reads_message_text_plainly", chat_input_special_off_reads_message_text_plainly},
        {"attachment_placeholder_replaced", attachment_placeholder_replaced},
        {"attachment_user_text_untouched", attachment_user_text_untouched},
        {"attachment_placeholder_without_attachment_refused", attachment_placeholder_without_attachment_refused},
        {"attachment_read_errors_are_400", attachment_read_errors_are_400},
        {"attachment_adts_aac_refused", attachment_adts_aac_refused},
        {"attachment_one_sample_audio_fails_the_request", attachment_one_sample_audio_fails_the_request},
        {"attachment_fd_read_and_left_open", attachment_fd_read_and_left_open},
        {"transcription_path_fd_bytes_same_text", transcription_path_fd_bytes_same_text},
        {"attachment_buffers_freed_on_cancel", attachment_buffers_freed_on_cancel},
        {"read_fd_reads_whole_file_and_leaves_it_open", read_fd_reads_whole_file_and_leaves_it_open},
        {"placeholder_untouched_on_other_routes", placeholder_untouched_on_other_routes},
        {"placeholder_untouched_in_response_format", placeholder_untouched_in_response_format},
        {"embeddings_placeholder_replaced", embeddings_placeholder_replaced},
        {"hybrid_swa_cache_covers_last_message", hybrid_swa_cache_covers_last_message},
        {"hybrid_swa_cache_covers_last_voice_note", hybrid_swa_cache_covers_last_voice_note},
        {"hybrid_swa_cache_covers_short_chat", hybrid_swa_cache_covers_short_chat},
        {"hybrid_swa_cache_reuses_live_state", hybrid_swa_cache_reuses_live_state},
        {"hybrid_swa_cache_replies_equal_uncached", hybrid_swa_cache_replies_equal_uncached},
        {"omni_tts_same_audio_as_upstream", omni_tts_same_audio_as_upstream},
        {"realtime_turn_in_memory", realtime_turn_in_memory},
        {"realtime_misuse_refused", realtime_misuse_refused},
        {"realtime_model_free_closes_session", realtime_model_free_closes_session},
        {"media_dir_path_attachment_same_reply_as_bytes", media_dir_path_attachment_same_reply_as_bytes},
        {"media_dir_link_lives_until_the_request_ends", media_dir_link_lives_until_the_request_ends},
        {"media_dir_caller_file_url_reaches_only_the_media_dir", media_dir_caller_file_url_reaches_only_the_media_dir},
    };
    if (argc < 2 || !tests.count(argv[1])) {
        std::fprintf(stderr, "usage: lb-tests <test>\n");
        for (const auto & t : tests) std::fprintf(stderr, "  %s\n", t.first.c_str());
        return 2;
    }
    tests.at(argv[1])();
    std::printf("PASS %s\n", argv[1]);
    return 0;
}
