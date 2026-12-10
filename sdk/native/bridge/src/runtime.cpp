// lb_runtime_*: process-wide state. One runtime per process: the first lb_runtime_init
// wins; the same config again is a no-op, a different one is LB_ERR_ALREADY_INITIALIZED.
#include "llamabro.h"
#include "lb_common.h"
#include "config.h"

#include "common.h"
#include "ggml-backend.h"
#include "llama.h"
#include "log.h"
#include "server-stream.h"

#include <atomic>
#include <dlfcn.h>
#include <condition_variable>
#include <memory>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <optional>
#include <string>
#include <utility>
#include <vector>

namespace {

struct log_entry {
    lb_log_cb cb;
    void * user;
    int calls = 0;  // threads inside cb now; guarded by runtime_state::log_mtx
};

struct runtime_state {
    std::mutex mtx;
    bool initialized = false;
    std::string config;             // canonical dump of the first config
    json backends = json::array();  // lb_runtime_backends: what loaded, from the first successful init

    std::mutex log_mtx;
    std::shared_ptr<log_entry> log;                   // guarded by log_mtx; calls hold their own copy
    std::condition_variable log_idle;                 // notified when a call of any entry returns
    ggml_log_level last_level = GGML_LOG_LEVEL_INFO;  // for GGML_LOG_LEVEL_CONT lines
};

thread_local const log_entry * t_log_entry = nullptr;  // the entry whose callback this thread is inside, if any
thread_local std::string * t_capture = nullptr;        // lb_error_capture on this thread, if any

runtime_state & state() {
    static runtime_state s;  // function-local static: initialised once, thread-safely
    return s;
}

// common/log.h's verbosity threshold for a level's name; none for an unknown name
std::optional<int> parse_log_level(const std::string & s) {
    if (s == "debug") return LOG_LEVEL_DEBUG;
    if (s == "info") return LOG_LEVEL_INFO;
    if (s == "warn") return LOG_LEVEL_WARN;
    if (s == "error") return LOG_LEVEL_ERROR;
    return std::nullopt;
}

lb_log_level to_lb_level(ggml_log_level level) {
    switch (level) {
        case GGML_LOG_LEVEL_DEBUG: return LB_LOG_DEBUG;
        case GGML_LOG_LEVEL_WARN:  return LB_LOG_WARN;
        case GGML_LOG_LEVEL_ERROR: return LB_LOG_ERROR;
        default:                   return LB_LOG_INFO;
    }
}

// Installed from lb_runtime_init on. Error lines go to this thread's lb_error_capture, if any (F51). Then, without
// an app callback, llama.cpp's default; with one, the same filter as common_log_default_callback (common/log.cpp)
// and the app's callback, called outside the lock: llama's threads don't queue behind a slow logger, and the
// callback may log or swap the logger itself.
void log_trampoline(ggml_log_level level, const char * text, void * /*user*/) {
    auto & s = state();
    const ggml_log_level raw = level;
    std::shared_ptr<log_entry> entry;
    bool call = false;
    {
        std::lock_guard<std::mutex> lk(s.log_mtx);
        if (level == GGML_LOG_LEVEL_CONT) {
            level = s.last_level;
        } else {
            s.last_level = level;
        }
        entry = s.log;
        call = entry && common_log_get_verbosity(level) <= common_log_get_verbosity_thold();
        if (call) entry->calls++;  // counted under the lock, so lb_runtime_set_log sees it before it swaps
    }
    if (t_capture && level == GGML_LOG_LEVEL_ERROR && text) t_capture->append(text);
    if (!entry) {
        common_log_default_callback(raw, text, nullptr);
        return;
    }
    if (!call) return;
    const log_entry * outer = t_log_entry;
    t_log_entry = entry.get();
    entry->cb(entry->user, to_lb_level(level), text);
    t_log_entry = outer;
    {
        std::lock_guard<std::mutex> lk(s.log_mtx);
        entry->calls--;
    }
    s.log_idle.notify_all();
}

const char * device_type_name(enum ggml_backend_dev_type t) {
    switch (t) {
        case GGML_BACKEND_DEVICE_TYPE_CPU:   return "cpu";
        case GGML_BACKEND_DEVICE_TYPE_GPU:   return "gpu";
        case GGML_BACKEND_DEVICE_TYPE_IGPU:  return "igpu";
        case GGML_BACKEND_DEVICE_TYPE_ACCEL: return "accel";
        case GGML_BACKEND_DEVICE_TYPE_META:  return "meta";
    }
    return "unknown";
}

// Port of ggml_backend_load_best (ggml/src/ggml-backend-reg.cpp, b13151; unchanged since b12052) that opens the CPU
// variants by file name instead of listing a directory: Android can dlopen a library by name straight from an
// uncompressed APK, so apps don't need extracted native libraries (findings F25). Each variant reports how well it
// fits this CPU through ggml_backend_score; the best one is loaded.
lb_result<ggml_backend_reg_t> load_cpu_backend(const std::string & backend_dir) {
    std::string best_path;
    int best_score = 0;
    std::string files = LB_CPU_BACKEND_FILES;
    size_t start = 0;
    while (start <= files.size()) {
        const size_t comma = files.find(',', start);
        const std::string name = files.substr(start, comma == std::string::npos ? std::string::npos : comma - start);
        start = comma == std::string::npos ? files.size() + 1 : comma + 1;
        if (name.empty()) continue;
        const std::string path = backend_dir.empty() ? name : backend_dir + "/" + name;
        const std::unique_ptr<void, int (*)(void *)> handle(dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL), dlclose);
        if (!handle) continue;
        using score_fn_t = int (*)(void);
        auto score_fn = reinterpret_cast<score_fn_t>(dlsym(handle.get(), "ggml_backend_score"));
        const int score = score_fn ? score_fn() : 0;
        if (score > best_score) {
            best_score = score;
            best_path = path;
        }
    }
    if (best_path.empty()) {
        return lb_error{LB_ERR_INTERNAL, "no CPU backend could be loaded (" + std::string(LB_CPU_BACKEND_FILES) + ")" +
                                             (backend_dir.empty() ? std::string() : " from " + backend_dir)};
    }
    ggml_backend_reg_t reg = ggml_backend_load(best_path.c_str());
    if (!reg) return lb_error{LB_ERR_INTERNAL, "failed to load CPU backend " + best_path};
    return reg;
}

json reg_device_names(ggml_backend_reg_t reg) {
    json names = json::array();
    for (size_t i = 0; i < ggml_backend_reg_dev_count(reg); i++) {
        names.push_back(ggml_backend_dev_name(ggml_backend_reg_dev_get(reg, i)));
    }
    return names;
}

// One optional backend from the config's "backends" (D24).
struct backend_request {
    std::string name;
    std::vector<std::string> files;
    std::vector<std::pair<std::string, std::string>> env;
};

lb_result<std::vector<backend_request>> parse_backends(const json & value) {
    std::vector<backend_request> out;
    if (!value.is_array()) {
        return lb_invalid_arg("backends must be an array");
    }
    for (const auto & entry : value) {
        if (!entry.is_object()) {
            return lb_invalid_arg("each backend must be an object {name, files, env}");
        }
        backend_request b;
        for (const auto & item : entry.items()) {
            const std::string & key = item.key();
            const json & v = item.value();
            if (key == "name" && v.is_string() && !v.get<std::string>().empty()) {
                b.name = v.get<std::string>();
            } else if (key == "files" && v.is_array() && !v.empty()) {
                for (const auto & f : v) {
                    if (!f.is_string() || f.get<std::string>().empty()) {
                        return lb_invalid_arg("backend files must be non-empty strings");
                    }
                    b.files.push_back(f.get<std::string>());
                }
            } else if (key == "env" && v.is_object()) {
                for (const auto & kv : v.items()) {
                    if (!kv.value().is_string()) {
                        return lb_invalid_arg("backend env values must be strings: " + kv.key());
                    }
                    b.env.emplace_back(kv.key(), kv.value().get<std::string>());
                }
            } else {
                return lb_invalid_arg("unknown or mistyped backend key: " + key);
            }
        }
        if (b.name.empty() || b.files.empty()) {
            return lb_invalid_arg("each backend needs a name and at least one file");
        }
        if (b.name == "cpu") {
            return lb_invalid_arg("backend name cpu is reserved for the built-in CPU backend");
        }
        for (const auto & other : out) {
            if (other.name == b.name) {
                return lb_invalid_arg("backend listed twice: " + b.name);
            }
        }
        out.push_back(std::move(b));
    }
    return out;
}

// Loads one optional backend after its env is set. A failure is returned as the reason, never thrown: an optional
// backend can't stop the runtime. ggml says why only in its log, so the reason is its error
// line (as for model loads, F51). Runs under the runtime lock: setenv isn't safe against getenv on other threads,
// and this is before any of llama.cpp's own threads exist.
json load_optional_backend(const backend_request & b, const std::string & backend_dir) {
    const auto failed = [&](const std::string & reason) {
        return json{{"name", b.name}, {"loaded", false}, {"error", reason}, {"devices", json::array()}};
    };
    for (const auto & kv : b.env) setenv(kv.first.c_str(), kv.second.c_str(), 1);
    json devices = json::array();
    // a backend's init or device query may throw; past lb_runtime_init's extern "C" that would be std::terminate
    try {
        for (const auto & file : b.files) {
            const std::string path = backend_dir.empty() ? file : backend_dir + "/" + file;
            lb_error_capture errors;
            ggml_backend_reg_t reg = ggml_backend_load(path.c_str());
            if (!reg) {
                const std::string reason = errors.first_line();
                return failed(reason.empty() ? "failed to load " + path : reason);
            }
            for (const auto & d : reg_device_names(reg)) devices.push_back(d);
        }
    } catch (const std::exception & e) {
        return failed(std::string("threw: ") + e.what());
    } catch (...) {
        return failed("threw an unknown exception");
    }
    return {{"name", b.name}, {"loaded", true}, {"error", nullptr}, {"devices", devices}};
}

// What lb_runtime_init's config says
struct runtime_config {
    std::string backend_dir;
    std::vector<backend_request> backends;
    int verbosity = LOG_LEVEL_WARN;
};

lb_result<runtime_config> parse_runtime_config(const json & cfg) {
    runtime_config out;
    for (const auto & item : cfg.items()) {
        const std::string & key = item.key();
        const json & value = item.value();
        if (key == "backend_dir" && value.is_string()) {
            out.backend_dir = value.get<std::string>();
        } else if (key == "backends") {
            lb_result<std::vector<backend_request>> parsed = parse_backends(value);
            if (!parsed.ok()) return parsed.error();
            out.backends = std::move(parsed.value());
        } else if (key == "log_level" && value.is_string()) {
            const std::optional<int> level = parse_log_level(value.get<std::string>());
            if (!level) return lb_error{LB_ERR_INVALID_ARG, "log_level must be debug, info, warn or error"};
            out.verbosity = *level;
        } else {
            return lb_error{LB_ERR_INVALID_ARG, "unknown or mistyped config key: " + key};
        }
    }
    return out;
}

// The "loaded" answer of lb_runtime_backends: the CPU backend first, whose failure fails the runtime, then the
// optional ones, whose failures are only reported. Their devices are known before any model loads, since the
// backends come only from the config's list.
lb_result<json> load_backends(const runtime_config & config) {
    const lb_result<ggml_backend_reg_t> cpu = load_cpu_backend(config.backend_dir);
    if (!cpu.ok()) return cpu.error();
    json loaded = json::array();
    loaded.push_back(
        {{"name", "cpu"}, {"loaded", true}, {"error", nullptr}, {"devices", reg_device_names(cpu.value())}});
    for (const auto & b : config.backends) loaded.push_back(load_optional_backend(b, config.backend_dir));
    return loaded;
}

}  // namespace

char * lb_strdup(const std::string & s) {
    char * out = static_cast<char *>(std::malloc(s.size() + 1));
    if (!out) throw std::bad_alloc();
    std::memcpy(out, s.c_str(), s.size() + 1);
    return out;
}

char * lb_json_strdup(const json & j) { return lb_strdup(j.dump_safe()); }

void lb_set_error(char ** error_json, const std::string & message, const char * code) {
    if (!error_json) return;
    json e = {{"error", message}};
    if (code) e["code"] = code;
    *error_json = lb_json_strdup(e);
}

lb_error_capture::lb_error_capture() : prev_(t_capture) { t_capture = &text_; }
lb_error_capture::~lb_error_capture() { t_capture = prev_; }

std::string lb_error_capture::first_line() const {
    std::string line = text_.substr(0, text_.find('\n'));
    while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) line.pop_back();
    return line;
}

bool lb_runtime_is_initialized() {
    auto & s = state();
    std::lock_guard<std::mutex> lk(s.mtx);
    return s.initialized;
}

extern "C" {

const char * lb_version(void) { return "llamabro " LB_VERSION " llama.cpp " LB_LLAMA_BUILD; }

void lb_string_free(char * s) { std::free(s); }

lb_status lb_runtime_init(const char * config_json, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;

        json cfg;
        try {
            cfg = json::parse(config_json ? config_json : "{}");
        } catch (const std::exception & e) {
            return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, std::string("invalid config JSON: ") + e.what()});
        }
        if (!cfg.is_object()) {
            return lb_report(error_json, lb_error{LB_ERR_INVALID_ARG, "config must be a JSON object"});
        }
        const lb_result<runtime_config> config = parse_runtime_config(cfg);
        if (!config.ok()) return lb_report(error_json, config.error());

        auto & s = state();
        std::lock_guard<std::mutex> lk(s.mtx);
        const std::string canonical = cfg.dump_safe();
        if (s.initialized) {
            if (canonical == s.config) return LB_OK;
            return lb_report(error_json, lb_error{LB_ERR_ALREADY_INITIALIZED,
                                                  "runtime already initialized with a different config: " + s.config});
        }

        // same order as llama_server() in tools/server/server.cpp: common_init, then the backend. Each step is safe
        // to repeat if an earlier init failed (start_gc returns when already running).
        common_init();
        common_log_set_verbosity_thold(config.value().verbosity);
        llama_log_set(log_trampoline, nullptr);  // replaces common_init's default, which it calls when the app has none
        server_stream_session_manager_start();   // once per process, as llama_server() does
        // Our backend goes in before llama_backend_init: with an empty registry it calls ggml_backend_load_all, which
        // scans the executable's and the current directory and loads GGML_BACKEND_PATH. Backends come only from
        // our list (findings F35). llama-server too loads backends before llama_backend_init when given --device.
        lb_result<json> loaded = load_backends(config.value());
        if (!loaded.ok()) return lb_report(error_json, loaded.error());
        llama_backend_init();

        s.backends = std::move(loaded.value());
        s.config = canonical;
        s.initialized = true;
        return LB_OK;
    });
}

void lb_runtime_set_log(lb_log_cb cb, void * user) {
    auto & s = state();
    {
        std::unique_lock<std::mutex> lk(s.log_mtx);
        std::shared_ptr<log_entry> old = std::move(s.log);
        if (cb) s.log = std::make_shared<log_entry>(log_entry{cb, user});
        // Wait for calls of the old callback on other threads, so the caller may release the old `user` on return:
        // the count drops under the same mutex, which orders those calls before this return. A call on this thread
        // (set_log from inside the old callback) is still running and finishes after we return.
        if (old) {
            const int own = t_log_entry == old.get() ? 1 : 0;
            s.log_idle.wait(lk, [&] { return old->calls <= own; });
        }
    }
    llama_log_set(log_trampoline, nullptr);  // without a callback it forwards to llama.cpp's default
}

char * lb_runtime_backends(void) {
    return lb_guard(static_cast<char *>(nullptr), nullptr, [&]() -> char * {
        auto & s = state();
        std::lock_guard<std::mutex> lk(s.mtx);
        return s.initialized ? lb_json_strdup(s.backends) : lb_strdup("[]");
    });
}

char * lb_runtime_devices(void) {
    return lb_guard(static_cast<char *>(nullptr), nullptr, [&]() -> char * {
        json out = json::array();
        for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
            ggml_backend_dev_t dev = ggml_backend_dev_get(i);
            size_t free = 0, total = 0;
            ggml_backend_dev_memory(dev, &free, &total);
            out.push_back({
                {"name", ggml_backend_dev_name(dev)},
                {"description", ggml_backend_dev_description(dev)},
                {"type", device_type_name(ggml_backend_dev_type(dev))},
                {"memory_free", free},
                {"memory_total", total},
            });
        }
        return lb_json_strdup(out);
    });
}

}  // extern "C"
