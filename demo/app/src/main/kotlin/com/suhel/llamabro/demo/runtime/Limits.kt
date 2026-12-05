package com.suhel.llamabro.demo.runtime

import androidx.annotation.StringRes
import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.NotOnPhone
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user can do about a [Limit]: the buttons the design lists, as values the screen maps to components. */
enum class LimitAction {
    TrySmallerSize,
    StartNewChat,
    Retry,
    AddToken,
    SwitchModel,
    OpenProcessorSettings,
    OpenAppSettings,

    /** Downloads the embedder, which searching a long document needs. */
    GetEmbedder,

    /** Server mode holds another model: stop serving it, then the chat's turn goes on (docs/design/server.md §3). */
    StopServing,
}

/**
 * One plain line, with up to two links ([action] with its [actionLabel], [second] with its [secondLabel]). A
 * [dismissible] line is a note, not a wall (nothing waits on it): it has a close button. A line that holds the chat up
 * can't be closed, or its way out would go with it.
 */
data class Limit(
    val line: UiText,
    val action: LimitAction?,
    val actionLabel: UiText?,
    val second: LimitAction? = null,
    val secondLabel: UiText? = null,
    val dismissible: Boolean = false,
) {
    init {
        require((action == null) == (actionLabel == null)) { "a link has both its action and its label" }
        require((second == null) == (secondLabel == null)) { "a link has both its action and its label" }
    }

    companion object {
        /** A [line] with nothing to do about it and nothing waiting on it: no link, and only its ✕ closes it. */
        fun note(line: UiText) = Limit(line, null, null, dismissible = true)
    }
}

/**
 * The note the person closed (its ✕), so the line under the messages leaves it out. Only a [Limit.dismissible] note
 * closes: a line the chat waits on keeps its way out.
 */
class ClosedNotes {
    // the person's ✕: an input
    private val _closed = MutableStateFlow<Limit?>(null)
    val closed: StateFlow<Limit?> = _closed.asStateFlow()

    fun close(limit: Limit?) {
        _closed.value = limit?.takeIf { it.dismissible }
    }
}

/** The plain limit lines, in one place, so the copy is the design's word for word. */
object Limits {
    /**
     * The model loaded although the SDK's memory check said it may not fit (`LoadReport.memoryWarning`, F128): the
     * check can't count the background apps Android closes to make room, so this is a note, not a wall. The reply
     * goes on; the next message clears the line.
     */
    fun memoryWarning(name: String) =
        Limit(
            uiText(R.string.limit_memory_warning, name),
            LimitAction.TrySmallerSize,
            uiText(R.string.common_smaller_size),
            dismissible = true,
        )

    /**
     * The model runs on another chip than the one chosen in Settings › Processor (D72, D157), with the gist of why. A
     * note: the reply goes on, on the chip that loaded it. **Settings** opens the choice.
     */
    fun chipFallback(name: String, fallback: ChipFallback) =
        Limit(
            uiText(R.string.limit_chip_fallback, name, fallback.runsOn.label, fallback.why),
            LimitAction.OpenProcessorSettings,
            uiText(R.string.common_settings),
            dismissible = true,
        )

    /** A load that failed for memory all the same: the phone really had no room. */
    fun insufficientMemory(name: String) =
        Limit(
            uiText(R.string.limit_insufficient_memory, name),
            LimitAction.TrySmallerSize,
            uiText(R.string.common_smaller_size),
            LimitAction.Retry,
            uiText(R.string.common_try_again),
        )

    fun contextExceeded(name: String) =
        Limit(
            uiText(R.string.limit_context_exceeded, name),
            LimitAction.StartNewChat,
            uiText(R.string.common_start_new_chat),
        )

    /** The model can't see the message's pictures: the model sheet is the way out, as for a voice message (D246). */
    fun noVision(name: String) = Limit(uiText(R.string.limit_no_vision, name), LimitAction.SwitchModel, switchModel)

    /**
     * The chat holds voice messages its model can't hear (D76): each went as a note saying one was there. A note, so it
     * can be closed; its way out is another model.
     */
    fun cantHear(name: String) =
        Limit(
            uiText(R.string.limit_cant_hear, name),
            LimitAction.SwitchModel,
            switchModel,
            dismissible = true,
        )

    /** A model that failed to load for a reason with no line of its own ([forLoadFailure] gave none). */
    fun didNotStart(name: String) = Limit(uiText(R.string.limit_did_not_start, name), LimitAction.Retry, tryAgain)

    /** A reported reply reached the developer (D265): the note says so, and its ✕ closes it. */
    fun reportSent() = Limit.note(uiText(R.string.chat_report_sent))

    /**
     * The microphone permission was refused, for a voice message, dictation or voice mode (D76, D192): Android's own
     * page for the app is where it is given.
     */
    fun microphone() =
        Limit(
            uiText(R.string.limit_microphone),
            LimitAction.OpenAppSettings,
            uiText(R.string.limit_open_settings),
            dismissible = true,
        )

    /**
     * Server mode holds [served] (docs/design/server.md §3): a turn on another model would wait for serving to stop and
     * stall every request meanwhile, so it doesn't start. Switch model offers the served one; Stop serving ends serving
     * and asks the chat's question again, as Try again does.
     */
    fun serving(served: String, name: String) =
        Limit(
            uiText(R.string.limit_serving, served, name),
            LimitAction.SwitchModel,
            switchModel,
            LimitAction.StopServing,
            uiText(R.string.common_stop_serving),
        )

    /**
     * "Use my library" is on but the library couldn't be searched (its embedder failed, or another
     * built it): the reply goes on without it, so this is a note.
     */
    fun libraryNotSearched() =
        Limit(
            uiText(R.string.limit_library_not_searched),
            LimitAction.Retry,
            tryAgain,
            dismissible = true,
        )

    fun modelGone(name: String) = Limit(uiText(R.string.limit_model_gone, name), LimitAction.SwitchModel, switchModel)

    /** The line for a model that failed to load or a reply that failed, or null when it needs none. */
    fun forLoadFailure(name: String, error: Exception): Limit? =
        when {
            error is LlamaBroException.ModelLoadFailed &&
                error.reason == LlamaBroException.ModelLoadFailed.Reason.InsufficientMemory -> insufficientMemory(name)

            error is LlamaBroException.ContextExceeded -> contextExceeded(name)

            // deleted between the library read and the load: Try again would fail the same way
            error is NotOnPhone -> modelGone(name)

            else -> null
        }

    /** The line for a failed download (the hub's [failure]). */
    fun forDownload(failure: DownloadFailure): Limit =
        when {
            // what stopped and why, never "paused" for a failure: a pause is the person's own
            failure.kind == DownloadFailure.Kind.Network -> {
                retry(R.string.limit_connection_dropped)
            }

            failure.kind == DownloadFailure.Kind.RateLimited -> {
                retry(R.string.limit_hub_busy)
            }

            failure.retryable -> {
                retry(R.string.limit_download_stopped)
            }

            failure.kind == DownloadFailure.Kind.Unauthorized -> {
                Limit(uiText(R.string.limit_needs_token), LimitAction.AddToken, uiText(R.string.limit_add_token))
            }

            failure.kind == DownloadFailure.Kind.Corrupt -> {
                retry(R.string.limit_file_damaged)
            }

            failure.kind == DownloadFailure.Kind.InsufficientStorage -> {
                retry(R.string.limit_no_space)
            }

            else -> {
                retry(R.string.limit_hub_refused)
            }
        }

    fun forDownload(status: DownloadStatus.Failed): Limit = forDownload(status.failure)
}

/** The lines of a chat's attached documents (D225). */
object DocumentLimits {
    /** The document is too long to send whole, and nothing on the phone can search it yet: the draft stays. */
    fun needsEmbedder(embedder: String, size: UiText) =
        Limit(
            uiText(R.string.limit_document_needs_embedder, embedder),
            LimitAction.GetEmbedder,
            // the one word for starting a download, everywhere (D252)
            uiText(R.string.common_dotted, uiText(R.string.common_download_named, embedder), size),
        )

    /** Over the embedder's download, which the [needsEmbedder] line started: the draft waits for it. */
    fun embedderArriving(embedder: String) = uiText(R.string.limit_document_embedder_arriving, embedder)

    /** The document was taken and is searched rather than read whole: a note. */
    fun searched() = Limit.note(uiText(R.string.limit_document_searched))

    /** A document couldn't be read or searched, so nothing was answered: the question waits. */
    fun notSearched() = retry(R.string.limit_document_not_searched)

    /** A picture or recording of a chat with a document can't be read, so its prompt can't be measured. */
    fun unreadableMedia() = retry(R.string.limit_unreadable_media)

    /** [needsEmbedder], for the catalog's. */
    fun needsEmbedder() = Catalog.embedder.run { needsEmbedder(realName, Format.sizeText(modelBytes)) }
}

/** The lines of voice mode (D100), apart from a load's, which [Limits] has. */
object VoiceLimits {
    /** Another app or a call took the microphone from voice mode (D191): a note, nothing to retry. */
    fun microphoneTaken() = Limit.note(uiText(R.string.limit_microphone_taken))

    /** The phone's microphone records at a rate voice mode can't take: a note, since trying again can't change it. */
    fun microphoneRate() = Limit.note(uiText(R.string.limit_microphone_rate))

    /** Voice mode's session couldn't be set up. */
    fun didNotStart() = retry(R.string.limit_voice_did_not_start)

    /** The voice model [name] ended its spoken reply early. */
    fun stoppedTalking(name: String) = Limit(uiText(R.string.limit_stopped_talking, name), LimitAction.Retry, tryAgain)

    /** Voice mode's turn ended in an error from the session. */
    fun couldNotAnswer() = retry(R.string.limit_voice_could_not_answer)

    /** A voice turn couldn't be written to the chat (the disk is full): a note; the conversation goes on. */
    fun turnNotKept() = Limit.note(uiText(R.string.limit_turn_not_kept))
}

private val tryAgain = uiText(R.string.common_try_again)
private val switchModel = uiText(R.string.common_switch_model)

/** A line whose way out is Try again. */
private fun retry(
    @StringRes line: Int,
) = Limit(uiText(line), LimitAction.Retry, tryAgain)

/**
 * A failed reply's line as the chat database keeps it (`MessageEntity.failure`): a code, not a sentence, so a reply
 * that failed reads in the phone's language at the time it is shown (D264). A coded line is [MARK], a stable key and
 * the model's name, split by [MARK]; rows written before the code keep their English, shown as it is.
 */
object StoredFailure {
    private const val MARK = '\u001F'

    /** The limits a reply can fail with ([Limits.forLoadFailure]), by key; a key never changes once stored. */
    private val lines =
        mapOf(
            "context_exceeded" to R.string.limit_context_exceeded,
            "insufficient_memory" to R.string.limit_insufficient_memory,
            "model_gone" to R.string.limit_model_gone,
        )

    /** The code for [line], or null for a line that isn't one a reply fails with. */
    fun encode(line: UiText): String? {
        val res = line as? UiText.Res ?: return null
        val key = lines.entries.firstOrNull { it.value == res.id }?.key ?: return null
        val name = res.args.singleOrNull() as? String ?: return null
        return "$MARK$key$MARK$name"
    }

    /** The line for a stored [stored]: a coded limit's in the phone's language, any older text as it was written. */
    fun decode(stored: String): UiText {
        if (stored.firstOrNull() != MARK) return stored.asUiText()
        val parts = stored.drop(1).split(MARK, limit = 2)
        val id = lines[parts.first()] ?: return uiText(R.string.common_that_did_not_work)
        return uiText(id, parts.getOrElse(1) { "" })
    }

    /** The line for a failed reply's stored [stored] failure, or the plain one when it kept none. */
    fun lineFor(stored: String?): UiText = stored?.let(::decode) ?: uiText(R.string.common_that_did_not_work)
}
