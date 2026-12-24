package io.legado.core.txt

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class V3MappingTest {

    data class V3Rule(
        val id: String,
        val priority: Int,
        val target: String,
        val find: String,
        val put: String
    )

    data class V3Case(
        val raw: String,
        val expected: String,
        val points: List<List<Any>>
    )

    data class V3Cases(
        val profile: String,
        val unit: String,
        val rules: List<V3Rule>,
        val cases: List<V3Case>
    )

    private val gson = Gson()
    private val cases: V3Cases by lazy {
        val json = javaClass.classLoader.getResourceAsStream("v3-cases.json")
            ?.bufferedReader()?.readText()
            ?: throw IllegalStateException("v3-cases.json not found")
        gson.fromJson(json, object : TypeToken<V3Cases>() {}.type)
    }

    private fun toRules(rules: List<V3Rule>): List<TxtLocation.TextRule> =
        rules.map { TxtLocation.TextRule(it.id, it.priority, it.target, it.find, it.put) }

    @Test
    fun v3Cases() {
        val rules = toRules(cases.rules)
        for (c in cases.cases) {
            val m = TxtLocation.editionMap(c.raw, TxtLocation.compileBody(c.raw, rules))
            assertEquals(c.expected, m.next, "case: ${c.raw}")
            for (pt in c.points) {
                val i = (pt[0] as Number).toInt()
                val raw = (pt[1] as Number).toInt()
                val status = pt[2] as String
                assertEquals(
                    TxtLocation.PointResult(raw, status),
                    m.point(i),
                    "case: ${c.raw}, point: $i"
                )
            }
        }
    }

    @Test
    fun canonicalToRawToCanonicalCrlfBom() {
        val s = "\uFEFF甲\r\n 广告行乙"
        val m = TxtLocation.editionMap(s, TxtLocation.compileBody(s, toRules(cases.rules)))
        assertEquals(TxtLocation.AnchorResult(1, "exact"), m.anchor(4))
        assertEquals(TxtLocation.AnchorResult(1, "review"), m.anchor(2))
    }

    @Test
    fun spanningPatchNotAutoMigrated() {
        val s = "甲广告行乙"
        val m = TxtLocation.editionMap(s, TxtLocation.compileBody(s, toRules(cases.rules)))
        assertEquals(TxtLocation.RangeResult.Review, m.range(0, 5))
        assertEquals(TxtLocation.RangeResult.Exact(0, 1), m.range(0, 1))
        assertEquals(TxtLocation.RangeResult.Exact(1, 2), m.range(4, 5))
    }

    @Test
    fun rejectInvalidInputs() {
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.editionMap("广告行", TxtLocation.compileBody("广告行", toRules(cases.rules)))
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.compileBody("甲", listOf(TxtLocation.TextRule("x", 1, "body", "", "")))
        }
        assertFailsWith<IllegalArgumentException> {
            val rules = toRules(cases.rules)
            TxtLocation.compileBody("甲", rules + rules[0])
        }
        assertFailsWith<IllegalArgumentException> {
            TxtLocation.editionMap("甲𠀀乙", emptyList()).point(2)
        }
    }

    @Test
    fun rulePriorityBeatsPartialOverlap() {
        val s = "甲乙丙"
        val rules = toRules(cases.rules)
        val p = TxtLocation.compileBody(
            s,
            listOf(rules[1].copy(find = "甲乙"), rules[0].copy(find = "乙丙"))
        )
        assertEquals("甲", TxtLocation.editionMap(s, p).next)
    }
}
