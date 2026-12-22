package app.skydive.core.safety

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivateFieldsTest {
    private fun matches(
        label: String = "",
        resource: String = "",
        password: Boolean = false,
    ) = PrivateFields.matches(password, listOf(label), resource)

    @Test
    fun `finds private fields by flag, label or resource name`() {
        assertTrue(matches(password = true))
        val labels =
            listOf(
                "Password",
                "Enter your PIN",
                "Card number",
                "One-time code",
                "CVV",
                "Contraseña",
                "Mot de passe",
                "Kennwort",
                "Senha",
                "كلمة المرور",
                "رمز التحقق",
                "6-digit verification code",
            )
        for (label in labels) assertTrue(label, matches(label))
        for (name in listOf(
            "password_input",
            "etPinCode",
            "com.app:id/cardNumber",
            "otp",
        )) {
            assertTrue(name, matches(resource = name))
        }
    }

    @Test
    fun `leaves ordinary fields alone`() {
        for (label in listOf(
            "Search",
            "Message",
            "Shopping list",
            "Pinned notes",
            "Address",
        )) {
            assertFalse(label, matches(label))
        }
        for (name in listOf("search_src_text", "message_input", "spinner")) assertFalse(name, matches(resource = name))
    }
}
