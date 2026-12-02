package com.suhel.llamabro.hub

import com.suhel.llamabro.hub.internal.HttpTransport
import com.suhel.llamabro.hub.internal.HubPhase
import com.suhel.llamabro.hub.internal.JvmStorage
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import java.io.File

/** Child process used to kill a transfer at a precise cache mutation phase, named as a [HubPhase]. */
internal object HubChildMain {
    @JvmStatic fun main(args: Array<String>) {
        val (cachePath, endpoint, ref, phaseName) = args.toList()
        val phase = HubPhase.valueOf(phaseName)
        val cache = File(cachePath)
        val config =
            HubConfig {
                this.endpoint = endpoint
                cacheDir = cache
            }
        val hub =
            LlamaBroHub(
                config,
                cache,
                HttpTransport(endpoint, null, null),
                JvmStorage(),
                onPhase = { reached ->
                    if (reached == phase) {
                        println(reached.name)
                        System.out.flush()
                        // holds the lock at this phase until the parent test kills this process
                        Thread.sleep(60_000)
                    }
                },
            )
        runBlocking { hub.download(HfModel(ref)).toList() }
    }
}
