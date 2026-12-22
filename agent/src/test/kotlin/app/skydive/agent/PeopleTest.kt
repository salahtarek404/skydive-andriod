package app.skydive.agent

import app.skydive.agent.People.Found
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.Reading
import app.skydive.core.safety.testing.FakePhone
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleTest {
    private val names = listOf("Sara", "Sara Adel", "Omar Khaled", "Zoë 🌸", "محمد علي", "Mona (work)", "Mona home")
    private val people = People(names.mapIndexed { index, name -> Person(index.toLong(), name) })

    private fun chosen(name: String) = (people.find(name) as? Found.One)?.person?.name

    @Test
    fun `finds one person by the whole name or part of it`() {
        assertEquals("Sara", chosen("sara"))
        assertEquals("Omar Khaled", chosen("Khaled"))
        assertEquals("Zoë 🌸", chosen("zoe"))
        assertEquals("محمد علي", chosen("محمد"))
    }

    @Test
    fun `never guesses between people or picks a name that is only close`() {
        assertEquals(Found.Unsure(listOf("Mona (work)", "Mona home")), people.find("Mona"))
        assertEquals(Found.Unsure(listOf("Omar Khaled")), people.find("Omer"))
        val twins = People(listOf(Person(1, "Ali"), Person(2, "Ali")))
        assertTrue(twins.find("Ali") is Found.Unsure)
    }

    @Test
    fun `says when it knows nobody or can't look`() {
        assertEquals(Found.None, people.find("Bartholomew"))
        assertEquals(Found.None, people.find("!"))
        assertEquals(Found.Unknown, People(null).find("Sara"))
        assertEquals(Found.Unknown, People(emptyList()).find("Sara"))
    }

    @Test
    fun `the tool opens a sure match and names only the close ones`() =
        runTest {
            val screen = (FakePhone().read() as Reading.Screen).snapshot

            fun open(name: String) =
                ToolParser(
                    people,
                ) { null }.parse(ToolCall("1", "open_chat", buildJsonObject { put("person", name) }), screen)
            assertEquals(Step.Act(PhoneAction.OpenChat(0, "Sara")), open("Sara"))
            val unsure = (open("Mona") as Step.Invalid).reason
            assertTrue("Mona home" in unsure && "Omar" !in unsure)
        }
}
