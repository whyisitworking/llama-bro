package com.suhel.llamabro.demo.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One chat. [modelKey] is the model of the last turn (`HfModel.toString()`). */
@Entity(tableName = "chats", indices = [Index("updatedAt")])
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val modelKey: String,
    /** The chat's own sampling values over its model's (D60), in `Knobs.encode`'s form; null when it has none. */
    val sampling: String? = null,
    /** Added in version 8: the chat answers from the person's library ("Use my library", docs/design/rag.md). */
    @ColumnInfo(defaultValue = "0") val useLibrary: Boolean = false,
    /**
     * Added in version 9 (D220): the model may still title this chat. A rename, a written title or a title that came
     * out unusable closes it for good. Chats from before are closed: whether the person named them isn't known.
     */
    @ColumnInfo(defaultValue = "0") val titleOpen: Boolean = false,
)
