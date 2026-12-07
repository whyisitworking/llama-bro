// lb_request_*: one llama-server route handler call per request.
//
// Each request runs on its own detached thread, as an HTTP worker thread does in llama-server. The
// thread builds a server_http_req, calls the ex_wrapper'd handler, pumps res->next() for streams and
// reports each chunk, then exactly one terminal event. The lb_request is ref-counted: one reference
// for the caller (dropped by lb_request_free) and one for the thread.
//
// Cancel sets the flag read by req.should_stop. The stream returns from next() at its next result or
// polling tick (server-queue.cpp server_response_reader::next, HTTP_POLLING_SECONDS); destroying the
// response then posts the cancel task to the server loop (server-queue.cpp server_response_reader::stop).
//
// Attachments (D84, F55) are read on the caller's thread, before the request's thread starts, so the caller may release
// its bytes or descriptor when the call returns. The request's thread owns the buffers: a transcription's audio moves
// into server_http_req::files, which upstream's handler reads as a multipart upload; for other routes each placeholder
// becomes a base64 data URL in the body. The buffers live no longer than the req, which ends before the terminal event.
// With a media_dir (llama-server's media root), a chat's or embedding's path attachment is not read: the bridge checks
// its first bytes, links it into that directory under a random name and writes file://<name>, so llama-server reads the
// file itself (F157: ~100 ms less per turn with three voice notes). The link lives until the terminal event, so the
// file must too. A caller-written file:// reaches only that directory.
//
// Realtime (D97): the "realtime" endpoint runs upstream's /v1/realtime WebSocket handler (server-context.cpp
// ws_realtime) on the request's thread with an in-memory connection: lb_request_send queues a client event, which the
// handler reads as a text message; each message it sends is one CHUNK. A cancel is the client closing the socket.
#include "model.h"
#include "routes.h"
#include "upstream.h"

#include "base64.hpp"

#include <atomic>
#include <cerrno>
#include <cctype>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <iterator>
#include <memory>
#include <random>
#include <stdexcept>
#include <string_view>
#include <unordered_map>
#include <utility>
#include <vector>

#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

struct lb_request {
    std::atomic<int> refs{2};           // caller + thread
    std::atomic<bool> stop{false};
    std::function<bool()> should_stop;  // server_http_req keeps a reference to this
    lb_request_cb cb = nullptr;
    void * user = nullptr;

    // realtime only: the client's events, read by upstream's handler through mem_conn
    bool realtime = false;
    std::mutex rt_mtx;
    std::condition_variable rt_cv;
    std::deque<std::string> inbox;
    bool rt_closed = false;     // the connection is closed, by either side
    bool server_ended = false;  // the handler closed it first: DONE, even if a cancel follows
    std::mutex cb_mtx;          // the handler sends from two threads (its reader and its result loop)

    void request_stop() {
        stop.store(true);
        std::lock_guard<std::mutex> lk(rt_mtx);
        rt_cv.notify_all();
    }
};

namespace {

constexpr const char * kPlaceholder = "lb-attachment:";

// read_fd's first buffer when the descriptor's size isn't known (not a regular file, or one whose size reads 0); it
// doubles as it fills
constexpr size_t kUnsizedReadBytes = 64 * 1024;

// is_audio_file's check needs this many bytes (RIFF....WAVE)
constexpr size_t kAudioSniffBytes = 12;

// What read_head reads of a path attachment that will be linked: enough for is_audio_file
constexpr size_t kLinkedHeadBytes = 16;
static_assert(kLinkedHeadBytes >= kAudioSniffBytes, "read_head must read what is_audio_file checks");

std::atomic<int> g_live_attachments{0};

// Counts the attachments alive, for the tests that check a request frees them (lb_attachments_live). A member, so
// `attachment` keeps the rule of zero: a field added to it is moved without anyone listing it.
struct live_token {
    live_token() { g_live_attachments++; }
    live_token(live_token &&) noexcept { g_live_attachments++; }
    live_token(const live_token &) = delete;
    live_token & operator=(live_token &&) noexcept { return *this; }
    live_token & operator=(const live_token &) = delete;
    ~live_token() { g_live_attachments--; }
};

// One attachment's bytes, read once
struct attachment {
    std::string name;
    std::string mime;
    std::string filename;  // a path's base name, as an upload would carry it
    std::string link;      // its name in the media root when linked (sent as file://), else empty
    raw_buffer data;
    live_token counted;
};

// lb_read_fd's buffer, handed to the caller as is: malloc'd, so lb_buffer_free is free(), with no copy at the end
struct malloc_buffer {
    uint8_t * p = nullptr;
    size_t n = 0;
    ~malloc_buffer() { std::free(p); }
    uint8_t * data() { return p; }
    size_t size() const { return n; }
    void resize(size_t size) {
        auto * q = static_cast<uint8_t *>(std::realloc(p, size ? size : 1));
        if (!q) throw std::bad_alloc();
        p = q;
        n = size;
    }
    void clear() { resize(0); }
    // resize()'s realloc already gives the spare memory back; read_fd calls this for its raw_buffer (a std::vector),
    // whose resize keeps the capacity
    void shrink_to_fit() {}
};

// Reads the whole file behind fd from offset 0 with pread, so the caller's offset is untouched, or with read when the
// descriptor can't seek (a pipe, a socket). Never closes fd. Returns 0, or the errno that stopped it.
template <typename Buffer>
int read_fd(int fd, Buffer & out) {
    struct stat st{};
    if (fstat(fd, &st) != 0) return errno;
    // +1: a sized file's EOF arrives in the same read
    out.resize(S_ISREG(st.st_mode) && st.st_size > 0 ? static_cast<size_t>(st.st_size) + 1 : kUnsizedReadBytes);
    size_t len = 0;
    bool seekable = true;
    while (true) {
        if (len == out.size()) out.resize(out.size() * 2);
        const ssize_t n = seekable ? pread(fd, out.data() + len, out.size() - len, static_cast<off_t>(len))
                                   : read(fd, out.data() + len, out.size() - len);
        if (n < 0) {
            if (errno == EINTR) continue;
            if (seekable && errno == ESPIPE && len == 0) {
                seekable = false;
                continue;
            }
            const int e = errno;
            out.clear();
            return e;
        }
        if (n == 0) break;
        len += static_cast<size_t>(n);
    }
    const size_t cap = out.size();
    out.resize(len);
    if (cap - len > len / 4) out.shrink_to_fit();  // a pipe's doubling; a file's one spare byte isn't worth a copy
    return 0;
}

std::string fd_error(int fd, int e) { return "cannot read descriptor " + std::to_string(fd) + ": " + std::strerror(e); }

// An attachment that can't be read is the caller's mistake (llamabro.h: "a bad attachment")
lb_error read_error(const char * path, int e) {
    return lb_invalid_arg(std::string("cannot read ") + path + ": " + std::strerror(e));
}

// A descriptor closed when it goes out of scope
class unique_fd {
public:
    explicit unique_fd(int fd) : fd_(fd) {}
    unique_fd(unique_fd && o) noexcept : fd_(std::exchange(o.fd_, -1)) {}
    unique_fd(const unique_fd &) = delete;
    unique_fd & operator=(const unique_fd &) = delete;
    unique_fd & operator=(unique_fd &&) = delete;
    ~unique_fd() {
        if (fd_ >= 0) close(fd_);
    }
    int get() const { return fd_; }

private:
    int fd_;
};

lb_result<unique_fd> open_for_read(const char * path) {
    const int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        const int e = errno;
        return lb_invalid_arg(std::string("cannot open ") + path + ": " + std::strerror(e));
    }
    return unique_fd(fd);
}

lb_result<raw_buffer> read_path(const char * path) {
    lb_result<unique_fd> fd = open_for_read(path);
    if (!fd.ok()) return fd.error();
    raw_buffer out;
    if (const int e = read_fd(fd.value().get(), out)) return read_error(path, e);
    return out;
}

// WAV, MP3 or FLAC by their first bytes: the formats llama.cpp decodes (b13046 tools/mtmd/mtmd-helper.cpp
// audio_helpers::is_audio_file); anything else it would try as an image. One addition, as Kotlin's Media.isAudio: an
// MPEG sync word must also be layer I-III, since an ADTS AAC header has the sync word with layer bits 00, passes
// upstream's check, then fails to decode.
bool is_audio_file(const char * buf, size_t len) {
    if (len < kAudioSniffBytes) return false;
    const auto byte = [buf](size_t i) { return static_cast<unsigned char>(buf[i]); };
    const bool is_wav = memcmp(buf, "RIFF", 4) == 0 && memcmp(buf + 8, "WAVE", 4) == 0;
    const bool is_mp3 =
        memcmp(buf, "ID3", 3) == 0 || (byte(0) == 0xFF && (byte(1) & 0xE0) == 0xE0 && (byte(1) & 0x06) != 0);
    const bool is_flac = memcmp(buf, "fLaC", 4) == 0;
    return is_wav || is_mp3 || is_flac;
}

// The links a request made in the media root, removed when it ends (or never starts)
struct media_links {
    std::vector<std::string> paths;
    media_links() = default;
    media_links(media_links && o) noexcept : paths(std::exchange(o.paths, {})) {}  // the moved-from one removes nothing
    media_links(const media_links &) = delete;
    media_links & operator=(const media_links &) = delete;
    media_links & operator=(media_links &&) = delete;
    ~media_links() { remove(); }
    void remove() {
        for (const auto & p : paths) unlink(p.c_str());
        paths.clear();
    }
};

// The first n bytes of a file, enough for is_audio_file
lb_result<raw_buffer> read_head(const char * path, size_t n) {
    lb_result<unique_fd> fd = open_for_read(path);
    if (!fd.ok()) return fd.error();
    raw_buffer out(n);
    ssize_t got;
    do {
        got = read(fd.value().get(), out.data(), n);
    } while (got < 0 && errno == EINTR);
    if (got < 0) return read_error(path, errno);
    out.resize(static_cast<size_t>(got));
    return out;
}

// Links path into media_root under a random name with path's extension; returns the name, or empty if it can't
std::string link_into(const std::string & media_root, const char * path) {
    const std::unique_ptr<char, decltype(&std::free)> target(realpath(path, nullptr), &std::free);
    if (!target) return "";
    static std::atomic<uint64_t> counter{0};
    std::random_device rd;
    char name[64];
    const char * dot = std::strrchr(path, '.');
    const char * slash = std::strrchr(path, '/');
    std::string ext = dot && (!slash || dot > slash) ? std::string(dot) : std::string(".bin");
    if (ext.size() > 8 || ext.find_first_of(":*?\"<>|/\\ ") != std::string::npos) ext = ".bin";
    // 128 random bits (D87: a caller-written file:// reaches only media_root, whose names can't be guessed), plus a
    // counter so two links never collide
    std::snprintf(name, sizeof(name), "%08x%08x%08x%08x%016llx", rd(), rd(), rd(), rd(),
                  static_cast<unsigned long long>(counter.fetch_add(1)));
    const std::string file = std::string(name) + ext;
    if (symlink(target.get(), (media_root + file).c_str()) != 0) return "";
    return file;
}

std::string data_url(const attachment & a) {
    std::string url = "data:" + a.mime + ";base64,";
    url.reserve(url.size() + base64::required_encode_size(a.data.size()));
    base64::encode(a.data.begin(), a.data.end(), std::back_inserter(url));
    return url;
}

// One media field of a content part: replaced when its value is exactly "lb-attachment:<name>". Returns whether it was.
// Throws std::invalid_argument for a placeholder with no attachment of that name.
bool fill_field(json & part, const char * holder, const char * field, const std::vector<attachment> & atts) {
    if (!part.contains(holder) || !part.at(holder).is_object()) return false;
    json & obj = part.at(holder);
    if (!obj.contains(field) || !obj.at(field).is_string()) return false;
    const std::string s = obj.at(field).get<std::string>();
    if (s.rfind(kPlaceholder, 0) != 0) return false;
    const std::string name = s.substr(std::strlen(kPlaceholder));
    for (const auto & a : atts) {
        if (a.name == name) {
            obj[field] = a.link.empty() ? data_url(a) : "file://" + a.link;
            return true;
        }
    }
    throw std::invalid_argument("no attachment for the placeholder \"" + s + "\"");
}

// One content array's media parts: image_url.url and input_audio.data, the two fields media arrives in
// (server-common.cpp oaicompat_content_load_media). Returns whether anything was replaced.
bool fill_parts(json & content, const std::vector<attachment> & atts) {
    if (!content.is_array()) return false;
    bool replaced = false;
    for (auto & part : content) {
        if (!part.is_object()) continue;
        replaced = fill_field(part, "image_url", "url", atts) || replaced;
        replaced = fill_field(part, "input_audio", "data", atts) || replaced;
    }
    return replaced;
}

// Replaces each placeholder that is the whole value of a content part's image_url.url or input_audio.data with the
// attachment's data URL: in a chat body, the parts of messages[].content[]; in an embeddings body, the parts of
// {"content": [...]} entries in "input" (or "content", as handle_embeddings_impl reads it), one entry or an array of
// them. Other bodies are left alone, and so is everything else in these two (a message's text, response_format,
// tools, a text input). The body is written again only when something was replaced.
void write_placeholders(std::string & body, const std::vector<attachment> & atts, lb_body kind) {
    if (kind != lb_body::chat && kind != lb_body::embeddings) return;
    if (body.find(kPlaceholder) == std::string::npos) return;
    json j = json::parse_no_throw(body);
    if (j.is_discarded() || !j.is_object()) return;
    bool replaced = false;
    if (kind == lb_body::chat) {
        if (!j.contains("messages") || !j.at("messages").is_array()) return;
        for (auto & msg : j.at("messages")) {
            if (msg.is_object() && msg.contains("content")) replaced = fill_parts(msg.at("content"), atts) || replaced;
        }
    } else {
        const char * key = j.contains("input") ? "input" : "content";
        if (!j.contains(key)) return;
        json & prompt = j.at(key);
        auto entry = [&](json & e) {
            if (e.is_object() && e.contains("content")) replaced = fill_parts(e.at("content"), atts) || replaced;
        };
        if (prompt.is_array()) {
            for (auto & e : prompt) entry(e);
        } else {
            entry(prompt);
        }
    }
    if (replaced) body = j.dump_safe();
}

// RFC 3986 percent-encoding of one query component, keeping only the unreserved characters. Upstream's
// build_query_string (server-http.cpp) also leaves sub-delimiters alone and writes a space as +; both decode alike.
std::string encode_query_component(const std::string & s) {
    static const char hex[] = "0123456789ABCDEF";
    std::string out;
    for (const unsigned char c : s) {
        if (std::isalnum(c) || c == '-' || c == '.' || c == '_' || c == '~') {
            out += static_cast<char>(c);
        } else {
            out += '%';
            out += hex[c >> 4];
            out += hex[c & 15];
        }
    }
    return out;
}

// The endpoint a request goes to: its route and, for an HTTP route, the model's handler (null for realtime)
struct request_target {
    const lb_route * route;
    const server_http_context::handler_t * handler;
};

// params_json as server_http_req carries it: each value by name, and the query string
struct request_params {
    std::map<std::string, std::string> map;
    std::string query;
};

// The attachments as read on the caller's thread, or why one couldn't be (then atts is empty)
struct attachments_read {
    std::vector<attachment> atts;
    std::string error;
    media_links links;
};

// Everything a request's thread owns
struct request_job {
    lb_model * m;
    lb_request * r;
    server_http_context::handler_t handler;
    const lb_route * route;
    request_params params;
    std::string body;
    attachments_read read;
};

void release(lb_request * r) {
    if (r->refs.fetch_sub(1) == 1) delete r;
}

// The end of a request's thread, in the one order that is safe: the terminal event, then out of the model's set
// (which lb_model_free waits on), then the thread's reference. `m` may be freed from the erase on, so nothing touches
// it after.
void finish(lb_model * m, lb_request * r, bool cancelled) {
    r->cb(r->user, cancelled ? LB_EVENT_CANCELLED : LB_EVENT_DONE, 0, nullptr, 0);
    {
        std::lock_guard<std::mutex> lk(m->mtx);
        m->requests.erase(r);
        m->cv.notify_all();
    }
    release(r);
}

void run_request(request_job job) {
    lb_request * r = job.r;
    bool cancelled = false;
    {
        // the attachments become what upstream's handler reads: the upload's files for a transcription or speech, data
        // URLs in the body for the rest. A bad attachment is a bad request, answered as ex_wrapper answers one (400),
        // with "lb_code": "attachment" so the SDK knows it by its code rather than by its words
        std::map<std::string, uploaded_file> files;
        const bool uploads = lb_route_takes_uploads(*job.route);
        auto prepare = [&](const server_http_req &) -> server_http_res_ptr {
            if (!job.read.error.empty()) {
                json error_data = format_error_response(job.read.error, ERROR_TYPE_INVALID_REQUEST);
                error_data["lb_code"] = "attachment";
                auto res = std::make_unique<server_http_res>();
                res->status = json_value(error_data, "code", 400);
                res->data = safe_json_to_str({{"error", error_data}});
                return res;
            }
            if (!uploads) {
                write_placeholders(job.body, job.read.atts, job.route->body);
                job.read.atts.clear();  // in the body now, or not wanted by this route
            }
            return nullptr;
        };
        const server_http_req no_req{{}, {}, {}, {}, {}, {}, r->should_stop};
        server_http_res_ptr failed = ex_wrapper(prepare)(no_req);
        if (uploads && !failed) {
            for (auto & a : job.read.atts) files[a.name] = uploaded_file{std::move(a.data), a.filename, a.mime};
        }

        // req must outlive the response: a stream keeps a pointer to it (server-stream.cpp:611-629)
        server_http_req req{std::move(job.params.map),
                            {},
                            job.route->upstream_path,
                            std::move(job.params.query),
                            std::move(job.body),
                            std::move(files),
                            r->should_stop};
        // ex_wrapper turns exceptions into an error response
        server_http_res_ptr res = failed ? std::move(failed) : job.handler(req);
        const int status = res->status;

        if (res->is_stream()) {
            bool has_next = true;
            while (has_next) {
                std::string chunk;
                try {
                    has_next = res->next(chunk);
                } catch (const std::exception & e) {
                    SRV_ERR("llamabro: stream failed: %s\n", e.what());
                    has_next = false;
                }
                if (r->stop.load()) break;  // nothing reaches the caller after a cancel
                if (!chunk.empty()) r->cb(r->user, LB_EVENT_CHUNK, status, chunk.data(), chunk.size());
            }
        } else if (!r->stop.load()) {
            r->cb(r->user, LB_EVENT_CHUNK, status, res->data.data(), res->data.size());
        }
        cancelled = r->stop.load();  // requested before the stream ended

        // destroying the response is what sends the cancel to the server loop (server-queue.cpp:603)
        res->on_complete();
        res.reset();
        job.read.atts.clear();  // with req's files, freed at the end of this scope: before the terminal event
        job.read.links.remove();
    }

    finish(job.m, r, cancelled);
}

// The WebSocket upstream's realtime handler talks to, in memory: read() takes what lb_request_send queued, send() is
// one CHUNK. Closed by either side: a cancel (the client) or the handler's close() (the server).
class mem_conn final : public server_http_context::ws_conn {
public:
    explicit mem_conn(lb_request * r) : r_(r) {}

    int read(std::string & msg) override {
        std::unique_lock<std::mutex> lk(r_->rt_mtx);
        r_->rt_cv.wait(lk, [this] { return !r_->inbox.empty() || r_->stop.load() || r_->rt_closed; });
        if (r_->stop.load() || r_->rt_closed) return 0;
        msg = std::move(r_->inbox.front());
        r_->inbox.pop_front();
        return 1;
    }
    bool send(const std::string & msg) override {
        std::lock_guard<std::mutex> lk(r_->cb_mtx);
        if (!is_open()) return false;  // nothing reaches the caller after a cancel
        r_->cb(r_->user, LB_EVENT_CHUNK, 200, msg.data(), msg.size());
        return true;
    }
    bool send_binary(const std::string & msg) override { return send(msg); }
    bool is_open() const override {
        std::lock_guard<std::mutex> lk(r_->rt_mtx);
        return !r_->stop.load() && !r_->rt_closed;
    }
    void close() override {
        std::lock_guard<std::mutex> lk(r_->rt_mtx);
        if (!r_->rt_closed && !r_->stop.load()) r_->server_ended = true;
        r_->rt_closed = true;
        r_->rt_cv.notify_all();
    }

private:
    lb_request * r_;
};

void run_realtime(lb_model * m, lb_request * r, server_http_context::ws_handler_t handler, const lb_route & route,
                  request_params params) {
    {
        mem_conn conn(r);
        // req must outlive the handler, as an HTTP worker's does
        const server_http_req req{std::move(params.map), {}, route.upstream_path, std::move(params.query), {}, {},
                                  r->should_stop};
        try {
            handler(req, conn);  // returns once the conversation has ended, its threads joined
        } catch (const std::exception & e) {
            SRV_ERR("llamabro: realtime failed: %s\n", e.what());
        }
        conn.close();
    }
    bool cancelled;
    {
        std::lock_guard<std::mutex> lk(r->rt_mtx);
        cancelled = !r->server_ended;  // a cancel closed it before the handler did
    }
    finish(m, r, cancelled);
}

lb_result<void> check_request_args(const lb_model * m, const char * endpoint, lb_request_cb cb, lb_request ** out,
                                   const lb_attachment * atts, size_t n_atts) {
    if (!m) return lb_invalid_arg("model is NULL");
    if (!endpoint) return lb_invalid_arg("endpoint is NULL");
    if (!cb) return lb_invalid_arg("cb is NULL");
    if (!out) return lb_invalid_arg("out is NULL");
    if (n_atts > 0 && !atts) return lb_invalid_arg("atts is NULL but n_atts is " + std::to_string(n_atts));
    return {};
}

lb_result<request_target> resolve_endpoint(const lb_model & m, const char * endpoint, size_t body_len, size_t n_atts) {
    const lb_route * route = lb_find_route(endpoint);
    if (route && route->body == lb_body::websocket) {
        // a WebSocket: no body or attachments, the client's events come through lb_request_send
        if (body_len > 0 || n_atts > 0) {
            return lb_invalid_arg("realtime takes no body or attachments: send events with lb_request_send");
        }
        if (!m.routes || !m.routes->ws_realtime) return lb_invalid_arg("this model has no realtime route");
        return request_target{route, nullptr};
    }
    const auto it = route ? m.endpoints.find(route->name) : m.endpoints.end();
    if (it == m.endpoints.end()) return lb_invalid_arg(std::string("unknown endpoint \"") + endpoint + "\"");
    return request_target{route, &it->second};
}

lb_result<void> check_attachments(const lb_attachment * atts, size_t n_atts, bool needs_mime) {
    std::unordered_map<std::string_view, size_t> first_of;  // each name's first attachment
    for (size_t i = 0; i < n_atts; i++) {
        const lb_attachment & a = atts[i];
        const std::string which = "attachment " + std::to_string(i);
        if (!a.name || !*a.name) return lb_invalid_arg(which + " has no name");
        const std::string named = which + " (\"" + a.name + "\")";
        const int sources = (a.path ? 1 : 0) + (a.fd >= 0 ? 1 : 0) + (a.data ? 1 : 0);
        if (sources == 0) return lb_invalid_arg(named + " has no source: set one of path, fd or data");
        if (sources > 1) return lb_invalid_arg(named + " has more than one source: set only one of path, fd or data");
        if (needs_mime && (!a.mime || !*a.mime))
            return lb_invalid_arg(named + " has no mime, which this endpoint needs");
        const auto [first, fresh] = first_of.emplace(a.name, i);
        if (!fresh) return lb_invalid_arg(named + " repeats the name of attachment " + std::to_string(first->second));
    }
    return {};
}

lb_result<request_params> parse_params(const char * params_json) {
    request_params out;
    if (!params_json || !*params_json) return out;
    json p;
    try {
        p = json::parse(params_json);
    } catch (const std::exception & e) {
        return lb_invalid_arg(std::string("params_json is not valid JSON: ") + e.what());
    }
    if (!p.is_object()) return lb_invalid_arg("params_json must be a JSON object");
    for (const auto & item : p.items()) {
        if (!item.value().is_string()) return lb_invalid_arg("params_json \"" + item.key() + "\" must be a string");
        out.map[item.key()] = item.value().get<std::string>();
        out.query += (out.query.empty() ? "" : "&") + encode_query_component(item.key()) + "=" +
                     encode_query_component(out.map[item.key()]);
    }
    return out;
}

// One attachment's bytes into b, or why they can't be read (empty when they were). With a media_root, a path is
// linked there instead of read, its first bytes kept for is_audio_file; a path that can't be linked is read.
std::string read_source(const lb_attachment & a, attachment & b, const std::string * media_root, media_links & links) {
    if (a.path) {
        const char * slash = std::strrchr(a.path, '/');
        b.filename = slash ? slash + 1 : a.path;
        if (media_root) {
            lb_result<raw_buffer> head = read_head(a.path, kLinkedHeadBytes);
            if (!head.ok()) return head.error().message;
            b.data = std::move(head.value());
            b.link = link_into(*media_root, a.path);
            if (!b.link.empty()) {
                links.paths.push_back(*media_root + b.link);
                return "";
            }
        }
        lb_result<raw_buffer> whole = read_path(a.path);
        if (!whole.ok()) return whole.error().message;
        b.data = std::move(whole.value());
    } else if (a.fd >= 0) {
        if (const int e = read_fd(a.fd, b.data)) return fd_error(a.fd, e);
    } else {
        b.data.assign(a.data, a.data + a.len);
    }
    return "";
}

// Reads every attachment, stopping at the first that fails. Its error goes to the request, which answers it as a bad
// request; the call itself succeeds.
attachments_read read_attachments(const lb_model & m, const lb_route & route, const lb_attachment * atts,
                                  size_t n_atts) {
    attachments_read out;
    const bool transcription = route.body == lb_body::transcription;
    // a chat's or embedding's path attachment is linked into the media root instead of read, when there is one
    const bool link_paths = !m.params.media_path.empty() && lb_route_takes_media_links(route);
    try {
        out.atts.reserve(n_atts);
        for (size_t i = 0; i < n_atts && out.error.empty(); i++) {
            const lb_attachment & a = atts[i];
            attachment & b = out.atts.emplace_back();
            b.name = a.name;
            b.mime = a.mime ? a.mime : "";
            const std::string why = read_source(a, b, link_paths ? &m.params.media_path : nullptr, out.links);
            const bool audio = transcription || b.mime.rfind("audio/", 0) == 0;
            if (!why.empty()) {
                out.error = "attachment \"" + b.name + "\": " + why;
            } else if (audio && !is_audio_file(reinterpret_cast<const char *>(b.data.data()), b.data.size())) {
                out.error = "attachment \"" + b.name +
                            "\" is not WAV, MP3 or FLAC audio, the formats llama.cpp decodes; record WAV or convert "
                            "it first";
            }
        }
    } catch (const std::bad_alloc &) {
        out.error = "attachments too large to read into memory";
    }
    if (!out.error.empty()) out.atts.clear();  // the request only reports the error
    return out;
}

// Registers the request with the model and starts its thread. The lb_request is owned here until the thread has
// started; it then holds the thread's reference and the caller's.
lb_result<lb_request *> start_request(lb_model & m, lb_request_cb cb, void * user, const request_target & target,
                                      request_params params, std::string_view body, attachments_read read) {
    auto owned = std::make_unique<lb_request>();
    lb_request * r = owned.get();
    r->cb = cb;
    r->user = user;
    r->realtime = target.route->body == lb_body::websocket;
    r->should_stop = [r]() { return r->stop.load(); };
    {
        std::lock_guard<std::mutex> lk(m.mtx);
        if (m.closing) return lb_error{LB_ERR_CLOSED, "the model is being freed"};
        m.requests.insert(r);
    }
    try {
        if (r->realtime) {
            std::thread(run_realtime, &m, r, m.routes->ws_realtime, std::cref(*target.route), std::move(params))
                .detach();
        } else {
            std::thread(run_request, request_job{&m, r, *target.handler, target.route, std::move(params),
                                                 std::string(body), std::move(read)})
                .detach();
        }
    } catch (...) {
        std::lock_guard<std::mutex> lk(m.mtx);
        m.requests.erase(r);
        m.cv.notify_all();
        return lb_error{LB_ERR_INTERNAL, "could not start the request's thread"};
    }
    return owned.release();
}

}  // namespace

void lb_model_cancel_all_requests(lb_model * m) {
    std::unique_lock<std::mutex> lk(m->mtx);
    m->closing = true;
    for (lb_request * r : m->requests) r->request_stop();
    m->cv.wait(lk, [m] { return m->requests.empty(); });
}

int lb_attachments_live() { return g_live_attachments.load(); }

extern "C" {

lb_status lb_model_request(lb_model * m, const char * endpoint, const char * params_json, const char * body,
                           size_t body_len, lb_request_cb cb, void * user, lb_request ** out, char ** error_json) {
    return lb_model_request_with(m, endpoint, params_json, body, body_len, nullptr, 0, cb, user, out, error_json);
}

lb_status lb_model_request_with(lb_model * m, const char * endpoint, const char * params_json, const char * body,
                                size_t body_len, const lb_attachment * atts, size_t n_atts, lb_request_cb cb,
                                void * user, lb_request ** out, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;
        if (out) *out = nullptr;
        if (lb_result<void> args = check_request_args(m, endpoint, cb, out, atts, n_atts); !args.ok()) {
            return lb_report(error_json, args.error());
        }
        const lb_result<request_target> target = resolve_endpoint(*m, endpoint, body_len, n_atts);
        if (!target.ok()) return lb_report(error_json, target.error());
        const lb_route & route = *target.value().route;
        // the caller's mistakes first, then every read, all before this returns (the caller may release its sources)
        if (lb_result<void> checked = check_attachments(atts, n_atts, route.body != lb_body::transcription);
            !checked.ok()) {
            return lb_report(error_json, checked.error());
        }
        lb_result<request_params> params = parse_params(params_json);
        if (!params.ok()) return lb_report(error_json, params.error());
        attachments_read read = read_attachments(*m, route, atts, n_atts);
        lb_result<lb_request *> started =
            start_request(*m, cb, user, target.value(), std::move(params.value()),
                          std::string_view(body ? body : "", body ? body_len : 0), std::move(read));
        if (!started.ok()) return lb_report(error_json, started.error());
        *out = started.value();
        return LB_OK;
    });
}

void lb_request_cancel(lb_request * r) {
    if (r) r->request_stop();
}

lb_status lb_request_send(lb_request * r, const char * msg, size_t len, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (error_json) *error_json = nullptr;
        if (!r) return lb_report(error_json, lb_invalid_arg("req is NULL"));
        if (!r->realtime) {
            return lb_report(error_json, lb_invalid_arg("not a realtime request: only realtime takes client events"));
        }
        if (!msg && len > 0)
            return lb_report(error_json, lb_invalid_arg("msg is NULL but len is " + std::to_string(len)));
        std::lock_guard<std::mutex> lk(r->rt_mtx);
        if (r->stop.load() || r->rt_closed)
            return lb_report(error_json, {LB_ERR_CANCELLED, "the conversation has closed"});
        r->inbox.emplace_back(msg ? msg : "", len);
        r->rt_cv.notify_all();
        return LB_OK;
    });
}

void lb_request_free(lb_request * r) {
    if (r) release(r);
}

lb_status lb_read_fd(int fd, uint8_t ** out, size_t * out_len, char ** error_json) {
    return lb_guard(LB_ERR_INTERNAL, error_json, [&]() -> lb_status {
        if (out) *out = nullptr;
        if (out_len) *out_len = 0;
        if (error_json) *error_json = nullptr;
        if (!out || !out_len) return lb_report(error_json, lb_invalid_arg(!out ? "out is NULL" : "out_len is NULL"));
        malloc_buffer data;  // out of memory reaches lb_guard as LB_ERR_INTERNAL, as in lb_fit_estimate
        if (const int e = fd < 0 ? EBADF : read_fd(fd, data))
            return lb_report(error_json, lb_invalid_arg(fd_error(fd, e)));
        data.resize(data.size());  // never NULL, even for an empty file
        *out = data.p;
        *out_len = data.n;
        data.p = nullptr;  // the caller's now
        return LB_OK;
    });
}

void lb_buffer_free(uint8_t * buf) { std::free(buf); }

}  // extern "C"
