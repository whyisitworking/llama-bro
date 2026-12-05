package com.suhel.llamabro.demo.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.suhel.llamabro.demo.text.Untranslated
import kotlinx.coroutines.flow.Flow

/** One row of the Chat list: the chat plus its last spoken line. */
data class ChatSummaryRow(
    val id: Long,
    val title: String,
    val updatedAt: Long,
    val modelKey: String,
    val lastText: String,
    val lastFromUser: Boolean,
    /** The last line's state (`done`, `stopped`, …), empty for a chat with no message. */
    val lastState: String,
)

/** A new chat's id and its first message's. */
data class FirstRow(val chatId: Long, val messageId: Long)

/**
 * The files removed rows held, read in the transaction that removes them: [images] as each row stores them (joined),
 * the [audio] recordings and the [documents].
 */
data class RowFiles(val images: List<String>, val audio: List<String>, val documents: List<String>)

/** When a model last answered in any chat. */
data class ModelUseRow(val modelKey: String, val lastUsed: Long)

// the chats' and messages' one API surface: a query each, not a grab-bag
@Suppress("TooManyFunctions")
@Dao
abstract class ChatDao {
    @Insert abstract suspend fun insertChat(chat: ChatEntity): Long

    @Update abstract suspend fun updateChat(chat: ChatEntity)

    @Query("SELECT * FROM chats WHERE id = :id")
    abstract suspend fun chat(id: Long): ChatEntity?

    @Query("SELECT sampling FROM chats WHERE id = :id")
    abstract fun sampling(id: Long): Flow<String?>

    /** Whether the chat answers from the library; null while the chat doesn't exist. */
    @Query("SELECT useLibrary FROM chats WHERE id = :id")
    abstract fun useLibrary(id: Long): Flow<Boolean?>

    /**
     * Newest first. [pattern] is a LIKE pattern (escaped with `\`) or empty for every chat; it matches titles and
     * message text.
     */
    @Query(
        """
        SELECT c.id AS id, c.title AS title, c.updatedAt AS updatedAt, c.modelKey AS modelKey,
          COALESCE((SELECT CASE WHEN m.text = '' AND m.audio IS NOT NULL THEN 'Voice message'
                                WHEN m.text = '' AND m.images != '' THEN 'Image' ELSE m.text END
                    FROM messages m WHERE m.chatId = c.id AND m.kind != 'switch'
                    ORDER BY m.position DESC LIMIT 1), '') AS lastText,
          COALESCE((SELECT m.kind = 'user' FROM messages m WHERE m.chatId = c.id AND m.kind != 'switch'
                    ORDER BY m.position DESC LIMIT 1), 0) AS lastFromUser,
          COALESCE((SELECT m.state FROM messages m WHERE m.chatId = c.id AND m.kind != 'switch'
                    ORDER BY m.position DESC LIMIT 1), '') AS lastState
        FROM chats c
        WHERE :pattern = '' OR c.title LIKE :pattern ESCAPE '\' OR EXISTS (
            SELECT 1 FROM messages m WHERE m.chatId = c.id AND m.text LIKE :pattern ESCAPE '\')
        ORDER BY c.updatedAt DESC, c.id DESC
        """,
    )
    abstract fun summaries(pattern: String): Flow<List<ChatSummaryRow>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY position")
    abstract fun messages(chatId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY position")
    abstract suspend fun messagesOf(chatId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE id = :id")
    abstract suspend fun message(id: Long): MessageEntity?

    @Insert abstract suspend fun insertMessage(message: MessageEntity): Long

    @Update abstract suspend fun updateMessage(message: MessageEntity)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM messages WHERE chatId = :chatId")
    abstract suspend fun nextPosition(chatId: Long): Int

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND kind = 'user'")
    abstract suspend fun userMessageCount(chatId: Long): Int

    @Query("SELECT audio FROM messages WHERE chatId = :chatId AND position >= :position AND audio IS NOT NULL")
    abstract suspend fun audioFrom(chatId: Long, position: Int): List<String>

    @Query("SELECT images FROM messages WHERE chatId = :chatId AND position >= :position AND images != ''")
    abstract suspend fun imagesFrom(chatId: Long, position: Int): List<String>

    @Query(
        "SELECT document_file FROM messages " +
            "WHERE chatId = :chatId AND position >= :position AND document_file IS NOT NULL",
    )
    abstract suspend fun documentsFrom(chatId: Long, position: Int): List<String>

    @Query("SELECT document_file FROM messages WHERE document_file IS NOT NULL")
    abstract suspend fun allDocuments(): List<String>

    @Query("SELECT audio FROM messages WHERE audio IS NOT NULL")
    abstract suspend fun allAudio(): List<String>

    @Query("SELECT images FROM messages WHERE images != ''")
    abstract suspend fun allImages(): List<String>

    @Query("DELETE FROM messages WHERE chatId = :chatId AND position >= :position")
    abstract suspend fun deleteFrom(chatId: Long, position: Int)

    @Query("DELETE FROM chats WHERE id = :chatId")
    abstract suspend fun deleteChat(chatId: Long)

    /** Each model's latest reply, for the library's "last used" and its sort by recent use. */
    @Query(
        "SELECT modelKey, MAX(sentAt) AS lastUsed FROM messages " +
            "WHERE kind = 'assistant' AND modelKey IS NOT NULL GROUP BY modelKey",
    )
    abstract fun lastUseByModel(): Flow<List<ModelUseRow>>

    @Query("UPDATE messages SET state = 'stopped' WHERE state = 'streaming'")
    abstract suspend fun stopStreaming(): Int

    /**
     * Appends [message] at the next position and returns its id, in one transaction with the chat's bookkeeping:
     * `updatedAt` moves to [now]; a model-carrying row sets the chat's `modelKey`; the first user message names the
     * chat with [title] while its title is open, also when an edit replaces that message.
     */
    @Transaction
    open suspend fun append(message: MessageEntity, now: Long, title: String?): Long {
        val first = message.kind == "user" && userMessageCount(message.chatId) == 0
        val id = insertMessage(message.copy(position = nextPosition(message.chatId)))
        val chat = chat(message.chatId) ?: return id
        updateChat(
            chat.copy(
                updatedAt = now,
                title = title?.takeIf { first && chat.titleOpen } ?: chat.title,
                modelKey = message.modelKey ?: chat.modelKey,
            ),
        )
        return id
    }

    /** Inserts [chat] with its [first] message, both or neither: a chat never exists without one (D220). */
    @Transaction
    open suspend fun create(chat: ChatEntity, first: MessageEntity): FirstRow {
        val chatId = insertChat(chat)
        return FirstRow(chatId, append(first.copy(chatId = chatId), chat.updatedAt, title = null))
    }

    /**
     * Rewrites chat [chatId] from [position], all of it or nothing: removes its rows from there on, appends [added] in
     * their place as [append] does ([title] is the new user message's), and changes row [askAgain] with [hold].
     * Apart, a crash or a cancellation between the steps would lose the message. Returns the files the removed rows
     * held.
     */
    @Transaction
    open suspend fun rewriteFrom(
        chatId: Long,
        position: Int,
        added: List<MessageEntity>,
        now: Long,
        title: String?,
        askAgain: Long?,
        hold: (MessageEntity) -> MessageEntity,
    ): RowFiles {
        val removed = filesFrom(chatId, position)
        deleteFrom(chatId, position)
        added.forEach { append(it, now, title) }
        if (askAgain != null) modify(askAgain, now, hold)
        return removed
    }

    /** Deletes chat [chatId] with its rows, and returns the files they held, read in the same transaction. */
    @Transaction
    open suspend fun deleteWithFiles(chatId: Long): RowFiles {
        val removed = filesFrom(chatId, 0)
        deleteChat(chatId)
        return removed
    }

    private suspend fun filesFrom(chatId: Long, position: Int) =
        RowFiles(imagesFrom(chatId, position), audioFrom(chatId, position), documentsFrom(chatId, position))

    /**
     * Writes the model's [title] and closes it, unless it was closed meanwhile (a rename) or the chat is gone, in one
     * statement. `updatedAt` stays, so the chat doesn't move in the list.
     */
    @Query("UPDATE chats SET title = :title, titleOpen = 0 WHERE id = :id AND titleOpen = 1")
    abstract suspend fun writeTitle(id: Long, title: String): Int

    /** The chat keeps the title it has: the model isn't asked for one again. */
    @Query("UPDATE chats SET titleOpen = 0 WHERE id = :id")
    abstract suspend fun closeTitle(id: Long)

    /**
     * Reads chat [id], applies [change] and writes it back in one transaction, so two changes to one chat at once
     * (a rename while its sampling changes) both land.
     */
    @Transaction
    open suspend fun modifyChat(id: Long, change: (ChatEntity) -> ChatEntity) {
        val old = chat(id) ?: return
        updateChat(change(old))
    }

    /**
     * Reads row [id], applies [change] and writes it back in one transaction; [touchAt] also moves the chat's
     * `updatedAt`.
     */
    @Transaction
    open suspend fun modify(id: Long, touchAt: Long?, change: (MessageEntity) -> MessageEntity) {
        val old = message(id) ?: return
        updateMessage(change(old))
        if (touchAt != null) chat(old.chatId)?.let { updateChat(it.copy(updatedAt = touchAt)) }
    }
}

/**
 * What a chat with no message was called before version 9; no chat is made without one since (D220). A marker the
 * database's cleanup looks for, so it stays as stored; it is shown through `shownTitle`.
 */
@Untranslated("a stored marker the database's cleanup matches; shown in the phone's language through shownTitle")
const val NEW_CHAT_TITLE = "New chat"
