package com.suhel.llamabro.demo.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The text of the documents attached to messages, and the search index of each one too long to send whole: private
 * copies, which go with their message. The file a person picked is never kept. A document is named by its text's file;
 * one picked for a message not yet sent is staged in `draft/` under [dir], as [ImageStore]'s pictures are, and sending
 * the message [commit]s it. Each long document has an index folder of its own, so deleting one needs no model: taking
 * a document out of a shared index would need the embedder in memory, and on a phone without room for it the copy
 * would outlive its message.
 */
class DocumentStore(private val dir: File) {
    private val drafts = File(dir, DRAFT_DIR)
    private val indexes = File(dir, INDEX_DIR)

    // sent in this process: one of them may not be named by its row yet, so a sweep leaves it
    private val sent = ConcurrentHashMap.newKeySet<String>()

    /** Stages [text] for a message not yet sent, and returns its name. */
    suspend fun save(text: String): String =
        withContext(Dispatchers.IO) {
            drafts.mkdirs()
            val name = UUID.randomUUID().toString() + ".txt"
            val file = File(drafts, name)
            var written = false
            try {
                file.writeText(text)
                written = true
            } finally {
                if (!written) file.delete()
            }
            name
        }

    /** A message's document. */
    fun file(name: String): File = File(dir, name)

    /** A document in a draft that is not sent yet. */
    fun draftFile(name: String): File = File(drafts, name)

    /** The folder of [name]'s search index, made by the first search. */
    fun index(name: String): File = File(indexes, name)

    /** Deletes messages' documents, each with its index. */
    suspend fun delete(names: List<String>) {
        withContext(Dispatchers.IO) {
            names.forEach { name ->
                file(name).delete()
                index(name).deleteRecursively()
            }
        }
    }

    /** Deletes a draft's document: removed from the bar, or left with a draft nobody sent. */
    suspend fun deleteDraft(name: String) {
        withContext(Dispatchers.IO) { draftFile(name).delete() }
    }

    /**
     * Moves a sent draft's document into the messages' folder; false, moving nothing, when the draft no longer has it.
     */
    suspend fun commit(name: String): Boolean =
        withContext(Dispatchers.IO) {
            sent += name
            draftFile(name).renameTo(file(name))
        }

    /** Undoes [commit] for a message that could not be stored: the draft has its document again. */
    suspend fun uncommit(name: String) {
        withContext(Dispatchers.IO) {
            drafts.mkdirs()
            file(name).renameTo(draftFile(name))
        }
    }

    /** Deletes the draft documents last written before [cutoff] (epoch millis), left by a draft nobody sent. */
    suspend fun deleteStaleDrafts(cutoff: Long) {
        withContext(Dispatchers.IO) {
            drafts.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    /**
     * Deletes the messages' documents and indexes whose document isn't in [referenced], which a crash before their
     * deletion left. They are private copies, so whatever their age; only those [sent] in this process stay.
     */
    suspend fun deleteUnreferenced(referenced: Set<String>) {
        withContext(Dispatchers.IO) {
            // listed before [sent] is read: a document is in it before it is moved here, so any listed is known
            val texts = dir.listFiles()?.filter { it.isFile }.orEmpty()
            val indexed = indexes.listFiles().orEmpty()
            val kept = referenced + sent
            texts.filter { it.name !in kept }.forEach { it.delete() }
            indexed.filter { it.name !in kept }.forEach { it.deleteRecursively() }
        }
    }

    private companion object {
        const val DRAFT_DIR = "draft"
        const val INDEX_DIR = "index"
    }
}
