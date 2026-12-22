package app.skydive.agent

import app.skydive.core.model.Bounds
import app.skydive.core.safety.testing.button
import org.junit.Assert.assertEquals
import org.junit.Test

class CountdownTest {
    private fun at(
        text: String,
        column: Int,
        row: Int,
    ) = button(text).copy(bounds = Bounds(column * 300, row * 200, column * 300 + 200, row * 200 + 100))

    @Test
    fun `reads every way a clock can show a time`() {
        assertEquals(listOf(776), Countdown.times(listOf(button("12:56"))))
        assertEquals(listOf(776), Countdown.times(listOf(button("").copy(description = "12 minutes 56 seconds"))))
        assertEquals(listOf(4376), Countdown.times(listOf(button("1 hour, 12 minutes and 56 seconds"))))
        assertEquals(listOf(776), Countdown.times(listOf(at("56", 1, 0), at(":", 2, 0), at("12", 0, 0))))
    }

    @Test
    fun `doesn't take the setup dials for a 13 minute timer that is running`() {
        val dials =
            listOf(listOf("23", "12", "59"), listOf("00", "13", "00"), listOf("01", "14", "01"))
                .flatMapIndexed { row, numbers -> numbers.mapIndexed { column, text -> at(text, column, row) } }
        assertEquals(emptyList<Int>(), Countdown.times(dials).filter { it in 765..779 })
    }
}
