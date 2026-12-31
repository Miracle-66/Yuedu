package yuedu

import com.google.gson.Gson
import yuedu.db.LibraryDatabase

data class BookMeta(
    val lastReadMs: Long? = null,
    val pos: Int = 0,
    val size: Int = 0,
    val rev: Int = 0,
    val dirty: Boolean = false,
    val pending: Boolean = false,
    val conflict: Boolean = false
)

// Read-only projection for the bookshelf: last read from reading_session, position and queue
// marks from the checkpoint the active profile already owns. Never writes, never calls Sync.
fun readBookMeta(db: LibraryDatabase, profile: String): Map<String, BookMeta> {
    val out = HashMap<String, BookMeta>()
    db.libraryQueries.lastReadByBook().executeAsList().forEach { row ->
        val book = row.book ?: return@forEach
        out[book] = BookMeta(lastReadMs = row.lastMs)
    }
    val gson = Gson()
    val books=db.libraryQueries.shelf().executeAsList().associate { it.editionId to it.bookId }
    db.libraryQueries.checkpointsOfProfile(profile).executeAsList().forEach { row ->
        val edition = row.edition ?: return@forEach
        val book = books[edition] ?: return@forEach
        val base = out[book] ?: BookMeta()
        val st = runCatching { gson.fromJson(row.state_json, State::class.java) }.getOrNull()
        out[book] =
            if (st == null || st.profile != profile || st.edition != edition || st.size <= 0) base
            else base.copy(
                pos = st.pos,
                size = st.size,
                rev = st.rev,
                dirty = st.dirty,
                pending = st.pending != null,
                conflict = st.conflict != null
            )
    }
    return out
}
