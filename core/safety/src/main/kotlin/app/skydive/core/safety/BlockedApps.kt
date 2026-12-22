package app.skydive.core.safety

/** Apps the agent never reads or touches: banks, payments, password managers and authenticators. */
class BlockedApps(
    /** Apps the user added, by package or by name. Read on every check, so a change applies at once. */
    private val added: () -> Set<String>,
) {
    constructor(added: Set<String> = emptySet()) : this({ added })

    fun isBlocked(
        packageName: String,
        appName: String = "",
    ): Boolean {
        val name = packageName.lowercase()
        val listed = added()
        if (name in listed || appName.trim().lowercase() in listed || name in packages) return true
        if (packageWords.any { it in name }) return true
        return appWords.findIn(appName) != null || appWords.findIn(Words.ofResource(name)) != null
    }

    private companion object {
        val packages =
            setOf(
                "com.google.android.apps.walletnfcrel",
                "com.google.android.apps.nbu.paisa.user",
                "com.samsung.android.spay",
                "com.samsung.android.samsungpass",
                "com.samsung.android.samsungpassautofill",
                "com.paypal.android.p2pmobile",
                "com.venmo",
                "com.squareup.cash",
                "com.zellepay.zelle",
                "com.transferwise.android",
                "com.revolut.revolut",
                "com.robinhood.android",
                "com.coinbase.android",
                "com.binance.dev",
                "io.metamask",
                "com.wallet.crypto.trustapp",
                "com.chase.sig.android",
                "com.wf.wellsfargomobile",
                "com.konylabs.capitalone",
                "com.citi.citimobile",
                "com.onepassword.android",
                "com.agilebits.onepassword",
                "com.x8bit.bitwarden",
                "com.lastpass.lpandroid",
                "com.dashlane",
                "com.callpod.android_apps.keeper",
                "proton.android.pass",
                "keepass2android.keepass2android",
                "com.kunzisoft.keepass.free",
                "com.google.android.apps.authenticator2",
                "com.azure.authenticator",
                "com.authy.authy",
                "com.duosecurity.duomobile",
                "com.beemdevelopment.aegis",
                "org.fedorahosted.freeotp",
            )

        /** Safe to match anywhere in a package name, where words often run together. */
        val packageWords =
            listOf("bank", "banco", "banque", "authenticator", "passwordmanager", "keepass", "wallet", "fintech")

        val appWords =
            Phrases(
                listOf(
                    "bank",
                    "banking",
                    "mobile bank",
                    "banco",
                    "banque",
                    "banca",
                    "sparkasse",
                    "بنك",
                    "البنك",
                    "مصرف",
                    "wallet",
                    "محفظة",
                    "المحفظة",
                    "pay",
                    "instapay",
                    "paypal",
                    "payments",
                    "brokerage",
                    "trading",
                    "credit union",
                    "password",
                    "passwords",
                    "password manager",
                    "authenticator",
                    "keychain",
                    "1password",
                ),
            )
    }
}
