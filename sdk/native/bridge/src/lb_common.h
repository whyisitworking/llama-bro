// Helpers shared by the bridge's translation units.
#pragma once

#include "llamabro.h"
#include "json.h"  // llama.cpp common/json.h: the JSON type server-context uses

#include <optional>
#include <string>
#include <utility>
#include <variant>

using json = common_json;                 // same alias as tools/server/server-common.h

char * lb_strdup(const std::string & s);  // malloc'd copy; free with lb_string_free
// The text of a JSON the bridge returns: invalid UTF-8 (a GGUF's metadata, a file name) is replaced, never thrown
char * lb_json_strdup(const json & j);
// {"error": message}, plus "code" when given (lb_model_load: "file_not_found", "insufficient_memory";
// lb_fit_estimate: "file_not_found")
void lb_set_error(char ** error_json, const std::string & message, const char * code = nullptr);

// Why a bridge helper failed, carried to the C API boundary as is (D213): the status the call returns, the message
// and the optional "code" of its error_json
struct lb_error {
    lb_status status;
    std::string message;
    const char * code = nullptr;
};

inline lb_error lb_invalid_arg(std::string message) { return lb_error{LB_ERR_INVALID_ARG, std::move(message)}; }

constexpr int64_t kMiB = 1024 * 1024;

// A helper's value or its lb_error. C++17 has no std::expected (the bridge builds as C++17, CMakeLists.txt).
template <typename T>
class [[nodiscard]] lb_result {
public:
    lb_result(T value) : v_(std::move(value)) {}
    lb_result(lb_error error) : v_(std::move(error)) {}
    bool ok() const { return v_.index() == 0; }
    T & value() { return std::get<0>(v_); }
    const T & value() const { return std::get<0>(v_); }
    lb_error & error() { return std::get<1>(v_); }
    const lb_error & error() const { return std::get<1>(v_); }

private:
    std::variant<T, lb_error> v_;
};

template <>
class [[nodiscard]] lb_result<void> {
public:
    lb_result() = default;
    lb_result(lb_error error) : error_(std::move(error)) {}
    bool ok() const { return !error_; }
    lb_error & error() { return error_.value(); }
    const lb_error & error() const { return error_.value(); }

private:
    std::optional<lb_error> error_;
};

// The one place an lb_error becomes the C API's answer: error_json gets its message and code, the status is returned
inline lb_status lb_report(char ** error_json, const lb_error & e) {
    lb_set_error(error_json, e.message, e.code);
    return e.status;
}

// Collects the ERROR lines llama.cpp logs on this thread while it lives. llama.cpp reports why a model failed to
// load only in its log (llama_model_load: "error loading model: ..."), so the bridge reads it there (F51).
class lb_error_capture {
public:
    lb_error_capture();
    ~lb_error_capture();
    lb_error_capture(const lb_error_capture &) = delete;
    lb_error_capture & operator=(const lb_error_capture &) = delete;
    std::string first_line() const;  // the first error logged, without its newline; empty if none
private:
    std::string text_;
    std::string * prev_;
};
bool lb_runtime_is_initialized();

// Runs the body of an extern "C" function. A C++ exception must not leave one: past a C or JNI frame it is
// std::terminate. Anything the body does not handle itself becomes `fallback`, with its message in error_json.
template <typename R, typename F>
R lb_guard(R fallback, char ** error_json, F && body) noexcept {
    try {
        return body();
    } catch (const std::exception & e) {
        try {
            lb_set_error(error_json, std::string("internal error: ") + e.what());
        } catch (...) {
        }
    } catch (...) {
        try {
            lb_set_error(error_json, "internal error");
        } catch (...) {
        }
    }
    return fallback;
}
