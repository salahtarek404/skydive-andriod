package app.skydive.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppCatalogTest {
    private val apps =
        listOf("Google Maps", "Google Play Store", "Messages", "Messenger", "YouTube", "YouTube Music")
            .map { InstalledApp(it, it.lowercase()) }

    private fun find(name: String) = AppCatalog.find(apps, name)?.name

    @Test
    fun `finds an app by its exact name or an unmistakable part`() {
        assertEquals("YouTube", find("you tube"))
        assertEquals("Google Maps", find("maps"))
        assertEquals("Google Play Store", find("play store"))
    }

    @Test
    fun `suggests apps with a name like the missing one`() {
        assertEquals(listOf("Messages", "Messenger"), AppCatalog.near(apps, "messaging"))
        assertEquals(emptyList<String>(), AppCatalog.near(apps, "tv"))
    }

    @Test
    fun `never guesses between several apps`() {
        assertNull(find("mess"))
        assertNull(find("google"))
        assertNull(find("?!"))
    }
}
