package app.skydive.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenPromptTest {
    @Test
    fun `masks card numbers and one-time codes but keeps the element number and position`() {
        assertEquals(
            "1234: text \"Card [hidden]\" @1000,2000",
            mask("1234: text \"Card 4111 1111 1111 1111\" @1000,2000"),
        )
        assertEquals(
            "1234: text \"Your code is [hidden]\" @1000,2000",
            mask("1234: text \"Your code is 482913\" @1000,2000"),
        )
        assertEquals(
            "7: text \"G-[hidden] is your verification code\" @1,2",
            mask("7: text \"G-482913 is your verification code\" @1,2"),
        )
    }

    @Test
    fun `keeps ordinary numbers`() {
        for (line in listOf(
            "1: text \"Call 01001234567\" @1,2",
            "2: text \"Order 1234567890123\" @1,2",
            "3: text \"Year 2026\" @1,2",
        )) {
            assertEquals(line, mask(line))
        }
    }

    private fun mask(line: String) = ScreenPrompt.mask(line)
}
