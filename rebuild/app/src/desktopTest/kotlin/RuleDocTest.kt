package yuedu.app

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import yuedu.RuleStore

class RuleDocTest {
    private fun store(): RuleStore = RuleStore(Files.createTempDirectory("yuedu-rules").toFile())

    private fun chapterIds(json: String): List<String> {
        val arr = RuleDoc.parse(json)!!
        return (0 until arr.size()).filter { RuleDoc.isChapter(arr[it]) }
            .map { arr[it].asJsonObject.get("id").asString }
    }

    @Test
    fun defaultDocHasChapterAndDisplayRules() {
        val arr = RuleDoc.parse(RuleStore.DEFAULT)!!
        assertEquals(listOf("cn", "en"), chapterIds(RuleStore.DEFAULT))
        val display = (0 until arr.size()).filter { !RuleDoc.isChapter(arr[it]) }
            .map { arr[it].asJsonObject.get("id").asString }
        assertEquals(listOf("heading-space", "example-ad", "private-fix"), display)
    }

    @Test
    fun addChapterRuleValidatesAndAppends() {
        val s = store()
        val draft = RuleDraft("chapter-1", "chapter", "^第[0-9]+话.*$", "", false)
        val json = RuleDoc.upsert(RuleStore.DEFAULT, -1, draft)!!
        val rules = s.parse(json)
        assertEquals(listOf("cn", "en", "chapter-1"), chapterIds(json))
        val arr = RuleDoc.parse(json)!!
        val last = arr[arr.size() - 1].asJsonObject
        assertEquals("chapter", last.get("kind").asString)
        assertTrue(last.get("enabled").asBoolean)
        assertEquals(arr.size() * 10, last.get("order").asInt)
        assertEquals("chapter-1", rules.chapterOf("第7话 新的开始", ""))
    }

    @Test
    fun invalidEditsAreRejectedBeforeWrite() {
        val s = store()
        assertFailsWith<IllegalArgumentException> {
            s.parse(RuleDoc.upsert(RuleStore.DEFAULT, -1, RuleDraft("cn", "chapter", "^x$", "", false))!!)
        }
        assertFailsWith<Exception> {
            s.parse(RuleDoc.upsert(RuleStore.DEFAULT, -1, RuleDraft("bad", "chapter", "(", "", false))!!)
        }
        assertFailsWith<IllegalArgumentException> {
            s.parse(RuleDoc.upsert(RuleStore.DEFAULT, -1, RuleDraft("p", "chapter", "", "", false))!!)
        }
        assertFailsWith<IllegalArgumentException> {
            s.parse(RuleDoc.upsert(RuleStore.DEFAULT, -1, RuleDraft(" ", "chapter", "^a$", "", false))!!)
        }
        assertNull(RuleDoc.upsert("{broken", -1, RuleDraft("x", "chapter", "^a$", "", false)))
    }

    @Test
    fun editKeepsBookScopeAndEnabledState() {
        val s = store()
        val base = RuleDoc.parse(RuleStore.DEFAULT)!!
        val private = (0 until base.size()).first { base[it].asJsonObject.get("id").asString == "private-fix" }
        val json = RuleDoc.upsert(RuleStore.DEFAULT, private, RuleDraft("private-fix", "body", "错別字改", "", true))!!
        s.parse(json)
        val arr = RuleDoc.parse(json)!!
        val el = arr[private].asJsonObject
        assertEquals("错別字改", el.get("pattern").asString)
        assertEquals("demo", el.get("book").asString)
        assertTrue(el.get("literal").asBoolean)
        assertTrue(el.get("enabled").asBoolean)

        val ad = (0 until base.size()).first { base[it].asJsonObject.get("id").asString == "example-ad" }
        val json2 = RuleDoc.upsert(RuleStore.DEFAULT, ad, RuleDraft("example-ad", "body", "【新广告】", "", true))!!
        s.parse(json2)
        assertEquals(false, RuleDoc.parse(json2)!![ad].asJsonObject.get("enabled").asBoolean)
    }

    @Test
    fun moveSwapsWithinSameGroupOnly() {
        val s = store()
        val moved = RuleDoc.move(RuleStore.DEFAULT, 0, 1, true)!!
        s.parse(moved)
        assertEquals(listOf("en", "cn"), chapterIds(moved))
        val arr = RuleDoc.parse(moved)!!
        val display = (0 until arr.size()).filter { !RuleDoc.isChapter(arr[it]) }
            .map { arr[it].asJsonObject.get("id").asString }
        assertEquals(listOf("heading-space", "example-ad", "private-fix"), display)
        assertNull(RuleDoc.move(RuleStore.DEFAULT, 0, -1, true))

        val moved2 = RuleDoc.move(RuleStore.DEFAULT, 3, -1, false)!!
        val arr2 = RuleDoc.parse(moved2)!!
        val ids = (0 until arr2.size()).map { arr2[it].asJsonObject.get("id").asString }
        assertEquals(listOf("cn", "en", "example-ad", "heading-space", "private-fix"), ids)
    }

    @Test
    fun removeDeletesAndRenumbers() {
        val s = store()
        val json = RuleDoc.remove(RuleStore.DEFAULT, 3)!!
        s.parse(json)
        val arr = RuleDoc.parse(json)!!
        assertEquals(4, arr.size())
        val orders = (0 until arr.size()).map { arr[it].asJsonObject.get("order").asInt }
        assertEquals(listOf(10, 20, 30, 40), orders)
        assertTrue((0 until arr.size()).none { arr[it].asJsonObject.get("id").asString == "example-ad" })
        assertNull(RuleDoc.remove(RuleStore.DEFAULT, 99))
        assertNull(RuleDoc.move(RuleStore.DEFAULT, 99, 1, true))
    }
}
