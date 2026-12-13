package app.unsaid.data

import app.unsaid.data.db.DraftEntity
import app.unsaid.data.db.EntryEntity
import app.unsaid.data.db.EntrySummary
import app.unsaid.data.db.JournalDao
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class EntryFilter(
    val query: String = "",
    val type: EntryType? = null,
    val mood: Mood? = null,
    val fromMs: Long? = null,
    val toMsExclusive: Long? = null,
) {
    val isActive get() = query.isNotBlank() || type != null || mood != null || fromMs != null || toMsExclusive != null
}

/** Builds LIKE patterns / mood matches for local search. Pure, unit-testable. */
object SearchSupport {
    fun escapeLike(s: String) = s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    fun likePattern(q: String): String? = q.trim().takeIf { it.isNotEmpty() }?.let { "%${escapeLike(it)}%" }
    fun moodMatches(q: String): List<String> {
        val t = q.trim()
        if (t.isEmpty()) return emptyList()
        return Mood.values().filter { it.label.contains(t, ignoreCase = true) }.map { it.name }
    }
}

class JournalRepository(
    private val dao: JournalDao,
    private val audio: AudioStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun observe(filter: EntryFilter, limit: Int = 10_000): Flow<List<EntrySummary>> = dao.observeSummaries(
        type = filter.type?.name, mood = filter.mood?.name, fromMs = filter.fromMs, toMs = filter.toMsExclusive,
        q = SearchSupport.likePattern(filter.query), moodMatches = SearchSupport.moodMatches(filter.query), limit = limit,
    )

    fun observeEntry(id: String) = dao.observe(id)
    fun observeCount() = dao.observeCount()
    fun observeHasNewDraft() = dao.observeNewDraftCount()
    suspend fun get(id: String) = dao.get(id)

    suspend fun saveText(
        draftKey: String, type: EntryType, title: String?, body: String, mood: Mood?, recipient: String?,
    ): EntryEntity {
        require(type != EntryType.AUDIO && body.isNotBlank())
        val t = now()
        val e = EntryEntity(
            id = UUID.randomUUID().toString(), type = type.name, title = title?.trim()?.ifEmpty { null }, body = body,
            createdAt = t, updatedAt = t, mood = mood?.name, audioFileId = null, audioDurationMs = null,
            recipientLabel = if (type == EntryType.UNSENT_LETTER) recipient?.trim()?.ifEmpty { null } else null,
            schemaVersion = SCHEMA_VERSION,
        )
        dao.upsert(e); dao.deleteDraft(draftKey)
        return e
    }

    suspend fun updateText(id: String, title: String?, body: String, mood: Mood?, recipient: String?): EntryEntity? {
        val old = dao.get(id) ?: return null
        val u = old.copy(
            title = title?.trim()?.ifEmpty { null }, body = body, mood = mood?.name, updatedAt = now(),
            recipientLabel = if (old.type == EntryType.UNSENT_LETTER.name) recipient?.trim()?.ifEmpty { null } else null,
        )
        dao.upsert(u); dao.deleteDraft("edit:$id")
        return u
    }

    suspend fun saveAudio(audioFileId: String, durationMs: Long, title: String?, mood: Mood?): EntryEntity {
        require(audio.exists(audioFileId))
        val t = now()
        val e = EntryEntity(
            id = UUID.randomUUID().toString(), type = EntryType.AUDIO.name, title = title?.trim()?.ifEmpty { null }, body = null,
            createdAt = t, updatedAt = t, mood = mood?.name, audioFileId = audioFileId, audioDurationMs = durationMs,
            recipientLabel = null, schemaVersion = SCHEMA_VERSION,
        )
        dao.upsert(e)
        return e
    }

    /** Updates title/mood of an audio entry (audio itself is immutable). */
    suspend fun updateAudioMeta(id: String, title: String?, mood: Mood?) {
        val old = dao.get(id) ?: return
        dao.upsert(old.copy(title = title?.trim()?.ifEmpty { null }, mood = mood?.name, updatedAt = now()))
    }

    /** FR-026: record, encrypted audio file, and any draft/cached content. */
    suspend fun delete(id: String) {
        val e = dao.get(id) ?: return
        dao.deleteEntryAndDraft(id)
        e.audioFileId?.let { audio.delete(it) }
    }

    suspend fun deleteAll() {
        dao.deleteAllEntries(); dao.deleteAllDrafts(); audio.deleteAll()
    }

    // ---- drafts ----
    suspend fun draft(key: String) = dao.draft(key)

    suspend fun saveDraft(
        key: String, type: EntryType, title: String, body: String, mood: Mood?, recipient: String, entryId: String?,
    ) {
        if (title.isBlank() && body.isBlank() && recipient.isBlank() && mood == null) { dao.deleteDraft(key); return }
        val t = now()
        val created = dao.draft(key)?.createdAt ?: t
        dao.upsertDraft(DraftEntity(key, type.name, title, body, recipient, mood?.name, entryId, created, t))
    }

    suspend fun deleteDraft(key: String) = dao.deleteDraft(key)

    /** Removes audio files that no entry references (interrupted recordings, failed imports). */
    suspend fun sweepOrphanAudio(keep: Set<String> = emptySet()): Int {
        val referenced = dao.audioFileIds().toSet() + keep
        val orphans = audio.allIds().filter { it !in referenced }
        orphans.forEach { audio.delete(it) }
        return orphans.size
    }

    // ---- import/export support ----
    suspend fun allIds() = dao.allIds()
    suspend fun existingIds() = dao.existingIds().toSet()
    suspend fun upsertImported(e: EntryEntity) = dao.upsert(e)
    suspend fun insertImportedIfAbsent(e: EntryEntity) = dao.insertIgnore(e) != -1L
}
