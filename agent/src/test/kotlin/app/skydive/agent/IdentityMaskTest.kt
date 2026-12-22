package app.skydive.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class IdentityMaskTest {
    @Test
    fun `hides the phone's own numbers on Settings screens only`() {
        for (value in listOf("+20 100 123 4567", "356938035643809", "R58M123ABCD", "a0:b1:c2:d3:e4:f5")) {
            assertEquals("3: text \"[hidden]\" @540,900", ScreenPrompt.mask("3: text \"$value\" @540,900", true))
        }
        for (kept in listOf("Android 11", "Galaxy A70", "SM-A705FN", "1080 x 2400", "30 seconds")) {
            val line = "3: text \"$kept\" @540,900"
            assertEquals(line, ScreenPrompt.mask(line, true))
        }
        val contact = "3: text \"+20 100 123 4567\" @540,900"
        assertEquals(contact, ScreenPrompt.mask(contact))
    }
}
