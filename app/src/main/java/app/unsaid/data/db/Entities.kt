package app.unsaid.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "entries", indices = [Index("updatedAt"), Index("createdAt"), Index("type")])
data class EntryEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String?,
    val body: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val mood: String?,
    val audioFileId: String?,
    val audioDurationMs: Long?,
    val recipientLabel: String?,
    val schemaVersion: Int,
)

/** Autosaved, encrypted-at-rest editor state. `id` is a draft key such as "new:TEXT" or "edit:<entryId>". */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String?,
    val body: String?,
    val recipientLabel: String?,
    val mood: String?,
    @ColumnInfo(name = "entryId") val entryId: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Lightweight list projection: never loads full bodies or audio. */
data class EntrySummary(
    val id: String,
    val type: String,
    val title: String?,
    val snippet: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val mood: String?,
    val audioDurationMs: Long?,
    val recipientLabel: String?,
)
