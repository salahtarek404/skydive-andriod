package app.skydive.device.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearedFieldTest {
    @Test
    fun `knows a placeholder from text that is still there`() {
        assertTrue(ClearedField.isPlaceholder("skydive test", "Ask Meta AI or Search", null))
        assertTrue(ClearedField.isPlaceholder("", "Search", "Search"))
        assertFalse(ClearedField.isPlaceholder("skydive test", "skydive test", null))
        assertFalse(ClearedField.isPlaceholder("skydive test", "skydive", null))
        assertFalse(ClearedField.isPlaceholder("skydive", "skydive test", null))
        assertFalse(ClearedField.isPlaceholder("", "Search", null))
    }
}
