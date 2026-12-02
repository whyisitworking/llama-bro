package com.suhel.llamabro.demo.models

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.suhel.llamabro.demo.data.SettingsRepository
import com.suhel.llamabro.demo.eventually
import com.suhel.llamabro.demo.runtime.ModelHost
import com.suhel.llamabro.hub.CachedModel
import com.suhel.llamabro.hub.HfModel
import com.suhel.llamabro.testing.FakeLlamaBro
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

/** A [ModelRepository] over the fake hub, a fake scheduler and real settings, for the tests of it. */
abstract class ModelRepositoryFixture {
    @get:Rule val folder = TemporaryFolder()
    protected val scopes = mutableListOf<CoroutineScope>()

    protected val swift = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q4_K_M")
    protected val swiftQ8 = HfModel.parse("unsloth/Qwen3.5-0.8B-GGUF:Q8_0")
    protected val other = HfModel.parse("someone/Some-Model-GGUF:Q4_K_M")
    protected val third = HfModel.parse("someone/Third-GGUF:Q4_K_M")

    protected val testHub = TestHub()
    protected val hub get() = testHub.hub
    protected val scheduler = FakeScheduler()
    protected val settings: SettingsRepository by lazy {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also(scopes::add)
        SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
    }

    @After fun stop() {
        scopes.forEach { it.cancel() }
        testHub.close()
    }

    /** A repository whose launches run on the caller's thread, so a `get` has finished when it returns. */
    protected fun repository(
        host: ModelHost? = null,
        lastUsed: Flow<Map<String, Long>> = flowOf(emptyMap()),
        installed: suspend () -> List<CachedModel> = { hub.installed() },
    ): ModelRepository {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined).also(scopes::add)
        return ModelRepository(hub, settings, scheduler, scope, host, lastUsed, installed)
    }

    /** A model nobody downloads: pausing it is a step that leaves a trace ([settle]). */
    protected val bystander = HfModel.parse("someone/Bystander-GGUF:Q4_K_M")

    /** Returns once every step asked before it has run: steps run one at a time, in the order asked. */
    protected fun ModelRepository.settle() {
        val before = scheduler.cancelled.count { it == bystander }
        pause(bystander)
        runBlocking {
            eventually("the steps asked before it ran") { scheduler.cancelled.count { it == bystander } > before }
        }
    }

    /** A host over the fake engine that loads the hub's installed copies, as the app's does. */
    protected fun host(): ModelHost {
        val hostScope = CoroutineScope(SupervisorJob() + Dispatchers.Default).also(scopes::add)
        return ModelHost(FakeLlamaBro().llamaBro, { hub.installedModel(it) }, hostScope)
    }

    protected suspend fun ModelRepository.stateBecomes(model: HfModel, wanted: (DownloadStatus) -> Boolean) =
        withTimeout(5_000) { state(model).first(wanted) }

    /** The pending set is written to settings a moment after `get` returns; wait for [wanted] rather than race it. */
    protected suspend fun ModelRepository.downloadingIs(wanted: List<HfModel>) =
        withTimeout(5_000) { downloading.first { it == wanted } }
}
