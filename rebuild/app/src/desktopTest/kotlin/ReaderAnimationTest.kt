@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package yuedu.app

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import java.io.File
import kotlin.test.*
import yuedu.*

class ReaderAnimationTest {
    private class Rig(
        val scene: ImageComposeScene, val pos: MutableState<Int>, val prefs: MutableState<Prefs>,
        val moves: IntArray, val file: File
    ) {
        fun frames(n: Int, ms: Long = 30) { repeat(n) { scene.render().close(); Thread.sleep(ms) } }
        fun close() { scene.close(); file.delete() }
    }

    private fun rig(mobile: Boolean = true): Rig {
        val file = File.createTempFile("anim", ".txt")
        val text = (1..800).joinToString("\n") { "第${it}行。" + "这一段是测试正文。".repeat(6) }
        file.writeText(text)
        val book = BookFile(file, BookIndex(listOf(Block(0, 0)), text.length, file.length()))
        val rules = Rules.load("""{"version":1,"rules":[]}""")
        val pos = mutableStateOf(0); val prefs = mutableStateOf(defaultPrefs(!mobile)); val moves = IntArray(1)
        val scene = ImageComposeScene(if (mobile) 390 else 1280, if (mobile) 844 else 800) {
            YTheme(if (mobile) Platform.Android else Platform.Desktop, false) {
                Reader(book, rules, "anim", pos.value, prefs.value, "id", emptyList(),
                    { pos.value = it; moves[0]++ }, { prefs.value = it }, {}, emptyList(),
                    "长篇测试", null, true, false, null, {}, {}, {})
            }
        }
        repeat(8) { scene.render().close(); Thread.sleep(35) }
        return Rig(scene, pos, prefs, moves, file)
    }

    private fun ImageComposeScene.tapRight() {
        val p = Offset(390f - 60f, 844f / 2f)
        sendPointerEvent(PointerEventType.Press, p)
        sendPointerEvent(PointerEventType.Release, p)
    }

    @Test fun turnTranslatesThenCommitsOnce() {
        val rig = rig()
        try {
            val s = rig.scene
            s.tapRight()
            s.render().close()
            assertEquals(0, rig.pos.value, "turn committed before the animation started")
            assertEquals(0, rig.moves[0])
            Thread.sleep(40); s.render().close()
            assertEquals(0, rig.pos.value, "turn committed mid-animation")
            assertEquals(0, rig.moves[0], "onMoved must wait for the animation to finish")
            val end = System.currentTimeMillis() + 1500
            while (rig.pos.value == 0 && System.currentTimeMillis() < end) { s.render().close(); Thread.sleep(20) }
            val first = rig.pos.value
            assertTrue(first > 0, "animated turn never committed")
            assertEquals(1, rig.moves[0], "animated turn must commit exactly once")
            rig.frames(6, 30)
            assertEquals(1, rig.moves[0], "position committed more than once")
            assertEquals(first, rig.pos.value)
        } finally { rig.close() }
    }

    @Test fun layoutChangeCancelsPendingTurn() {
        val rig = rig()
        try {
            val s = rig.scene
            s.tapRight(); s.render().close()
            rig.prefs.value = rig.prefs.value.copy(fontSize = rig.prefs.value.fontSize + 1)
            rig.frames(10, 30)
            assertEquals(0, rig.pos.value, "layout change must cancel the pending turn")
            assertEquals(0, rig.moves[0], "cancelled turn must not commit")
        } finally { rig.close() }
    }

    @Test fun externalJumpCancelsPendingTurn() {
        val rig = rig()
        try {
            val s = rig.scene
            s.tapRight(); s.render().close()
            rig.frames(1, 30)
            rig.pos.value = 12345
            rig.frames(10, 30)
            assertEquals(12345, rig.pos.value, "external jump must cancel the pending turn")
            assertEquals(0, rig.moves[0], "cancelled turn must not commit")
        } finally { rig.close() }
    }
}
