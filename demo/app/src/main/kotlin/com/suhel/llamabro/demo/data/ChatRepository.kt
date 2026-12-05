package com.suhel.llamabro.demo.data

import com.suhel.llamabro.demo.R
import com.suhel.llamabro.demo.data.db.ChatDao
import com.suhel.llamabro.demo.data.db.ChatEntity
import com.suhel.llamabro.demo.data.db.FirstRow
import com.suhel.llamabro.demo.data.db.MessageDocument
import com.suhel.llamabro.demo.data.db.MessageEntity
import com.suhel.llamabro.demo.data.db.NEW_CHAT_TITLE
import com.suhel.llamabro.demo.data.db.ReplyStats
import com.suhel.llamabro.demo.data.db.RowFiles
import com.suhel.llamabro.demo.data.settings.Knobs
import com.suhel.llamabro.demo.text.UiText
import com.suhel.llamabro.demo.text.Untranslated
import com.suhel.llamabro.demo.text.asUiText
import com.suhel.llamabro.demo.text.uiText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

enum class MessageKind { User, Assistant, Switch }

/** [Cut]: the reply reached its length limit (D60); it keeps what it wrote and can be continued. */
enum class MessageState { Done, Held, Streaming, Stopped, Cut, Failed }

data class ChatSummary(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val modelKey: String,
    val lastText: String,
    val lastFromUser: Boolean,
    /** True when the last reply was stopped by the user, so a reply with no text can say so. */
    val lastStopped: Boolean = false,
    /** True for a chat that has no message yet (nothing to preview). */
    val isEmpty: Boolean = false,
)

/** [MessageEntity] with typed [kind] and [state] and [images] resolved to files. */
data class StoredMessage(
    val id: Long,
    val chatId: Long,
    val position: Int,
    val kind: MessageKind,
    val text: String,
    val reasoning: String?,
    val reasoningMillis: Long?,
    val images: List<File>,
    val modelKey: String?,
    val sentAt: Long,
    val wordsPerSecond: Double?,
    val state: MessageState,
    val failure: String?,
    /** A finished reply's measurements; null for other messages and for replies stored before they were kept. */
    val stats: ReplyStats? = null,
    /** A voice message's recording (D76); null for any other message. */
    val voice: StoredVoice? = null,
    /** The library's passages a reply used, numbered as it cites them; empty for any other message. */
    val sources: List<Source> = emptyList(),
    /**
     * The library's passages a question was asked with (rag.md): the model reads them before its words, in its turn and
     * in the history after; the chat never shows them. Null for none.
     */
    val passages: String? = null,
    /** The document attached to the message; null for none. */
    val document: MessageDocument? = null,
    /** [document]'s text, read only where a model is about to read it whole; null everywhere else. */
    val documentText: String? = null,
)

/** A row to append; [images] are file names in the [ImageStore]; [sentAt] defaults to the repository's clock. */
data class NewMessage(
    val kind: MessageKind,
    val text: String,
    val images: List<String> = emptyList(),
    val modelKey: String? = null,
    val state: MessageState = MessageState.Done,
    val reasoning: String? = null,
    val sentAt: Long? = null,
    /** A voice message's recording, in the [AudioStore] (D76). */
    val voice: NewVoice? = null,
    /** The document attached to the message, its text in the [DocumentStore]. */
    val document: MessageDocument? = null,
)

/**
 * A partial update: a null field is left as it was. Setting [state] to anything but `Failed` clears [failure] unless
 * a new one is given.
 */
data class MessageChange(
    val text: String? = null,
    val reasoning: String? = null,
    val reasoningMillis: Long? = null,
    val wordsPerSecond: Double? = null,
    val state: MessageState? = null,
    val failure: String? = null,
    val stats: ReplyStats? = null,
    /** The library's passages the reply used; null leaves them as they were. */
    val sources: List<Source>? = null,
    /** A question's library passages; empty takes them away, null leaves them as they were. */
    val passages: String? = null,
    /** Whether the model reads the message's document whole. */
    val documentWhole: Boolean? = null,
)

/** What a chat is titled from (D220): the [question] as the model's prompt gives it, and its [reply]. */
data class Exchange(val question: String, val reply: String)

/** Room is the source of truth for chats (demo design §3). Every call runs on Room's own threads. */
class ChatRepository(
    private val dao: ChatDao,
    private val imageStore: ImageStore,
    private val clock: () -> Long,
    private val audioStore: AudioStore? = null,
    private val documentStore: DocumentStore? = null,
) {
    /** Newest first; a non-blank [query] keeps chats whose title or any message text contains it. */
    fun chats(query: String = ""): Flow<List<ChatSummary>> {
        val q = query.trim()
        val pattern =
            if (q.isEmpty()) {
                ""
            } else {
                "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") +
                    "%"
            }
        return dao.summaries(pattern).map { rows ->
            rows.map {
                ChatSummary(
                    it.id,
                    it.title,
                    it.updatedAt,
                    it.modelKey,
                    it.lastText,
                    it.lastFromUser,
                    lastStopped = it.lastState == "stopped" || it.lastState == "cut",
                    isEmpty = it.lastState.isEmpty(),
                )
            }
        }
    }

    fun messages(chatId: Long): Flow<List<StoredMessage>> =
        dao.messages(chatId).map { rows -> rows.map { it.toStored() } }

    /** When each model (by key) last answered, for the library; re-read as replies are written. */
    fun lastUsed(): Flow<Map<String, Long>> =
        dao.lastUseByModel().map { rows -> rows.associate { it.modelKey to it.lastUsed } }

    /**
     * A new chat on [modelKey] with its [first] message, both or neither (D220), titled from it until the model titles
     * it. [useLibrary] is its "Use my library", chosen before that message.
     */
    suspend fun createChat(modelKey: String, first: NewMessage, useLibrary: Boolean = false): FirstRow {
        val now = clock()
        return dao.create(
            ChatEntity(
                // only voice mode can start with a reply, when the disk is too full for the person's recording
                title = first.title() ?: VOICE_TITLE,
                createdAt = now,
                updatedAt = now,
                modelKey = modelKey,
                useLibrary = useLibrary,
                titleOpen = true,
            ),
            first.toEntity(chatId = 0, now),
        )
    }

    /** Appends at the end; the first user message titles the chat (see [titleFrom]) while its title is open. */
    suspend fun append(chatId: Long, message: NewMessage): Long {
        val now = clock()
        return dao.append(message.toEntity(chatId, now), now, message.title())
    }

    /**
     * What the model titles the chat from: its first finished reply and the question it answers, whose words are
     * "Voice message" or "Image" when it has none. Null once the title is closed, and while no reply has finished with
     * text. Messages held together are stored before their replies, and answered in order: a reply answers the
     * question with its own place among them, not the one stored just before it.
     */
    suspend fun exchangeToTitle(chatId: Long): Exchange? {
        if (dao.chat(chatId)?.titleOpen != true) return null
        val rows = dao.messagesOf(chatId)
        val replies = rows.filter { it.kind == MessageKind.Assistant.key }
        val reply = replies.firstOrNull { it.state in FINISHED && it.text.isNotBlank() } ?: return null
        val asked = rows.filter { it.kind == MessageKind.User.key && it.position < reply.position }
        val question = asked.getOrNull(replies.indexOf(reply)) ?: asked.lastOrNull()
        val words =
            question?.run {
                text.ifBlank { titleFrom("", images.isNotEmpty(), audio != null, document?.name) }
            }
        return Exchange(words ?: VOICE_TITLE, reply.text)
    }

    /** Writes the model's [title], unless the person renamed the chat meanwhile or it is gone (D220). */
    suspend fun writeTitle(chatId: Long, title: String) {
        dao.writeTitle(chatId, title)
    }

    /** The chat keeps the title it has; the model isn't asked again. */
    suspend fun closeTitle(chatId: Long) = dao.closeTitle(chatId)

    /** Only a change of [MessageChange.state] counts as activity (streaming text does not reorder the Chat list). */
    suspend fun update(id: Long, change: MessageChange) {
        dao.modify(id, if (change.state != null) clock() else null) { it.changed(change) }
    }

    /**
     * Removes the message at [position] and everything after it, and the voice messages among them: a voice message is
     * never edited or sent again, so its recording goes with its row. In the same transaction it appends [added] (an
     * edit's message) and holds the question [askAgain] (a regenerate), so a crash never leaves one without the other.
     * The files of the removed rows go only after it, except those an [added] row still holds; what a crash
     * leaves is cleared at the next start.
     */
    suspend fun rewriteFrom(
        chatId: Long,
        position: Int,
        added: List<NewMessage> = emptyList(),
        askAgain: Long? = null,
    ) {
        val kept = added.flatMapTo(mutableSetOf()) { it.images + listOfNotNull(it.document?.file) }
        val now = clock()
        val removed =
            dao.rewriteFrom(
                chatId,
                position,
                added.map { it.toEntity(chatId, now) },
                now,
                title = added.firstNotNullOfOrNull { it.title() },
                askAgain,
                hold = { it.changed(MessageChange(state = MessageState.Held)) },
            )
        removed.delete(imageStore, audioStore, documentStore, kept)
    }

    /** The model of the chat's last turn, or null when the chat is gone. */
    suspend fun modelKey(chatId: Long): String? = dao.chat(chatId)?.modelKey

    /** Records the model of the chat's last turn (switching models). */
    suspend fun setModel(chatId: Long, modelKey: String) = dao.modifyChat(chatId) { it.copy(modelKey = modelKey) }

    /** The chat's own sampling values (D60); none for a chat not created yet or one without changes. */
    fun sampling(chatId: Long): Flow<Knobs> = dao.sampling(chatId).map { Knobs.decode(it) }

    /** Changes the chat's own sampling values in one step; [Knobs.None] gives the chat back to its model's. */
    suspend fun updateSampling(chatId: Long, change: (Knobs) -> Knobs) =
        dao.modifyChat(chatId) { it.copy(sampling = change(Knobs.decode(it.sampling)).encode().ifEmpty { null }) }

    /** Whether the chat answers from the library; off for a chat that doesn't exist. */
    fun useLibrary(chatId: Long): Flow<Boolean> = dao.useLibrary(chatId).map { it == true }

    /** Turns the chat's "Use my library" on or off. */
    suspend fun setUseLibrary(chatId: Long, on: Boolean) = dao.modifyChat(chatId) { it.copy(useLibrary = on) }

    /**
     * The person's own title, which the model never replaces, even when its words are the ones the chat had (D220).
     * Titles are never empty: a blank [title] is rejected.
     */
    suspend fun rename(chatId: Long, title: String) {
        require(title.isNotBlank()) { "a chat title cannot be blank" }
        dao.modifyChat(chatId) { it.copy(title = title.trim(), titleOpen = false) }
    }

    /** Deletes the chat, its messages (cascade) and the images, recordings and documents they hold. */
    suspend fun delete(chatId: Long) = dao.deleteWithFiles(chatId).delete(imageStore, audioStore, documentStore)

    /** After a process death: a reply that was `Streaming` becomes `Stopped` with the text it had; `Held` stays. */
    suspend fun recoverInterrupted() {
        dao.stopStreaming()
    }

    /**
     * Deletes the documents no row names ([DocumentStore.deleteUnreferenced]), and the recordings and the pictures no
     * row names and that are older than a day, which a crash or a death
     * between saving a file and writing its row leaves behind. A draft's pictures are recorded only in the chat
     * screen's saved state, which survives a process death for days and which this class cannot read: they are staged
     * in the image store's draft folder, swept only of pictures older than [DRAFT_AGE_MILLIS], which an abandoned draft
     * (the task swiped away, the process killed before the screen closed) leaves behind. That is also why a draft
     * restored after more than 14 days loses its pictures, which the bar then reports as gone. Recordings and dictation
     * clips are never held across a process.
     */
    suspend fun sweepOrphans() {
        val cutoff = clock() - ORPHAN_AGE_MILLIS
        audioStore?.deleteUnreferenced(dao.allAudio().toSet(), cutoff)
        imageStore.deleteUnreferenced(dao.allImages().flatMapTo(mutableSetOf(), ::imageNames), cutoff)
        imageStore.deleteStaleDrafts(clock() - DRAFT_AGE_MILLIS)
        documentStore?.deleteUnreferenced(dao.allDocuments().toSet())
        documentStore?.deleteStaleDrafts(clock() - DRAFT_AGE_MILLIS)
    }

    /**
     * Moves the pictures of a message about to be stored out of the draft folder and into the messages' own; returns
     * the names it moved, or null, moving none, when one of them is no longer in the draft ([ImageStore.commit]).
     */
    suspend fun commitDraftImages(names: List<String>): List<String>? = imageStore.commit(names, clock())

    /** The draft's picture [name], not sent yet. */
    fun draftImage(name: String): File = imageStore.draftFile(name)

    /** The recording [name], sent or not. */
    fun recording(name: String): File = audioStore?.file(name) ?: File(name)

    /** Puts the [names] a commit moved back in the draft folder: the message was not stored. */
    suspend fun returnDraftImages(names: List<String>) = imageStore.uncommit(names)

    private fun MessageEntity.toStored() =
        StoredMessage(
            id = id,
            chatId = chatId,
            position = position,
            kind = MessageKind.entries.first { it.key == kind },
            text = text,
            reasoning = reasoning,
            reasoningMillis = reasoningMillis,
            images = imageNames(this.images).map(imageStore::file),
            modelKey = modelKey,
            sentAt = sentAt,
            wordsPerSecond = wordsPerSecond,
            state = MessageState.entries.first { it.key == state },
            failure = failure,
            stats = stats,
            voice =
                audio?.let { name ->
                    StoredVoice(recording(name), audioMillis ?: 0, LevelText.decode(audioLevels))
                },
            sources = SourcesColumn.decode(sources),
            passages = passages,
            document = document,
        )

    private companion object {
        /** A reply that ended by itself: complete, or cut at its length limit. */
        val FINISHED = setOf(MessageState.Done.key, MessageState.Cut.key)

        const val ORPHAN_AGE_MILLIS = 24 * 60 * 60 * 1000L

        /**
         * How long a draft's pictures outlive their draft's last pick: far past any saved state a person returns to.
         */
        const val DRAFT_AGE_MILLIS = 14 * ORPHAN_AGE_MILLIS
    }
}

/** A user message's words as a title; null for any other row. */
private fun NewMessage.title(): String? =
    if (kind == MessageKind.User) titleFrom(text, images.isNotEmpty(), voice != null, document?.name) else null

private fun NewMessage.toEntity(chatId: Long, now: Long) =
    MessageEntity(
        chatId = chatId,
        position = 0,
        kind = kind.key,
        text = text,
        reasoning = reasoning,
        images = images.joinToString("\n"),
        modelKey = modelKey,
        sentAt = sentAt ?: now,
        state = state.key,
        audio = voice?.name,
        audioMillis = voice?.millis,
        audioLevels = voice?.levels?.let(LevelText::encode),
        document = document,
    )

private fun MessageEntity.changed(change: MessageChange) =
    copy(
        text = change.text ?: text,
        reasoning = change.reasoning ?: reasoning,
        reasoningMillis = change.reasoningMillis ?: reasoningMillis,
        wordsPerSecond = change.wordsPerSecond ?: wordsPerSecond,
        stats = change.stats ?: stats,
        sources = change.sources?.let(SourcesColumn::encode) ?: sources,
        passages = if (change.passages == null) passages else change.passages.ifEmpty { null },
        document = document?.let { it.copy(whole = change.documentWhole ?: it.whole) },
        state = change.state?.key ?: state,
        failure =
            change.failure ?: if (change.state != null && change.state != MessageState.Failed) null else failure,
    )

private val MessageKind.key get() = name.lowercase()
private val MessageState.key get() = name.lowercase()

/** A row's pictures, as its `images` column holds them: their names, one a line. */
private fun imageNames(joined: String): List<String> = joined.split('\n').filter { it.isNotEmpty() }

/** Deletes the files removed rows held, but those still [kept] by a row that took their place. */
private suspend fun RowFiles.delete(
    images: ImageStore,
    recordings: AudioStore?,
    documents: DocumentStore?,
    kept: Set<String> = emptySet(),
) {
    recordings?.delete(audio)
    images.delete(this.images.flatMap(::imageNames).filterNot { it in kept })
    documents?.delete(this.documents.filterNot { it in kept })
}

private const val TITLE_MAX_CHARS = 40

@Untranslated("stored as a chat's title and read by the model that titles it (D220); shown through shownTitle")
private const val VOICE_TITLE = "Voice message"

@Untranslated("stored as a chat's title and read by the model that titles it (D220); shown through shownTitle")
private const val IMAGE_TITLE = "Image"

/**
 * A chat's stored [title] as the person reads it: a placeholder that stands until the model writes one (D220), or a
 * chat from before version 9 still called [NEW_CHAT_TITLE], in the phone's language; any other title as it is. What
 * is stored, and what the model reads, stays as it is, so the database and the title prompt don't change with the
 * language.
 */
fun shownTitle(title: String): UiText =
    when (title) {
        NEW_CHAT_TITLE -> uiText(R.string.common_new_chat)
        VOICE_TITLE -> uiText(R.string.common_voice_message)
        IMAGE_TITLE -> uiText(R.string.common_image)
        else -> title.asUiText()
    }

/**
 * A chat's title until the model writes one, and for good when it can't (D220): the first line of its first message,
 * cut at [TITLE_MAX_CHARS] characters on a word boundary with an ellipsis; a message without words takes its
 * [document]'s name, a voice message is "Voice message" and a message of only images "Image".
 */
@Untranslated("the stored title's placeholders are the question's words the model titles the chat from (D220)")
internal fun titleFrom(text: String, hasImages: Boolean, isVoice: Boolean = false, document: String? = null): String {
    val line =
        text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?: document?.takeUnless { isVoice }
            ?: return when {
                isVoice -> VOICE_TITLE
                hasImages -> IMAGE_TITLE
                else -> NEW_CHAT_TITLE
            }
    if (line.length <= TITLE_MAX_CHARS) return line
    val head = line.take(TITLE_MAX_CHARS)
    val cut = if (line[TITLE_MAX_CHARS].isWhitespace()) head else head.substringBeforeLast(' ', head)
    return cut.trimEnd() + "…"
}
