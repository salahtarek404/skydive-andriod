package app.skydive.core.commands

import app.skydive.core.model.GlobalKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InstantCommandTest {
    @Test
    fun `understands plain commands and leaves the rest to the model`() {
        assertEquals(LocalCommand.OpenApp("YouTube"), InstantCommand.parse("Can you please open YouTube."))
        assertEquals(LocalCommand.Press(GlobalKey.BACK), InstantCommand.parse("Go back"))
        assertNull(InstantCommand.parse("Tap send"))
        assertNull(InstantCommand.parse("Send Sam a message"))
    }

    @Test
    fun `reads how to save and run a routine`() {
        assertEquals("morning setup", InstantCommand.saveAs("Save that as morning setup."))
        assertNull(InstantCommand.saveAs("Save the photo to my files"))
        assertEquals(listOf("Run morning setup", "morning setup"), InstantCommand.names("Run morning setup"))
    }
}
