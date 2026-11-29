// Model config JSON -> common_params, with the phone defaults (D17).
#pragma once

#include "lb_common.h"

#include "common.h"

#include <string>

// Fills `out` from `cfg` exactly as llama-server's flags would (each key goes through the matching
// common/arg.cpp option handler). n_ctx "auto" is left at 0 here and resolved at load time by
// lb_resolve_auto_ctx. Unknown key: LB_ERR_INVALID_ARG, the message names it.
lb_result<void> lb_parse_model_config(const json & cfg, common_params & out);

// true when cfg asks for the automatic context size ("n_ctx" absent or "auto")
bool lb_config_wants_auto_ctx(const json & cfg);

// Auto context without a memory budget = min(cap or 8192, <arch>.context_length), read from the GGUF header without
// loading tensors (callers that don't know the device's memory). LB_ERR_LOAD_FAILED when the header can't be read.
lb_result<void> lb_resolve_auto_ctx(common_params & params, uint32_t n_ctx_cap = 0);

// "memory_budget_mib": what the model may use in total (weights, context, compute, on every device), from the app's
// view of available memory. Absent: 0.
int64_t lb_config_memory_budget_mib(const json & cfg);

// A context choice. Not fitting a budget is a value, not an error: lb_fit_estimate answers it as "fits": false (D213).
struct ctx_choice {
    json report;  // the fit's numbers (budget_mib, n_ctx_min, used_min_mib, ...); null when nothing was fitted
    bool fits = true;
};

// Auto context fitted to `budget_bytes` (D33): upstream's own dry-run measurement (common_fit_measure) at the
// minimum (4096) and the training context, summed over every device and the host, since a phone has one RAM, then
// upstream's linear interpolation between them. Sets params.n_ctx when it fits; the report has the numbers either way.
// Even the minimum not fitting is `fits` false; a header or measurement that fails is LB_ERR_LOAD_FAILED.
// `n_ctx_cap` (>0) bounds the result: ContextSize.Auto's 16384 or an app's UpTo(n) (D34).
lb_result<ctx_choice> lb_fit_auto_ctx(common_params & params, int64_t budget_bytes, uint32_t n_ctx_cap = 0);

// The same draft-aware dry-run measurement used by auto fit, for one exact total context size.
int64_t lb_measure_ctx(common_params & params, uint32_t n_ctx, uint32_t * n_ctx_train = nullptr,
                       int64_t * draft_bytes = nullptr);

// "n_ctx_cap": the ceiling of the automatic context, 0 = the training context
uint32_t lb_config_ctx_cap(const json & cfg);

// fit.cpp, used by lb_model_load and lb_fit_estimate alike, so the two choose the same context and word a missing
// file the same way.
// LB_ERR_LOAD_FAILED with code "file_not_found" and "cannot open <path>: <errno text>" when the model, mmproj or draft
// file can't be opened
lb_result<void> lb_check_model_files(const common_params & params);
// Sets params.n_ctx as cfg asks (see lb_config_wants_auto_ctx): the fitted context with a memory budget, else the
// unfitted one; an explicit n_ctx stays. Fails as lb_fit_auto_ctx / lb_resolve_auto_ctx do; `fits` is false only when
// a budget's minimum context doesn't fit.
lb_result<ctx_choice> lb_choose_ctx(const json & cfg, common_params & params);
