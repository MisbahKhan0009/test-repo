package app.unsaid.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface JournalDao {
    @Query(
        """SELECT id, type, title, substr(body, 1, 160) AS snippet, createdAt, updatedAt, mood, audioDurationMs, recipientLabel
           FROM entries
           WHERE (:type IS NULL OR type = :type)
             AND (:mood IS NULL OR mood = :mood)
             AND (:fromMs IS NULL OR createdAt >= :fromMs)
             AND (:toMs IS NULL OR createdAt < :toMs)
             AND (:q IS NULL OR title LIKE :q ESCAPE '\' OR body LIKE :q ESCAPE '\'
                  OR recipientLabel LIKE :q ESCAPE '\' OR mood IN (:moodMatches))
           ORDER BY updatedAt DESC, id DESC
           LIMIT :limit""",
    )
    fun observeSummaries(
        type: String?, mood: String?, fromMs: Long?, toMs: Long?, q: String?, moodMatches: List<String>, limit: Int,
    ): Flow<List<EntrySummary>>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: String): EntryEntity?

    @Query("SELECT * FROM entries WHERE id = :id")
    fun observe(id: String): Flow<EntryEntity?>

    @Query("SELECT * FROM entries ORDER BY createdAt ASC")
    suspend fun all(): List<EntryEntity>

    @Query("SELECT id FROM entries ORDER BY createdAt ASC")
    suspend fun allIds(): List<String>

    @Query("SELECT id FROM entries")
    suspend fun existingIds(): List<String>

    @Query("SELECT audioFileId FROM entries WHERE audioFileId IS NOT NULL")
    suspend fun audioFileIds(): List<String>

    @Query("SELECT COUNT(*) FROM entries")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(e: EntryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(e: EntryEntity): Long

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM entries")
    suspend fun deleteAllEntries()

    // ---- drafts ----
    @Query("SELECT * FROM drafts WHERE id = :id")
    suspend fun draft(id: String): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(d: DraftEntity)

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteDraft(id: String)

    @Query("DELETE FROM drafts")
    suspend fun deleteAllDrafts()

    @Query("SELECT COUNT(*) FROM drafts WHERE id LIKE 'new:%'")
    fun observeNewDraftCount(): Flow<Int>

    @Transaction
    suspend fun deleteEntryAndDraft(id: String) {
        delete(id); deleteDraft("edit:$id")
    }
}
