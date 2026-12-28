package yuedu

import com.google.gson.Gson
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShelfViewTest {
    private val gson = Gson()

    private fun fresh(): Pair<LibraryRepository, File> {
        val dir = Files.createTempDirectory("yuedu-shelf").toFile()
        return LibraryRepository(libraryDriver(File(dir, "library.db")), dir) to dir
    }

    private fun importOne(repo: LibraryRepository, name: String, text: String): ImportResult {
        val f = File(repo.root, name).apply { writeText(text, Charsets.UTF_8) }
        return repo.importTxt(f)
    }

    private fun putState(repo: LibraryRepository, profile: String, edition: String, state: State) =
        repo.db.libraryQueries.putCheckpoint(profile, edition, gson.toJson(state))

    @Test
    fun readsLastReadAndPosition() {
        val (repo, _) = fresh()
        val r = importOne(repo, "one.txt", "第一章 起\n春天来了\n夏天走了\n")
        val profile = "offline"
        putState(repo, profile, r.edition, State(profile, r.edition, r.units, r.units / 2, rev = 3, dirty = true))
        repo.db.libraryQueries.upsertSession("s1", r.bookId, "dev", 1_000L, 500L)
        repo.db.libraryQueries.upsertSession("s2", r.bookId, "dev", 9_000L, 600L)

        val m = readBookMeta(repo.db, profile)[r.bookId]!!
        assertEquals(r.units / 2, m.pos)
        assertEquals(r.units, m.size)
        assertEquals(9_000L, m.lastReadMs)
        assertTrue(m.dirty)
        assertEquals(false, m.pending)
        assertEquals(false, m.conflict)
    }

    @Test
    fun marksPendingQueueAndConflict() {
        val (repo, _) = fresh()
        val a = importOne(repo, "a.txt", "第一章 甲\n内容甲\n")
        val b = importOne(repo, "b.txt", "第一章 乙\n内容乙\n")
        val profile = "https://cftest|personal"
        putState(
            repo, profile, a.edition,
            State(profile, a.edition, a.units, 5, rev = 1, dirty = true, pending = Write(1, 5, a.units, "desk", "op-1"))
        )
        putState(
            repo, profile, b.edition,
            State(profile, b.edition, b.units, 7, rev = 2, dirty = true, conflict = Head(b.edition, 3, 9, b.units, "phone", null))
        )

        val all = readBookMeta(repo.db, profile)
        assertTrue(all[a.bookId]!!.pending)
        assertEquals(false, all[a.bookId]!!.conflict)
        assertTrue(all[b.bookId]!!.conflict)
        assertEquals(7, all[b.bookId]!!.pos)
    }

    @Test
    fun isolatesOtherProfileAndSurvivesBrokenJson() {
        val (repo, _) = fresh()
        val r = importOne(repo, "one.txt", "第一章 起\n春天来了\n")
        putState(repo, "other|personal", r.edition, State("other|personal", r.edition, r.units, r.units, rev = 9))
        repo.db.libraryQueries.putCheckpoint("offline", r.edition, "{not-json")

        val m = readBookMeta(repo.db, "offline")[r.bookId]!!
        assertEquals(0, m.pos)
        assertEquals(0, m.size)
        assertEquals(false, m.dirty)
        assertNull(m.lastReadMs)
        assertEquals(r.units, readBookMeta(repo.db, "other|personal")[r.bookId]!!.pos)
    }

    @Test
    fun projectionDoesNotWriteAnyRow() {
        val (repo, _) = fresh()
        val r = importOne(repo, "one.txt", "第一章 起\n春天来了\n")
        val profile = "offline"
        val state = State(profile, r.edition, r.units, 4, rev = 2, dirty = true)
        putState(repo, profile, r.edition, state)
        repo.db.libraryQueries.upsertSession("s1", r.bookId, "dev", 7_000L, 900L)
        val before = repo.db.libraryQueries.checkpoint(profile, r.edition).executeAsOneOrNull()

        repeat(3) { readBookMeta(repo.db, profile) }

        assertEquals(before, repo.db.libraryQueries.checkpoint(profile, r.edition).executeAsOneOrNull())
        assertEquals(1, repo.db.libraryQueries.sessions().executeAsList().size)
        assertEquals(4, readBookMeta(repo.db, profile)[r.bookId]!!.pos)
    }
}
