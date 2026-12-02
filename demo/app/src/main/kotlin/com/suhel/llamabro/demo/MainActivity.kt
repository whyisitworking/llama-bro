package com.suhel.llamabro.demo

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.suhel.llamabro.demo.ui.chat.ChatScreen
import com.suhel.llamabro.demo.ui.shell.AppShell
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    /** Set once the shell knows its layout and start screen; until then the splash stays, so no blank frame shows. */
    @Volatile private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { !ready }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DemoApp).container
        // Readiness comes from the data the shell starts from (the settings and the first scan of the library), not
        // from its composition: under a Compose test rule nothing composes until the activity has drawn, and the
        // splash would hold that first frame forever. A failed read must not hold it either, hence the cap.
        lifecycleScope.launch {
            withTimeoutOrNull(SPLASH_MAX_MILLIS) {
                container.settings.settings.first()
                container.models.library.first()
            }
            ready = true
        }
        setContent {
            AppShell(
                container.screens,
                chatScreen = { id, chrome -> ChatScreen(container.screens, id, chrome) },
                onReady = { ready = true },
                openDownloads = openDownloads,
            )
        }
        when {
            // Recents starts the app again with the intent it was first started with, which was answered then
            savedInstanceState == null -> if (!fromRecents(intent)) answer(intent)

            // an activity made again (a rotation) has its first intent too: asked again only if the shell never took it
            savedInstanceState.getBoolean(DOWNLOADS_PENDING) -> askForDownloads()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(DOWNLOADS_PENDING, downloadsPending)
    }

    private fun answer(intent: Intent) {
        if (intent.action == OPEN_DOWNLOADS) askForDownloads()
    }

    private fun fromRecents(intent: Intent) = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0

    private fun askForDownloads() {
        downloadsPending = true
        downloadsAsked.trySend(Unit)
    }

    // kept until the shell is there to answer it, and across a rotation until it has
    private var downloadsPending = false
    private val downloadsAsked = Channel<Unit>(Channel.CONFLATED)
    private val openDownloads = downloadsAsked.receiveAsFlow().onEach { downloadsPending = false }

    companion object {
        private const val OPEN_DOWNLOADS = "com.suhel.llamabro.demo.OPEN_DOWNLOADS"
        private const val DOWNLOADS_PENDING = "downloadsPending"

        /** Opens Downloads, in the app's activity if it is already open. */
        fun downloads(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(OPEN_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        /** The longest the splash waits for the shell's data. */
        private const val SPLASH_MAX_MILLIS = 2_000L
    }
}
