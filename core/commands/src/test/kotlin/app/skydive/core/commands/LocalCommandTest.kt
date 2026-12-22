/*
 * Ports the command checks in Scripts/test-glide.sh from skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 */
package app.skydive.core.commands

import app.skydive.core.model.GlobalKey
import app.skydive.core.model.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocalCommandTest {
    @Test
    fun `parses the supported commands`() {
        assertEquals(LocalCommand.Scroll(ScrollDirection.DOWN), LocalCommand.parse("Scroll down."))
        assertEquals(LocalCommand.Type("Hello"), LocalCommand.parse("TYPE Hello"))
        assertEquals(LocalCommand.Type("Hi there."), LocalCommand.parse("type Hi there."))
        assertEquals(LocalCommand.Tap("General"), LocalCommand.parse(" tap General. "))
        assertEquals(LocalCommand.OpenApp("Google Maps"), LocalCommand.parse("open Google Maps"))
        assertEquals(LocalCommand.Press(GlobalKey.BACK), LocalCommand.parse("Go back"))
    }

    @Test
    fun `ignores everything else`() {
        for (other in listOf("send email", "", "tap", "tap  ", "scroll sideways", "type", "opening", "type a\u0000b")) {
            assertNull(other, LocalCommand.parse(other))
        }
    }

    @Test
    fun `text allows any language but no control characters`() {
        for (good in listOf("hello", "مرحبا", "🚲", "one\ntwo")) assertNull(TextRules.error(good))
        for (bad in listOf("a\u0007", "a\tb", "x".repeat(TextRules.MAX_LENGTH + 1))) assertNotNull(TextRules.error(bad))
    }
}
