package com.suhel.llamabro.demo.testing

import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.suhel.llamabro.LlamaBro
import com.suhel.llamabro.demo.AppContainer
import com.suhel.llamabro.demo.DemoApp
import com.suhel.llamabro.demo.StrictGuards
import com.suhel.llamabro.demo.audio.SessionFocus
import com.suhel.llamabro.demo.data.ImageStore
import com.suhel.llamabro.demo.data.TokenStore
import com.suhel.llamabro.demo.models.WorkDownloadScheduler
import com.suhel.llamabro.demo.tearDown
import com.suhel.llamabro.hub.LlamaBroHub
import java.io.File

/**
 * The application of every instrumented test. Its container is rebuilt from a [TestConfig] by [use], and the app runs
 * under every StrictMode guard (D240): each violation is recorded and `TestAppRule` fails the test for it (set the
 * instrumentation argument `strictMode` to `false` to look at a failure without it).
 */
class TestDemoApp : DemoApp() {
    private var config = TestConfig.fresh()
    private var current: AppContainer? = null

    override val container: AppContainer
        get() = synchronized(this) { current ?: build(config).also { current = it } }

    // recorded rather than flashed; only code outside the app's APK is let off ([StrictViolations])
    override fun guard() {
        if (InstrumentationRegistry.getArguments().getString("strictMode") != "false") {
            StrictGuards.install(StrictViolations::record)
        }
    }

    /**
     * Every instrumented test talks to the fake Hugging Face server that `demo/scripts/check.sh` starts (adb reverse).
     */
    override val hubEndpoint: String get() = "http://127.0.0.1:18190/"

    /** Tests run their own recovery (`container.chats.recoverInterrupted()`), so nothing touches storage at launch. */
    override fun onStartup() = Unit

    /** Replaces the container with one built from [newConfig]; the previous one is closed and its files deleted. */
    fun use(newConfig: TestConfig): AppContainer =
        synchronized(this) {
            release()
            config = newConfig
            container
        }

    /** Closes the current container and deletes the files of its config. */
    fun release() =
        synchronized(this) {
            val closing = current
            current = null
            tearDown("AppContainer.close()", wait = { closing?.close() }) { deleteFiles(config) }
        }

    private fun build(c: TestConfig): AppContainer =
        AppContainer(
            app = this,
            llamaBro = c.llamaBro ?: LlamaBro.create(this, llamaBroConfig),
            hub = c.hub ?: LlamaBroHub.create(this, hubConfig),
            streamer = c.streamer,
            scheduler = c.scheduler ?: WorkDownloadScheduler(lazy { WorkManager.getInstance(this) }),
            discoveryOverride = c.discovery,
            asksForNotifications = c.asksForNotifications,
            databaseName = c.databaseName,
            settingsName = c.settingsName,
            clock = c.clock,
            tokenStore = TokenStore(this, File(filesDir, c.tokenFileName)),
            images = ImageStore(File(filesDir, c.imagesDirName)),
            microphone = c.microphone,
            voiceMicrophone = c.voiceMicrophone,
            speech = c.speech,
            voiceSpeech = { rate, _ -> PacedSpeech(rate) },
            voiceFocus = { SessionFocus.None },
            chatLibraryOverride = c.chatLibrary,
            askTitle = c.askTitle,
        )

    private fun deleteFiles(c: TestConfig) {
        deleteDatabase(c.databaseName)
        File(filesDir, "datastore/${c.settingsName}.preferences_pb").delete()
        File(filesDir, c.tokenFileName).delete()
        File(filesDir, c.imagesDirName).deleteRecursively()
    }
}
