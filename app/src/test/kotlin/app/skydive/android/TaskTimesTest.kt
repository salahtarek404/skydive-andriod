package app.skydive.android

import app.skydive.device.voice.Heard
import app.skydive.device.voice.VoiceIo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskTimesTest {
    @Test
    fun `counts talking apart from using the phone`() =
        runTest {
            var now = 0L
            val times = TaskTimes { now }
            val voice =
                object : VoiceIo {
                    override suspend fun speak(text: String) {
                        now += 2_000
                    }

                    override suspend fun listen() = Heard.Words("yes").also { now += 3_000 }
                }
            times.around(voice).apply {
                speak("Hello")
                listen()
            }
            now += 4_000
            val expected = "Took 9 s: 0 s waiting for the AI in 0 steps, 5 s talking, 4 s using the phone."
            assertEquals(expected, times.summary())
        }
}
