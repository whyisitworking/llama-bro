package com.suhel.llamabro.demo.runtime

import com.suhel.llamabro.LlamaBroException
import com.suhel.llamabro.demo.models.Catalog
import com.suhel.llamabro.demo.models.DownloadFailure
import com.suhel.llamabro.demo.models.DownloadStatus
import com.suhel.llamabro.demo.models.Format
import com.suhel.llamabro.demo.models.NotOnPhone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the user can do about a [Limit]: the buttons the design lists, as values the screen maps to components. */
enum class LimitAction {
    TrySmallerSize,
    StartNewChat,
    GetVisionModel,
    UseVisionModel,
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
    val line: String,
    val action: LimitAction?,
    val actionLabel: String?,
    val second: LimitAction? = null,
    val secondLabel: String? = null,
    val dismissible: Boolean = false,
) {
    init {
        require((action == null) == (actionLabel == null)) { "a link has both its action and its label" }
        require((second == null) == (secondLabel == null)) { "a link has both its action and its label" }
    }

    companion object {
        /** A [line] with nothing to do about it and nothing waiting on it: no link, and only its ✕ closes it. */
        fun note(line: String) = Limit(line, null, null, dismissible = true)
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
            "$name is using more memory than was free. Android may close apps in the background.",
            LimitAction.TrySmallerSize,
            "Smaller size",
            dismissible = true,
        )

    /**
     * The model runs on another chip than the one chosen in Settings › Processor (D72, D157), with the gist of why. A
     * note: the reply goes on, on the chip that loaded it. **Settings** opens the choice.
     */
    fun chipFallback(name: String, fallback: ChipFallback) =
        Limit(
            "$name is running on the ${fallback.runsOn.label}: ${fallback.why}.",
            LimitAction.OpenProcessorSettings,
            "Settings",
            dismissible = true,
        )

    /** A load that failed for memory all the same: the phone really had no room. */
    fun insufficientMemory(name: String) =
        Limit(
            "$name needs more memory than this phone has free right now.",
            LimitAction.TrySmallerSize,
            "Smaller size",
            LimitAction.Retry,
            "Try again",
        )

    fun contextExceeded(name: String) =
        Limit(
            "This chat is longer than $name can hold.",
            LimitAction.StartNewChat,
            "Start a new chat",
        )

    fun noVision(name: String, visionModelName: String?) =
        Limit(
            "$name can't see images. ${visionModelName ?: "Qwen3.5 4B"} can.",
            if (visionModelName != null) LimitAction.UseVisionModel else LimitAction.GetVisionModel,
            if (visionModelName != null) "Switch to $visionModelName" else "Get one that can",
        )

    /**
     * The chat holds voice messages its model can't hear (D76): each went as a note saying one was there. A note, so it
     * can be closed; its way out is another model.
     */
    fun cantHear(name: String) =
        Limit(
            "$name can't hear voice messages, so it got a note in their place.",
            LimitAction.SwitchModel,
            "Switch model",
            dismissible = true,
        )

    /** A model that failed to load for a reason with no line of its own ([forLoadFailure] gave none). */
    fun didNotStart(name: String) = Limit("$name didn't start. Try again.", LimitAction.Retry, "Try again")

    /**
     * The microphone permission was refused, for a voice message, dictation or voice mode (D76, D192): Android's own
     * page for the app is where it is given.
     */
    fun microphone() =
        Limit(
            "Llama Bro needs the microphone to hear you.",
            LimitAction.OpenAppSettings,
            "Open settings",
            dismissible = true,
        )

    /**
     * Server mode holds [served] (docs/design/server.md §3): a turn on another model would wait for serving to stop and
     * stall every request meanwhile, so it doesn't start. Switch model offers the served one; Stop serving ends serving
     * and asks the chat's question again, as Try again does.
     */
    fun serving(served: String, name: String) =
        Limit(
            "$served is being served to the Wi-Fi. Stop serving to chat with $name.",
            LimitAction.SwitchModel,
            "Switch model",
            LimitAction.StopServing,
            "Stop serving",
        )

    /**
     * "Use my library" is on but the library couldn't be searched (its embedder failed, or another
     * built it): the reply goes on without it, so this is a note.
     */
    fun libraryNotSearched() =
        Limit(
            "Your library couldn't be searched, so this answer doesn't use it.",
            LimitAction.Retry,
            "Try again",
            dismissible = true,
        )

    fun modelGone(name: String) = Limit("$name isn't on this phone any more.", LimitAction.SwitchModel, "Switch model")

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
                Limit("The connection dropped.", LimitAction.Retry, "Try again")
            }

            failure.kind == DownloadFailure.Kind.RateLimited -> {
                Limit("Hugging Face is busy right now.", LimitAction.Retry, "Try again")
            }

            failure.retryable -> {
                Limit("The download stopped.", LimitAction.Retry, "Try again")
            }

            failure.kind == DownloadFailure.Kind.Unauthorized -> {
                Limit("This model needs a Hugging Face token.", LimitAction.AddToken, "Add token")
            }

            failure.kind == DownloadFailure.Kind.Corrupt -> {
                Limit(
                    "This model's file on Hugging Face is damaged. Try another quantisation.",
                    LimitAction.Retry,
                    "Try again",
                )
            }

            failure.kind == DownloadFailure.Kind.InsufficientStorage -> {
                Limit("There isn't enough space on this phone for this model.", LimitAction.Retry, "Try again")
            }

            else -> {
                Limit("Hugging Face wouldn't give us this file.", LimitAction.Retry, "Try again")
            }
        }

    fun forDownload(status: DownloadStatus.Failed): Limit = forDownload(status.failure)
}

/** The lines of a chat's attached documents (D225). */
object DocumentLimits {
    /** The document is too long to send whole, and nothing on the phone can search it yet: the draft stays. */
    fun needsEmbedder(embedder: String, size: String) =
        Limit(
            "This document is too long to send whole. Get $embedder to search it.",
            LimitAction.GetEmbedder,
            Format.dotted("Get $embedder", size),
        )

    /** Over the embedder's download, which the [needsEmbedder] line started: the draft waits for it. */
    fun embedderArriving(embedder: String) = "This document is too long to send whole. $embedder will search it."

    /** The document was taken and is searched rather than read whole: a note. */
    fun searched() =
        Limit.note(
            "This document is too long to send whole. The model will search it instead.",
        )

    /** A document couldn't be read or searched, so nothing was answered: the question waits. */
    fun notSearched() = Limit("Couldn't search the document.", LimitAction.Retry, "Try again")

    /** A picture or recording of a chat with a document can't be read, so its prompt can't be measured. */
    fun unreadableMedia() = Limit("Couldn't read a photo or recording in this chat.", LimitAction.Retry, "Try again")

    /** [needsEmbedder], for the catalog's. */
    fun needsEmbedder() = Catalog.embedder.run { needsEmbedder(realName, Format.size(modelBytes)) }
}

/** The lines of voice mode (D100), apart from a load's, which [Limits] has. */
object VoiceLimits {
    /** Another app or a call took the microphone from voice mode (D191): a note, nothing to retry. */
    fun microphoneTaken() = Limit.note("Another app or a call took the microphone.")

    /** The phone's microphone records at a rate voice mode can't take: a note, since trying again can't change it. */
    fun microphoneRate() = Limit.note("This phone's microphone records at a rate voice mode can't take.")

    /** Voice mode's session couldn't be set up. */
    fun didNotStart() = Limit("Voice couldn't start.", LimitAction.Retry, "Try again")

    /** The voice model [name] ended its spoken reply early. */
    fun stoppedTalking(name: String) = Limit("$name stopped talking. Try again.", LimitAction.Retry, "Try again")

    /** Voice mode's turn ended in an error from the session. */
    fun couldNotAnswer() = Limit("Voice couldn't answer that.", LimitAction.Retry, "Try again")

    /** A voice turn couldn't be written to the chat (the disk is full): a note; the conversation goes on. */
    fun turnNotKept() = Limit.note("This turn couldn't be kept in the chat. Free some space.")
}
