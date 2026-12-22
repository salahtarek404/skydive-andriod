package app.skydive.core.safety

/** Recognizes fields whose contents must never be read or typed. */
object PrivateFields {
    private val phrases =
        Phrases(
            listOf(
                "password",
                "passwords",
                "passcode",
                "passphrase",
                "passwort",
                "kennwort",
                "contrasena",
                "clave",
                "mot de passe",
                "senha",
                "كلمة المرور",
                "كلمة السر",
                "الرقم السري",
                "pin",
                "pin code",
                "pincode",
                "رمز pin",
                "card number",
                "credit card",
                "debit card",
                "cardnumber",
                "ccnumber",
                "cc number",
                "numero de tarjeta",
                "numero de carte",
                "kartennummer",
                "numero do cartao",
                "رقم البطاقة",
                "cvv",
                "cvc",
                "cvv2",
                "security code",
                "codigo de seguridad",
                "expiry date",
                "expiration date",
                "otp",
                "totp",
                "2fa",
                "one time code",
                "one time password",
                "verification code",
                "authentication code",
                "codigo de verificacion",
                "code de verification",
                "bestatigungscode",
                "codigo de verificacao",
                "رمز التحقق",
                "sms code",
                "backup code",
                "recovery code",
                "recovery phrase",
                "seed phrase",
                "private key",
                "secret key",
                "api key",
                "iban",
                "routing number",
                "account number",
                "social security number",
                "ssn",
            ),
        )

    /** True if the system says so, or if any name of the field does. */
    fun matches(
        isPassword: Boolean,
        labels: List<String>,
        resourceName: String,
    ): Boolean =
        isPassword ||
            labels.any { phrases.findIn(it) != null } ||
            phrases.findIn(Words.ofResource(resourceName)) != null
}
