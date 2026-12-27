// Drives the NPU reset spike: a decode whose NPU response never comes, the reset, and the next answer compared with a
// reference. stall-spike MODEL MODE TRIES FAULT LIMIT_MS; MODE keep (the loaded model goes on) or reload (freed and
// loaded again); FAULT 1 (response withheld) or 2 (an op that never returns); 0 only times normal waits.
#include "llama.h"

#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <dlfcn.h>
#include <string>
#include <vector>

static double now_ms() {
    using namespace std::chrono;
    return duration<double, std::milli>(steady_clock::now().time_since_epoch()).count();
}

static long mem_available_mb() {
    FILE * f = fopen("/proc/meminfo", "r");
    char line[256];
    long kb = 0;
    while (f && fgets(line, sizeof(line), f)) {
        if (sscanf(line, "MemAvailable: %ld", &kb) == 1) break;
    }
    if (f) fclose(f);
    return kb / 1024;
}

// open files and the process's own resident memory, for a leak per reset
static std::string held() {
    int n = 0;
    if (DIR * d = opendir("/proc/self/fd")) { while (readdir(d)) n++; closedir(d); }
    long rss = 0, maps = 0;
    char line[512];
    if (FILE * f = fopen("/proc/self/status", "r")) {
        while (fgets(line, sizeof(line), f)) sscanf(line, "VmRSS: %ld", &rss);
        fclose(f);
    }
    if (FILE * f = fopen("/proc/self/maps", "r")) { while (fgets(line, sizeof(line), f)) maps++; fclose(f); }
    return std::to_string(n) + " fds, " + std::to_string(maps) + " maps, RSS " + std::to_string(rss / 1024) + " MB";
}

struct engine {
    llama_model *   model = nullptr;
    llama_context * ctx   = nullptr;
};

static engine load(const char * path) {
    auto mp         = llama_model_default_params();
    mp.n_gpu_layers = 99;
    static ggml_backend_dev_t devs[2] = { ggml_backend_dev_by_name("HTP0"), nullptr };
    mp.devices = devs;
    auto cp     = llama_context_default_params();
    cp.n_ctx    = 2048;
    cp.n_batch  = 1024;  // the prompt is two passes of n_ubatch
    cp.n_ubatch = 512;
    engine e;
    e.model = llama_model_load_from_file(path, mp);
    if (e.model) e.ctx = llama_init_from_model(e.model, cp);
    if (!e.ctx) { printf("LOAD FAILED\n"); exit(2); }
    return e;
}

static void unload(engine & e) {
    llama_free(e.ctx);
    llama_model_free(e.model);
    e = {};
}

// the greedy reply's tokens, or empty when a decode failed; `status` is the first decode's result
static std::string answer(engine & e, const std::string & prompt, int n, int & status) {
    const llama_vocab * vocab = llama_model_get_vocab(e.model);
    std::vector<llama_token> toks(prompt.size() + 8);
    toks.resize(llama_tokenize(vocab, prompt.c_str(), prompt.size(), toks.data(), toks.size(), true, true));
    llama_memory_clear(llama_get_memory(e.ctx), true);
    std::string out;
    status = 0;
    for (int i = 0; i <= n; i++) {
        const int r = llama_decode(e.ctx, llama_batch_get_one(toks.data(), toks.size()));
        llama_synchronize(e.ctx);
        if (i == 0) status = r;
        if (r != 0) return "";
        const float * l = llama_get_logits_ith(e.ctx, -1);
        int best = 0;
        for (int t = 1; t < llama_vocab_n_tokens(vocab); t++) if (l[t] > l[best]) best = t;
        out += std::to_string(best) + " ";
        toks = { best };
    }
    return out;
}

int main(int argc, char ** argv) {
    if (argc < 6) return 1;
    setvbuf(stdout, nullptr, _IOLBF, 0);
    const bool reload = !strcmp(argv[2], "reload");
    const int  tries  = atoi(argv[3]), fault = atoi(argv[4]), limit = atoi(argv[5]);
    llama_log_set([](ggml_log_level lv, const char * t, void *) {
        if (lv == GGML_LOG_LEVEL_ERROR || strstr(t, "SPIKE")) fputs(t, stdout);
    }, nullptr);
    ggml_backend_load_all_from_path(getenv("SPIKE_LIBS"));
    llama_backend_init();
    void * h    = dlopen("libggml-hexagon.so", RTLD_NOW | RTLD_NOLOAD);
    if (!h) { printf("no backend: %s\n", dlerror()); return 2; }
    auto set_fault = (void (*)(int)) dlsym(h, "spike_set_fault");
    auto set_limit = (void (*)(int)) dlsym(h, "spike_set_limit");
    auto lost      = (int (*)()) dlsym(h, "spike_lost_count");
    auto max_wait  = (int64_t (*)()) dlsym(h, "spike_take_max_wait");
    set_limit(limit);

    std::string prompt = "Explain why the sky is blue, step by step, for a curious ten year old. ";
    for (int i = 0; i < 5; i++) prompt += prompt.size() < 1500 ? prompt : "";
    int status = 0;
    const long mem0 = mem_available_mb();
    engine e = load(argv[1]);
    printf("loaded; MemAvailable %ld -> %ld MB; longest wait in load %.1f ms\n", mem0, mem_available_mb(), max_wait() / 1000.0);
    const std::string ref = answer(e, prompt, 24, status);
    printf("reference (%d): %s\nlongest wait %.1f ms\n", status, ref.c_str(), max_wait() / 1000.0);
    printf("reference repeats: %s\n", answer(e, prompt, 24, status) == ref ? "yes" : "NO");

    if (status != 0 || ref.empty()) return 2;

    int good = 0;
    for (int i = 1; fault && i <= tries; i++) {
        const int before = lost();
        double t = now_ms();
        set_fault(fault);
        answer(e, prompt, 0, status);
        const double t_fail = now_ms() - t;
        const bool stalled = lost() == before + 1;
        t = now_ms();
        long freed = 0;
        if (reload) {
            unload(e);
            freed = mem_available_mb();
            e = load(argv[1]);
        }
        int st2 = 0;
        const bool same = answer(e, prompt, 24, st2) == ref;
        const bool ok = stalled && same && st2 == 0 && lost() == before + 1;
        good += ok;
        printf("try %d: %s; stalled %d, decode returned %d after %.0f ms; next answer %s (%d) after %.0f ms; MemAvailable %ld MB, %s%s\n",
               i, ok ? "OK" : "FAIL", stalled, status, t_fail, same ? "same" : "DIFFERENT", st2, now_ms() - t,
               mem_available_mb(), held().c_str(), reload ? (", unloaded " + std::to_string(freed)).c_str() : "");
    }
    unload(e);
    printf("unloaded; MemAvailable %ld MB; %d of %d OK\n", mem_available_mb(), good, fault ? tries : 0);
    return good == (fault ? tries : 0) ? 0 : 3;
}
