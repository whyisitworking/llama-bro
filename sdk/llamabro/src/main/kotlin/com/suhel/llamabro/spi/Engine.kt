package com.suhel.llamabro.spi

import com.suhel.llamabro.InternalLlamaBroApi

/**
 * The native layer as the Kotlin API sees it: the JNI engine in production, a fake in tests. Public only for
 * `llamabro-testing` ([D27](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d27),
 * [D104](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d104)); apps never implement it.
 */
@InternalLlamaBroApi
public interface Engine {
    /** null = ok, else the error JSON. */
    public fun init(configJson: String): String?

    /**
     * `lb_runtime_set_log`: [listener] gets each log line with the C API's `lb_log_level` (the ordinal of
     * [com.suhel.llamabro.LogLevel]); null restores llama.cpp's default logging.
     */
    public fun setLog(listener: ((level: Int, text: String) -> Unit)?)

    /** `lb_runtime_devices` JSON. */
    public fun devices(): String

    /** `lb_runtime_backends` JSON. The default is the CPU alone, loaded, for engines with no other backend. */
    public fun backends(): String = """[{"name":"cpu","loaded":true,"error":null,"devices":["CPU"]}]"""

    /** `lb_fit_estimate` JSON. Fakes have no memory measurement by default. */
    public fun fitEstimate(configJson: String): String =
        """{"fits":null,"n_ctx":null,"n_ctx_min":4096,"used_min_mib":0,"used_max_mib":null,"budget_mib":null}"""

    /**
     * `lb_model_load`. A real engine throws on failure. [onProgress] answers whether to go on: `false` stops the load
     * at that tick, and the engine frees what it read and throws [NativeError] with [NativeError.CANCELLED]
     * ([D67](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d67)).
     */
    public fun load(configJson: String, onProgress: (Float) -> Boolean): EngineModel

    /**
     * `lb_read_fd`: the whole file behind [fd], read from offset 0, and [fd] left open with its offset unchanged
     * ([D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84): a descriptor in chat content
     * is read once into bytes). Throws [NativeError] when it can't be read.
     */
    public fun readFd(fd: Int): ByteArray
}

/** A loaded model (`lb_model`). */
@InternalLlamaBroApi
public interface EngineModel {
    /** `lb_model_info` JSON. */
    public val infoJson: String

    /**
     * `lb_model_request_with` (`lb_model_request` when [attachments] is empty): [endpoint] is the C API's name for the
     * route (`llamabro.h`). One method with no overloads, so a wrapper delegating with `by` can't miss one.
     * [attachments] go beside the body
     * ([D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84)): a transcription's `file`,
     * or, on the chat routes, the file behind each `lb-attachment:<name>` placeholder in a content part's
     * `image_url.url` or `input_audio.data`, which the native side writes into the body as a data URL. They are read
     * before this returns, so a descriptor may be closed and bytes reused once it has. Callbacks may arrive before this
     * returns. A real engine throws [NativeError] if the request
     * couldn't start, with [NativeError.CLOSED] when the model is closed.
     */
    public fun request(
        endpoint: String,
        paramsJson: String?,
        body: ByteArray,
        attachments: List<EngineAttachment>,
        sink: RequestSink,
    ): EngineRequest

    /** Cancels every request, waits for their terminal events, frees the model. */
    public fun close()
}

/**
 * A file sent beside a request (`lb_attachment`,
 * [D84](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d84)): [name] is the placeholder's
 * (`"0"` for `lb-attachment:0`) or the form field (`"file"` for a transcription), [mime] its type (`audio/wav`,
 * `image/png`), and the bytes come from one source: a path or a descriptor, read natively, or bytes, copied across JNI
 * once.
 */
@InternalLlamaBroApi
public sealed class EngineAttachment {
    public abstract val name: String
    public abstract val mime: String

    /**
     * A file the native side opens and reads.
     *
     * @property path the file's path.
     */
    public class Path(override val name: String, override val mime: String, public val path: String) :
        EngineAttachment()

    /**
     * An open descriptor the native side reads from offset 0 and leaves open: the caller closes it.
     *
     * @property fd the descriptor's number.
     */
    public class Fd(override val name: String, override val mime: String, public val fd: Int) : EngineAttachment()

    /**
     * Bytes already in memory.
     *
     * @property bytes the bytes to send.
     */
    public class Bytes(override val name: String, override val mime: String, public val bytes: ByteArray) :
        EngineAttachment()
}

/** A request running on a model (`lb_request`). */
@InternalLlamaBroApi
public interface EngineRequest {
    /**
     * `lb_request_cancel`, which is idempotent: stops the request. Its one terminal event follows soon after:
     * [RequestSink.onCancelled], or [RequestSink.onDone] if the response had already ended.
     */
    public fun cancel()

    /**
     * `lb_request_send`: one client event of a realtime request
     * ([D97](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d97)), copied and queued in order.
     * Answers the `lb_status` as a [NativeError] constant: [NativeError.OK], [NativeError.INVALID_ARG] for another
     * endpoint's request, or [NativeError.CANCELLED] once the conversation has closed. Never after [free].
     */
    public fun send(message: ByteArray): Int = NativeError.INVALID_ARG

    /** Only after the terminal event. */
    public fun free()
}

/** A request's events: chunks of the HTTP body with its status, then exactly one of [onDone] or [onCancelled]. */
@InternalLlamaBroApi
public interface RequestSink {
    /** A chunk of the body. The sink owns [data] from here: an engine hands a fresh array each time. */
    public fun onChunk(httpStatus: Int, data: ByteArray)

    /** The response ended. */
    public fun onDone()

    /** The request was cancelled ([EngineRequest.cancel], or the model closing). */
    public fun onCancelled()
}
