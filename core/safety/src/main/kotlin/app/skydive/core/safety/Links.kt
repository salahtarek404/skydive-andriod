package app.skydive.core.safety

/** Sorts links by what opening them can do. */
internal object Links {
    enum class Risk { NONE, ASK, REFUSE }

    fun risk(uri: String): Risk =
        when (uri.trim().substringBefore(':', "").lowercase()) {
            "https", "geo" -> Risk.NONE
            "http", "tel", "sms", "smsto", "mms", "mmsto", "mailto", "market" -> Risk.ASK
            // Others can start hidden parts of apps or read files.
            else -> Risk.REFUSE
        }
}
