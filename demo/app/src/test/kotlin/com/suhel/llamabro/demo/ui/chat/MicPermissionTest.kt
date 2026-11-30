package com.suhel.llamabro.demo.ui.chat

import android.Manifest
import android.app.Application
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.suhel.llamabro.demo.chat.LimitAction
import com.suhel.llamabro.demo.designsystem.patterns.chat.ComposerVoiceActions
import com.suhel.llamabro.demo.eventually
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The microphone's permission, asked for by the mic (D192): the answer comes after the finger has lifted. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class MicPermissionTest : ChatViewModelFixture() {
    @get:Rule val rule = createComposeRule()

    private val asked = mutableListOf<Int>()
    private val registry =
        object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                asked += requestCode
            }
        }
    private lateinit var actions: ComposerVoiceActions

    /** The screen's lifecycle: leaving the app for Android's settings stops it, and coming back resumes it. */
    private val screenLifecycle =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }

    private fun moveTo(state: Lifecycle.State) {
        rule.runOnUiThread { screenLifecycle.lifecycle.currentState = state }
        rule.waitForIdle()
    }

    /** The bar's actions for a model that hears, in a screen that can be rebuilt as a rotation does. */
    private fun show(): Pair<ChatViewModel, StateRestorationTester> {
        val vm =
            runBlocking {
                rememberHearing(swift)
                settings.voice.setSeenMicHint()
                viewModel(recorder = microphone(1), dictating = 10).also {
                    eventually("the mic") { it.composerState.value.showsMic }
                }
            }
        val screen = StateRestorationTester(rule)
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        screen.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides owner,
                LocalLifecycleOwner provides screenLifecycle,
            ) {
                actions = rememberComposerVoiceActions(vm)
            }
        }
        moveTo(Lifecycle.State.RESUMED)
        return vm to screen
    }

    private fun answer(granted: Boolean) {
        rule.runOnUiThread { registry.dispatchResult(asked.single(), granted) }
        rule.waitForIdle()
    }

    /**
     * Waits until [vm] listens, and discards the dictation, which holds the model until then. It is called whatever the
     * test found: the fixture waits for the model to be let go, and would hide a failed assertion.
     */
    private fun endDictation(vm: ChatViewModel) {
        runBlocking {
            eventually("dictating") {
                vm.dictation!!
                    .shown.value
                    ?.preparing == false
            }
        }
        rule.runOnUiThread { vm.dictation!!.discard() }
    }

    @Test fun aGrantAfterAHoldShowsTheLineAndRecordsNothing() {
        val (vm, _) = show()
        assertFalse("no recording, so the mic isn't held", rule.runOnUiThread(actions.onHold))
        answer(granted = true)
        assertNull(vm.voice!!.take.value)
        runBlocking { eventually("the line") { vm.composerState.value.micHint } }
    }

    @Test fun aGrantAfterTheRecordActionRecords() {
        val (vm, screen) = show()
        rule.runOnUiThread { actions.onRecord() }
        assertNull(vm.voice!!.take.value)
        screen.emulateSavedInstanceStateRestore()
        answer(granted = true)
        assertTrue(vm.voice!!.take.value != null)
        assertFalse(vm.composerState.value.micHint)
    }

    @Test fun theRefusalsLineGoesOnceTheMicrophoneIsAllowedWhateverUsesIt() {
        val (vm, _) = show()
        rule.runOnUiThread { actions.onHold() }
        answer(granted = false)
        runBlocking { eventually("the line") { vm.limit.value != null } }
        // allowed in Android's settings meanwhile
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.RECORD_AUDIO)
        rule.runOnUiThread { actions.onDictate!!() }
        try {
            runBlocking { eventually("the line is gone") { vm.limit.value == null } }
        } finally {
            endDictation(vm)
        }
    }

    @Test fun theRefusalsLineGoesOnComingBackWithTheMicrophoneAllowed() {
        val (vm, _) = show()
        rule.runOnUiThread { actions.onHold() }
        answer(granted = false)
        runBlocking { eventually("the line") { vm.limit.value != null } }
        moveTo(Lifecycle.State.CREATED)
        moveTo(Lifecycle.State.RESUMED)
        assertNotNull("still refused", vm.voice!!.limit.value)

        moveTo(Lifecycle.State.CREATED)
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.RECORD_AUDIO)
        moveTo(Lifecycle.State.RESUMED)
        assertNull(vm.voice!!.limit.value)
    }

    @Test fun aGrantAfterATapDictatesAlsoWhenThePhoneWasTurnedMeanwhile() {
        val (vm, screen) = show()
        rule.runOnUiThread { actions.onDictate!!() }
        assertNull(vm.dictation!!.shown.value)
        screen.emulateSavedInstanceStateRestore()
        answer(granted = true)
        endDictation(vm)
        assertNull("not a recording", vm.voice!!.take.value)
    }

    @Test fun aRefusalSaysWhereToAllowItForEveryUseOfTheMic() {
        val (vm, _) = show()
        rule.runOnUiThread { actions.onDictate!!() }
        answer(granted = false)
        runBlocking { eventually("the line") { vm.limit.value?.action == LimitAction.OpenAppSettings } }
        assertEquals("Llama Bro needs the microphone to hear you.", vm.limit.value?.line)
    }

    @Test fun onceAllowedAHoldRecordsAtOnce() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.RECORD_AUDIO)
        val (vm, _) = show()
        assertTrue(rule.runOnUiThread(actions.onHold))
        assertTrue(vm.voice!!.take.value != null)
        assertEquals(emptyList<Int>(), asked)
    }
}
