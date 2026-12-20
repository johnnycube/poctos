package io.github.johnnycube.poctos.ui.clipboard

import io.github.johnnycube.poctos.ui.text.UntrustedString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RenderMarksTest {
    @Test
    fun theIsolationAndBreakMarksOfTheRendererGo() {
        val selected = "⁨eyJhbGciOiJIUzI1NiJ9⁩ ⁦a⁧b​c⁠d 10.​20.​0.​22"
        assertEquals("eyJhbGciOiJIUzI1NiJ9 abcd 10.20.0.22", withoutRenderMarks(selected))
    }

    @Test
    fun textWithoutThemIsKeptAsItIs() {
        val text = "token: ZXlK ‹U+2068› ‌‍‎‏⁡ ü"
        assertSame(text, withoutRenderMarks(text))
    }

    /** Why removing them is safe: the same characters in machine text are drawn as markers, never as themselves. */
    @Test
    fun machineTextNeverShowsTheseCharactersRaw() {
        for (codePoint in RENDER_MARKS) {
            assertTrue(
                UntrustedString.mustEscape(codePoint, allowLineBreaks = true),
                "U+" + codePoint.toString(HEX),
            )
        }
    }

    private companion object {
        const val HEX = 16
        val RENDER_MARKS = listOf(0x2066, 0x2067, 0x2068, 0x2069, 0x200B, 0x2060)
    }
}
