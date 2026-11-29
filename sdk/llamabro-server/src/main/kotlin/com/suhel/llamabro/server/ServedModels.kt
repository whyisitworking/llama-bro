package com.suhel.llamabro.server

import com.suhel.llamabro.Model

/** What the server serves: the app decides which models exist and which one a request gets. */
public interface ServedModels {
    /** What `GET /v1/models` lists. */
    public suspend fun list(): List<ServedModel>

    /**
     * The model for a request's `model` field (null: the default). The server calls [ServedLease.release] when the
     * request ends, however it ends.
     *
     * @throws ModelUnavailable for an id the app doesn't serve, or when none is loaded.
     */
    public suspend fun acquire(id: String?): ServedLease
}

/**
 * One entry of `GET /v1/models`; [created] is Unix seconds. The app builds these in [ServedModels.list], so the
 * constructor is public ([D206](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d206): a value
 * an app hands to the SDK keeps a public way to build it).
 *
 * @property id What a request's `model` field names to get this model.
 */
public data class ServedModel(val id: String, val created: Long)

/** A model held for one request. */
public interface ServedLease {
    /** The model the request runs on. */
    public val model: Model

    /** Gives the model back; the server calls it when the request ends. */
    public fun release()
}

/**
 * [ServedModels.acquire] has no model for [id]: the server answers 503 when [id] is null (none is loaded) and 404
 * otherwise. The app throws it from its [ServedModels], so the constructor is public
 * ([D206](https://github.com/whyisitworking/llama-bro/blob/main/docs/decisions.md#d206): a value an app hands to the
 * SDK keeps a public way to build it).
 *
 * @property id The `model` field the request named, or null when it named none.
 */
public class ModelUnavailable(public val id: String?) : Exception(if (id == null) "no model loaded" else "no model $id")
