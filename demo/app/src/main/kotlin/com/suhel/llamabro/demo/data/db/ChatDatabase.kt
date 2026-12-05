package com.suhel.llamabro.demo.data.db

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteTable
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import com.suhel.llamabro.demo.text.Untranslated

/**
 * `chats.db`; each version's schema is exported to `demo/app/schemas/`. Version 2 adds a reply's measurements
 * ([ReplyStats]), version 3 a chat's own sampling values (D60), version 4 voice messages (D76): nullable columns, so
 * Room migrates on its own. Version 5 adds the Hub cache and the download records, new tables only;
 * version 6 a record's model-file bytes (a column with a default), so a download's fit takes its speed from the model
 * file alone; version 7 Hugging Face search's pages with their cursors in place of the one-page answer per query
 * (models-search design, D127); version 8 a chat's "Use my library" and a reply's sources (docs/design/rag.md): a
 * column with a default and a nullable one; version 9 whether the model may still title a chat and the
 * document a message holds (nullable columns), and clears out the chats nobody wrote in ([EmptyChats], D220).
 */
@Database(
    entities = [
        ChatEntity::class,
        MessageEntity::class,
        HubResultEntity::class,
        HubSearchPageEntity::class,
        HubRepoEntity::class,
        HubFilesEntity::class,
        HubPageEntity::class,
        RecentSearchEntity::class,
        DownloadRecordEntity::class,
    ],
    version = 9,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(
            from = 1,
            to = 2,
        ), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7, spec = ChatDatabase.SearchPages::class),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9, spec = ChatDatabase.EmptyChats::class),
    ],
)
abstract class ChatDatabase : RoomDatabase() {
    /** The one-page answers are dropped: a search is paged now, and its first refresh fetches it again. */
    @DeleteTable(tableName = "hub_search")
    class SearchPages : AutoMigrationSpec

    /**
     * Chats were made before their first message until version 9. One nobody wrote in (no row but "Switched to"
     * dividers) goes only when nothing in it is the person's own: still called [NEW_CHAT_TITLE], with no sampling of
     * its own. One kept under that name takes its first message's words, as it would have.
     */
    @Untranslated("database SQL")
    class EmptyChats : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            val untitledAndEmpty =
                "title = '$NEW_CHAT_TITLE' AND NOT EXISTS " +
                    "(SELECT 1 FROM messages WHERE messages.chatId = chats.id AND messages.kind != 'switch')"
            // Room turns foreign keys on when it opens the database, after the migrations: no cascade here yet
            val doomed = "SELECT id FROM chats WHERE sampling IS NULL AND $untitledAndEmpty"
            db.execSQL("DELETE FROM messages WHERE chatId IN ($doomed)")
            db.execSQL("DELETE FROM chats WHERE sampling IS NULL AND $untitledAndEmpty")
            db.execSQL("UPDATE chats SET titleOpen = 1 WHERE $untitledAndEmpty")
        }
    }

    abstract fun chatDao(): ChatDao

    abstract fun hubCacheDao(): HubCacheDao
}
