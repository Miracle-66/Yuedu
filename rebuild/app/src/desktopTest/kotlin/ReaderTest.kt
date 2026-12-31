package yuedu.app

import com.google.gson.Gson
import kotlin.test.*

class ReaderTest {
    @Test fun defaultsAndLegacyPreferences() {
        val old=Gson().fromJson("""{"theme":"Green","fontSize":23,"grid":false,"indent":false}""",Prefs::class.java)
        assertFalse(old.indent)
        assertEquals(23,old.fontSize)
        assertEquals(30,old.autoSeconds)
        assertTrue(old.favorites.isEmpty())
        assertTrue(old.token.isEmpty())
        assertFalse(old.volumeKeys)
        assertEquals(28,defaultPrefs(false).marginDp)
        assertEquals(12,defaultPrefs(false).paragraph)
        assertEquals(2,defaultPrefs(true).columns)
        val favorite=old.copy(favorites=setOf("abc"),sort=2,reverse=true,token="t",volumeKeys=true)
        assertEquals(favorite,Gson().fromJson(Gson().toJson(favorite),Prefs::class.java))
    }

    @Test fun pageRanges() {
        assertEquals(emptyList(),columnStarts(0,80,{30},{0}))
        assertEquals(listOf(0,2,4),columnStarts(5,80,{40},{0}))
        assertEquals(listOf(0,1,2),columnStarts(3,60,{30},{1}))
        assertEquals(listOf(0,1,2),columnStarts(3,10,{30},{0}))
        val ranges=columnStarts(10001,500,{25},{0})
        assertEquals(501,ranges.size)
        assertEquals(10000,ranges.last())
    }

    @Test fun bookSeekNotWindowSeek() {
        assertEquals(1_000_000,seekPosition(.5f,0,2_000_000))
        assertEquals(4200,seekPosition(1f,3800,4200))
        assertEquals(3800,seekPosition(-.2f,3800,4200))
        assertEquals(0,seekPosition(.75f,0,0))
        assertEquals(Int.MAX_VALUE,seekPosition(1f,0,Int.MAX_VALUE))
    }
}
