// A ggml backend library for the host tests only: it has no devices. ggml_backend_init records the value of
// LB_TEST_BACKEND_VALUE as it sees it, so a test can check that a backend's env was set before it initialised, and
// returns NULL when LB_TEST_BACKEND_FAIL is set, the way a backend whose driver is missing does. lb_test_backend_stall
// reports a device that stopped answering, as the NPU's backend does (patch 0010).
#include "ggml-backend-impl.h"
#include "ggml-impl.h"

#include <atomic>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <string>

namespace {

std::string g_seen;
std::atomic<uint64_t> g_stalls{0};

const char * reg_name(ggml_backend_reg_t) { return "LBTEST"; }
size_t reg_device_count(ggml_backend_reg_t) { return 0; }
ggml_backend_dev_t reg_device(ggml_backend_reg_t, size_t) { return nullptr; }

uint64_t stall_count(const char ** device) {
    const uint64_t n = g_stalls;
    *device = n > 0 ? "LBTEST0" : nullptr;
    return n;
}

void * reg_proc_address(ggml_backend_reg_t, const char * name) {
    return std::strcmp(name, "ggml_backend_stall_count") == 0 ? reinterpret_cast<void *>(stall_count) : nullptr;
}

ggml_backend_reg g_reg = {
    /* .api_version = */ GGML_BACKEND_API_VERSION,
    /* .iface       = */ {reg_name, reg_device_count, reg_device, reg_proc_address},
    /* .context     = */ nullptr,
};

}  // namespace

extern "C" {

__attribute__((visibility("default"))) const char * lb_test_backend_seen(void) { return g_seen.c_str(); }

__attribute__((visibility("default"))) void lb_test_backend_stall(void) {
    GGML_LOG_ERROR("LBTEST0 stopped answering\n");
    g_stalls++;
}

__attribute__((visibility("default"))) ggml_backend_reg_t ggml_backend_init(void) {
    const char * v = std::getenv("LB_TEST_BACKEND_VALUE");
    g_seen = v ? v : "";
    return std::getenv("LB_TEST_BACKEND_FAIL") ? nullptr : &g_reg;
}

}  // extern "C"
