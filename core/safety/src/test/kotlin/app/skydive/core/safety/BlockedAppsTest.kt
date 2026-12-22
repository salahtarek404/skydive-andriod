package app.skydive.core.safety

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockedAppsTest {
    @Test
    fun `blocks banks, payments, password managers and authenticators`() {
        val apps = BlockedApps()
        for (name in listOf(
            "com.paypal.android.p2pmobile",
            "com.example.mybank",
            "com.google.android.apps.authenticator2",
        )) {
            assertTrue(name, apps.isBlocked(name))
        }
        for (label in listOf("Acme Bank", "Samsung Wallet", "InstaPay", "محفظة", "Passwords")) {
            assertTrue(label, apps.isBlocked("com.example.x", label))
        }
    }

    @Test
    fun `leaves everyday apps alone`() {
        val everyday =
            mapOf(
                "com.android.settings" to "Settings",
                "com.android.chrome" to "Chrome",
                "com.google.android.apps.maps" to "Maps",
                "com.google.android.youtube" to "YouTube",
                "com.google.android.contacts" to "Contacts",
                "com.google.android.apps.messaging" to "Messages",
                "com.spotify.music" to "Spotify",
                "com.android.vending" to "Google Play Store",
                "com.google.android.calculator" to "Calculator",
            )
        everyday.forEach { (name, label) -> assertFalse(name, BlockedApps().isBlocked(name, label)) }
    }

    @Test
    fun `blocks apps the user adds, by package or by name, and changes apply at once`() {
        assertTrue(BlockedApps(setOf("com.example.diary")).isBlocked("com.example.diary"))
        assertTrue(BlockedApps(setOf("my diary")).isBlocked("com.example.x", "My Diary"))
        var list = emptySet<String>()
        val apps = BlockedApps { list }
        assertFalse(apps.isBlocked("com.example.diary", "Diary"))
        list = setOf("diary")
        assertTrue(apps.isBlocked("com.example.diary", "Diary"))
    }
}
