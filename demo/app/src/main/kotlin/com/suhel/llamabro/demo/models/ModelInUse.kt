package com.suhel.llamabro.demo.models

import com.suhel.llamabro.hub.HfModel

/**
 * Whatever keeps a model in memory, as the library needs it to remove a model's files. The chat package's model host
 * implements it, so the library doesn't depend on the chat.
 */
interface ModelInUse {
    /**
     * Runs [delete], the deletion of [key]'s files, once [key] is out of memory, and lets nothing load it until
     * [delete] ends. A load asked for meanwhile waits: it then finds no file, or loads as usual if the deletion failed.
     */
    suspend fun <T> removing(key: HfModel, delete: suspend () -> T): T
}
