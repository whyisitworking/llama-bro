package com.suhel.llamabro

/**
 * Every error the SDK raises, mapped from llama-server's error types. Apps catch these; only the SDK
 * creates them. [cause] holds the underlying error where there is one.
 */
public sealed class LlamaBroException(message: String, cause: Throwable?) : Exception(message, cause) {
    /**
     * llama-server refused the request (`invalid_request_error` and the like), or the call was misused.
     * [httpStatus] is upstream's status for the refusal: 400 for `invalid_request_error`, and 401, 403 or 404 for
     * `authentication_error`, `permission_error` or `not_found_error`
     * ([D205](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d205)).
     */
    public class InvalidRequest internal constructor(
        message: String,
        cause: Throwable? = null,
        /** The bridge's code for its own refusals (`attachment`), so the SDK needn't read their words. */
        internal val code: String? = null,
        /** The HTTP status llama-server answered with, 400 unless the refusal is one of the three above. */
        public val httpStatus: Int = 400,
    ) : LlamaBroException(message, cause)

    /**
     * The prompt doesn't fit (`exceed_context_size_error`). Compact or shorten, then retry. The counts are
     * llama-server's `n_prompt_tokens` and `n_ctx`, null if it didn't send them.
     */
    public class ContextExceeded internal constructor(
        /** The prompt's length (`n_prompt_tokens`); null if llama-server didn't send it. */
        public val promptTokens: Int?,
        /** The context's size (`n_ctx`); null if llama-server didn't send it. */
        public val contextSize: Int?,
        message: String,
    ) : LlamaBroException(message, null)

    /**
     * An embedding or rerank input is longer than the batch
     * ([D65](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d65)): llama-server reads each
     * such input in one batch and can't split it. [tokens] is the input's length and [limit] the batch size,
     * `ModelConfig.microBatchSize` (512 by default). Shorten or split the text, or load with a larger `microBatchSize`
     * and `batchSize`; the SDK does neither by itself.
     */
    public class InputTooLong internal constructor(public val tokens: Int, public val limit: Int, message: String) :
        LlamaBroException(message, null)

    /** The model or this build can't do it (`not_supported_error`), e.g. embeddings without an embedding model. */
    public class NotSupported internal constructor(message: String) : LlamaBroException(message, null)

    /** The server can't take the request now (`unavailable_error`). */
    public class Unavailable internal constructor(message: String) : LlamaBroException(message, null)

    /**
     * The chip that runs the model stopped answering in the middle of the request, and was reset (`device_error`,
     * [D296](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d296)). The message names the
     * device, `HTP0` for the NPU. The model stays loaded: send the request again. Every request running on the model
     * fails with it, and what was cached of earlier prompts is read again.
     */
    public class DeviceStalled internal constructor(message: String) : LlamaBroException(message, null)

    /** Any other llama-server error, with its HTTP status; or a reply the SDK couldn't read (status 200). */
    public class ServerError internal constructor(
        /** The HTTP status llama-server answered with; 200 for a reply the SDK couldn't read. */
        public val httpStatus: Int,
        message: String,
        cause: Throwable? = null,
    ) : LlamaBroException(message, cause)

    /**
     * The model didn't load; the message is upstream's reason (llama.cpp only logs it,
     * [F51](https://github.com/whyisitworking/llama-bro/blob/main/docs/research/findings.md#f51)).
     */
    public class ModelLoadFailed internal constructor(
        /** Why the load failed. */
        public val reason: Reason,
        message: String,
        cause: Throwable?,
    ) : LlamaBroException(message, cause) {
        /** Why a load failed; the message has llama.cpp's own reason. */
        public enum class Reason {
            /** The model or projector file is missing or can't be read. */
            FileNotFound,

            /**
             * Not enough free memory for the model at the smallest automatic context (4096 tokens), on any device.
             */
            InsufficientMemory,

            /** Anything else: a damaged or unsupported file, too little memory, a bad setting. See the message. */
            Other,
        }
    }

    /**
     * `DevicePolicy.Only([kind])` couldn't be met: no such device in this app or on this phone, or it failed to load
     * the model. The message has each reason; [cause] is the last load error, if any.
     */
    public class DeviceUnavailable internal constructor(
        public val kind: DeviceKind,
        message: String,
        cause: Throwable?,
    ) : LlamaBroException(message, cause)

    /** The model was closed, before or during the call. */
    public class ModelClosed internal constructor(cause: Throwable? = null) :
        LlamaBroException("model is closed", cause)

    /** `Conversation.compact()` ended at the output limit; the compaction was rolled back. */
    public class CompactionTruncated internal constructor() : LlamaBroException("summary hit the output limit", null)

    /** Another send, resume, regenerate or compaction is running on this conversation (`Conversation.isBusy`). */
    public class Busy internal constructor() :
        LlamaBroException("another send, resume, regenerate or compact is running on this conversation", null)
}
