// lb_fit_estimate: the dry run of lb_model_load's file check and context choice, and the shared pieces of both.
#include "llamabro.h"
#include "lb_common.h"
#include "config.h"

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>

// A file that can't be opened gets its own code, so apps can tell it apart (F51). llama.cpp would fail on it too, but
// says why only in its log.
lb_result<void> lb_check_model_files(const common_params & params) {
    for (const std::string * path : {&params.model.path, &params.mmproj.path, &params.speculative.draft.mparams.path}) {
        if (path->empty()) continue;
        const std::unique_ptr<FILE, int (*)(FILE *)> f(std::fopen(path->c_str(), "rb"), std::fclose);
        if (!f) {
            const int e = errno;
            return lb_error{LB_ERR_LOAD_FAILED, "cannot open " + *path + ": " + std::strerror(e), "file_not_found"};
        }
    }
    return {};
}

// "n_ctx": "auto" (or absent): with a memory budget the largest context that fits it (D33), else the unfitted choice;
// an explicit n_ctx is left as parsed.
lb_result<ctx_choice> lb_choose_ctx(const json & cfg, common_params & params) {
    if (!lb_config_wants_auto_ctx(cfg)) return ctx_choice{};
    const uint32_t cap = lb_config_ctx_cap(cfg);
    const int64_t budget_mib = lb_config_memory_budget_mib(cfg);
    if (budget_mib > 0) return lb_fit_auto_ctx(params, budget_mib * kMiB, cap);
    const lb_result<void> resolved = lb_resolve_auto_ctx(params, cap);
    if (!resolved.ok()) return resolved.error();
    return ctx_choice{};
}

namespace {

// A budget and an automatic context: the largest context that fits it, or the numbers of why not even the smallest does
lb_result<void> estimate_budgeted(const json & cfg, common_params & params, json & result) {
    const lb_result<ctx_choice> chosen = lb_choose_ctx(cfg, params);
    if (!chosen.ok()) return chosen.error();
    const json & report = chosen.value().report;
    result["fits"] = chosen.value().fits;
    result["n_ctx_min"] = report.at("n_ctx_min");
    result["used_min_mib"] = report.at("used_min_mib");
    if (report.contains("used_max_mib")) result["used_max_mib"] = report.at("used_max_mib");
    if (chosen.value().fits) result["n_ctx"] = report.at("n_ctx");
    return {};
}

// No budget, or an explicit n_ctx: the unfitted choice, measured at the smallest context and at the chosen one. It
// always fits, unless a budget (an explicit n_ctx with one) says otherwise.
lb_result<void> estimate_unbudgeted(const json & cfg, common_params & params, int64_t budget_mib, json & result) {
    common_params minimum = params;
    const lb_result<void> resolved = lb_resolve_auto_ctx(minimum, static_cast<uint32_t>(params.fit_params_min_ctx));
    if (!resolved.ok()) return resolved.error();
    const uint32_t min_ctx = static_cast<uint32_t>(minimum.n_ctx);
    const lb_result<ctx_choice> chosen = lb_choose_ctx(cfg, params);
    if (!chosen.ok()) return chosen.error();
    const int64_t used_min = lb_measure_ctx(params, min_ctx);
    const int64_t used = params.n_ctx == static_cast<int32_t>(min_ctx)
                             ? used_min
                             : lb_measure_ctx(params, static_cast<uint32_t>(params.n_ctx));
    result["n_ctx_min"] = min_ctx;
    result["used_min_mib"] = used_min / kMiB;
    result["used_max_mib"] = used / kMiB;
    const bool has_budget = budget_mib > 0;
    if (has_budget && used > budget_mib * kMiB) {
        result["fits"] = false;
    } else {
        result["n_ctx"] = params.n_ctx;
        if (has_budget) result["fits"] = true;
    }
    return {};
}

}  // namespace

extern "C" {

lb_status lb_fit_estimate(const char * config_json, char ** out_json, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;
        if (!out_json) return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "out_json is NULL"});
        *out_json = nullptr;
        if (!lb_runtime_is_initialized()) {
            return lb_report(error_json, lb_error{LB_ERR_NOT_INITIALIZED, "lb_runtime_init has not been called"});
        }
        json cfg;
        try {
            cfg = json::parse(config_json ? config_json : "");
        } catch (const std::exception & e) {
            return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, std::string("invalid config JSON: ") + e.what()});
        }
        if (!cfg.is_object()) {
            return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "config must be a JSON object"});
        }
        try {
            common_params params;
            if (lb_result<void> parsed = lb_parse_model_config(cfg, params); !parsed.ok()) {
                return lb_report(error_json, parsed.error());
            }
            if (lb_result<void> files = lb_check_model_files(params); !files.ok()) {
                files.error().message = "failed to load model: " + files.error().message;  // lb_model_load's wording
                return lb_report(error_json, files.error());
            }

            const int64_t budget_mib = lb_config_memory_budget_mib(cfg);
            json result = {{"fits", nullptr},         {"n_ctx", nullptr},        {"n_ctx_min", nullptr},
                           {"used_min_mib", nullptr}, {"used_max_mib", nullptr}, {"budget_mib", nullptr}};
            if (budget_mib > 0) result["budget_mib"] = budget_mib;
            const lb_result<void> estimated = lb_config_wants_auto_ctx(cfg) && budget_mib > 0
                                                  ? estimate_budgeted(cfg, params, result)
                                                  : estimate_unbudgeted(cfg, params, budget_mib, result);
            if (!estimated.ok()) return lb_report(error_json, estimated.error());
            *out_json = lb_json_strdup(result);
            return LB_OK;
        } catch (const std::runtime_error & e) {
            // the measurement's own failures (config.cpp throws runtime_error); bad_alloc and anything else reach
            // lb_guard as LB_ERR_INTERNAL
            return lb_report(error_json, lb_error{LB_ERR_LOAD_FAILED, std::string("fit estimate failed: ") + e.what()});
        }
    });
}

}  // extern "C"
