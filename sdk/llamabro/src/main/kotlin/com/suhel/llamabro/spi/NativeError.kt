package com.suhel.llamabro.spi

import com.suhel.llamabro.InternalLlamaBroApi

/**
 * A failed native call: [status] is `lb_status`, [errorJson] is the C API's `{"error": "..."}`, with `"code"` set for a
 * missing file (`file_not_found`) or too little memory (`insufficient_memory`). Public under the opt-in marker so
 * that an [Engine] in `llamabro-testing` can fail a load as the native side does.
 */
@InternalLlamaBroApi
public class NativeError(public val status: Int, public val errorJson: String) : RuntimeException(errorJson) {
    /** The `lb_status` codes, as [status] reports them. */
    public companion object {
        /** `LB_OK`: what a call answers when it worked (the status of `lb_request_send`). */
        public const val OK: Int = 0

        /** `LB_ERR_INVALID_ARG`: the caller's mistake; for `lb_request_send`, a request that is not a realtime one. */
        public const val INVALID_ARG: Int = 1

        /** `LB_ERR_ALREADY_INITIALIZED`: runtime init ran before in this process, with a different config. */
        public const val ALREADY_INITIALIZED: Int = 2

        /** `LB_ERR_LOAD_FAILED`: a model file is missing, or llama.cpp could not load or measure it. */
        public const val LOAD_FAILED: Int = 4

        /** `LB_ERR_INTERNAL`: the bridge failed on something unexpected (out of memory, an exception). */
        public const val INTERNAL: Int = 5

        /**
         * `LB_ERR_CANCELLED`: the load's progress callback said stop
         * ([D67](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d67)), or a send reached a
         * conversation that had ended.
         */
        public const val CANCELLED: Int = 6

        /** `LB_ERR_CLOSED`: the model is being freed, so it takes no new request. */
        public const val CLOSED: Int = 7
    }
}
