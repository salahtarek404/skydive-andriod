package app.skydive.proxy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PairingTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `keeps the same code and certificate after a restart`() {
        val first = Pairing(folder.root)
        val second = Pairing(folder.root)
        assertEquals(first.link("192.168.1.5", 8787), second.link("192.168.1.5", 8787))
        assertTrue(
            first.link("192.168.1.5", 8787).startsWith("skydive://pair?url=https%3A%2F%2F192.168.1.5%3A8787&code="),
        )
    }

    @Test
    fun `every server has its own code and certificate`() {
        val a = Pairing(folder.newFolder("a"))
        val b = Pairing(folder.newFolder("b"))
        assertNotEquals(a.code, b.code)
        assertNotEquals(a.fingerprint, b.fingerprint)
    }
}
