package com.suhel.llamabro.demo.chat

import com.suhel.llamabro.demo.data.db.ChatDao
import com.suhel.llamabro.demo.data.db.ChatEntity
import com.suhel.llamabro.demo.data.db.ChatSummaryRow
import com.suhel.llamabro.demo.data.db.FirstRow
import com.suhel.llamabro.demo.data.db.MessageEntity
import com.suhel.llamabro.demo.data.db.ModelUseRow
import com.suhel.llamabro.demo.data.db.RowFiles
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/** Room's DAO in memory, for the engine's JVM tests. Counts message updates so tests can bound database writes. */
class FakeChatDao : ChatDao() {
    /** Both tables in one value, as a transaction's readers see them: never one without the other's change. */
    private data class Tables(
        val chats: List<ChatEntity> = emptyList(),
        val messages: List<MessageEntity> = emptyList(),
    )

    private val tables = MutableStateFlow(Tables())
    private val chats = tables.map { it.chats }
    private val messages = tables.map { it.messages }

    private fun updateChats(change: (List<ChatEntity>) -> List<ChatEntity>) =
        tables.update { it.copy(chats = change(it.chats)) }

    private fun updateMessages(change: (List<MessageEntity>) -> List<MessageEntity>) =
        tables.update { it.copy(messages = change(it.messages)) }

    private val chatIds =
        java.util.concurrent.atomic
            .AtomicLong()
    private val messageIds =
        java.util.concurrent.atomic
            .AtomicLong()
    val messageUpdates = AtomicInteger()

    /** Awaited before each chat is inserted: a test holds a creation open to race another against it. */
    var beforeInsertChat: suspend () -> Unit = {}

    override suspend fun insertChat(chat: ChatEntity): Long {
        beforeInsertChat()
        val id = chatIds.incrementAndGet()
        updateChats { it + chat.copy(id = id) }
        return id
    }

    /**
     * As Room's transaction: nothing of it is seen until both rows are stored, a failure before then stores neither,
     * and [afterInsertMessage] comes once they are. The bookkeeping is `append`'s for a chat's first row.
     */
    override suspend fun create(chat: ChatEntity, first: MessageEntity): FirstRow {
        beforeInsertChat()
        beforeInsertMessage()
        val made = FirstRow(chatIds.incrementAndGet(), messageIds.incrementAndGet())
        tables.update {
            Tables(
                it.chats + chat.copy(id = made.chatId, modelKey = first.modelKey ?: chat.modelKey),
                it.messages + first.copy(id = made.messageId, chatId = made.chatId, position = 0),
            )
        }
        afterInsertMessage()
        return made
    }

    /** Awaited before a chat is read: a test holds the lookup of a chat's model. */
    var beforeChat: suspend () -> Unit = {}

    override suspend fun chat(id: Long): ChatEntity? {
        beforeChat()
        return tables.value.chats.firstOrNull { it.id == id }
    }

    /** Awaited before a written title is stored: a test renames or deletes the chat first. */
    var beforeWriteTitle: suspend () -> Unit = {}

    override suspend fun writeTitle(id: Long, title: String): Int {
        beforeWriteTitle()
        val open = tables.value.chats.count { it.id == id && it.titleOpen }
        updateChats { list ->
            list.map { if (it.id == id && it.titleOpen) it.copy(title = title, titleOpen = false) else it }
        }
        return open
    }

    override suspend fun closeTitle(id: Long) {
        updateChats { list -> list.map { if (it.id == id) it.copy(titleOpen = false) else it } }
    }

    override suspend fun updateChat(chat: ChatEntity) {
        updateChats { list -> list.map { if (it.id == chat.id) chat else it } }
    }

    override fun sampling(id: Long): Flow<String?> = chats.map { list -> list.firstOrNull { it.id == id }?.sampling }

    override fun useLibrary(id: Long): Flow<Boolean?> =
        chats.map { list -> list.firstOrNull { it.id == id }?.useLibrary }

    override fun lastUseByModel(): Flow<List<ModelUseRow>> =
        messages.map { all ->
            all
                .filter { it.kind == "assistant" && it.modelKey != null }
                .groupBy { it.modelKey!! }
                .map { (key, rows) -> ModelUseRow(key, rows.maxOf { it.sentAt }) }
        }

    override fun summaries(pattern: String): Flow<List<ChatSummaryRow>> =
        tables.map { (list, all) ->
            val needle =
                pattern
                    .replace(
                        "\\%",
                        "\u0000",
                    ).trim('%')
                    .replace("\u0000", "%")
                    .replace("\\_", "_")
                    .replace("\\\\", "\\")
            list
                .filter { c ->
                    needle.isEmpty() || c.title.contains(needle, ignoreCase = true) ||
                        all.any { it.chatId == c.id && it.text.contains(needle, ignoreCase = true) }
                }.sortedWith(compareByDescending<ChatEntity> { it.updatedAt }.thenByDescending { it.id })
                .map { c ->
                    val last = all.filter { it.chatId == c.id && it.kind != "switch" }.maxByOrNull { it.position }
                    ChatSummaryRow(
                        c.id,
                        c.title,
                        c.updatedAt,
                        c.modelKey,
                        last?.text ?: "",
                        last?.kind == "user",
                        last?.state ?: "",
                    )
                }
        }

    override fun messages(chatId: Long): Flow<List<MessageEntity>> =
        messages.map { all -> all.filter { it.chatId == chatId }.sortedBy { it.position } }

    override suspend fun messagesOf(chatId: Long): List<MessageEntity> =
        tables.value.messages
            .filter { it.chatId == chatId }
            .sortedBy { it.position }

    override suspend fun message(id: Long): MessageEntity? = tables.value.messages.firstOrNull { it.id == id }

    /** Awaited before and after each message is inserted: a test fails an insert, or holds one that is stored. */
    var beforeInsertMessage: suspend () -> Unit = {}
    var afterInsertMessage: suspend () -> Unit = {}

    override suspend fun insertMessage(message: MessageEntity): Long {
        beforeInsertMessage()
        // Room's foreign key: a message for a chat that is gone (deleted meanwhile) is refused, as SQLite refuses it
        check(
            tables.value.chats.any { it.id == message.chatId },
        ) { "FOREIGN KEY constraint failed: chat ${message.chatId}" }
        val id = messageIds.incrementAndGet()
        updateMessages { it + message.copy(id = id) }
        afterInsertMessage()
        return id
    }

    /** Awaited before a message is updated: a test holds the save of how a reply ended. */
    var beforeUpdateMessage: suspend (MessageEntity) -> Unit = {}

    override suspend fun updateMessage(message: MessageEntity) {
        beforeUpdateMessage(message)
        messageUpdates.incrementAndGet()
        updateMessages { list -> list.map { if (it.id == message.id) message else it } }
    }

    override suspend fun nextPosition(chatId: Long): Int =
        (
            tables.value.messages
                .filter { it.chatId == chatId }
                .maxOfOrNull { it.position } ?: -1
        ) + 1

    override suspend fun userMessageCount(chatId: Long): Int =
        tables.value.messages.count { it.chatId == chatId && it.kind == "user" }

    override suspend fun audioFrom(chatId: Long, position: Int): List<String> =
        tables.value.messages
            .filter { it.chatId == chatId && it.position >= position }
            .mapNotNull { it.audio }

    override suspend fun imagesFrom(chatId: Long, position: Int): List<String> =
        tables.value.messages
            .filter {
                it.chatId == chatId && it.position >= position && it.images.isNotEmpty()
            }.map { it.images }

    override suspend fun documentsFrom(chatId: Long, position: Int): List<String> =
        tables.value.messages
            .filter { it.chatId == chatId && it.position >= position }
            .mapNotNull { it.document?.file }

    override suspend fun allDocuments(): List<String> = tables.value.messages.mapNotNull { it.document?.file }

    override suspend fun allAudio(): List<String> = tables.value.messages.mapNotNull { it.audio }

    override suspend fun allImages(): List<String> =
        tables.value.messages
            .map { it.images }
            .filter { it.isNotEmpty() }

    /** Awaited before a chat is cut from a position: a test holds an edit's or a regenerate's cut open. */
    var beforeDeleteFrom: suspend () -> Unit = {}

    /** Awaited as a transaction that removes rows begins (an edit's, a regenerate's or a deletion's). */
    var beforeTransaction: suspend () -> Unit = {}

    /** As Room's transaction: a failure or a cancellation puts back what was there. */
    override suspend fun rewriteFrom(
        chatId: Long,
        position: Int,
        added: List<MessageEntity>,
        now: Long,
        title: String?,
        askAgain: Long?,
        hold: (MessageEntity) -> MessageEntity,
    ): RowFiles {
        beforeTransaction()
        val before = tables.value
        var done = false
        try {
            return super.rewriteFrom(chatId, position, added, now, title, askAgain, hold).also { done = true }
        } finally {
            if (!done) tables.value = before
        }
    }

    override suspend fun deleteWithFiles(chatId: Long): RowFiles {
        beforeTransaction()
        return super.deleteWithFiles(chatId)
    }

    override suspend fun deleteFrom(chatId: Long, position: Int) {
        beforeDeleteFrom()
        updateMessages { list -> list.filterNot { it.chatId == chatId && it.position >= position } }
    }

    override suspend fun deleteChat(chatId: Long) {
        tables.update { t ->
            Tables(t.chats.filterNot { it.id == chatId }, t.messages.filterNot { it.chatId == chatId })
        }
    }

    override suspend fun stopStreaming(): Int {
        val n = tables.value.messages.count { it.state == "streaming" }
        updateMessages { list -> list.map { if (it.state == "streaming") it.copy(state = "stopped") else it } }
        return n
    }
}
