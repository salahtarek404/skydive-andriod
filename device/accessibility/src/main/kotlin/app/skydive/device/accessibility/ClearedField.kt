package app.skydive.device.accessibility

/** Some apps report the placeholder of an empty field as its text, and not all of them say so. */
internal object ClearedField {
    /**
     * True when [shown] is a placeholder and not part of the old text. Unrelated words that replace
     * the old text right after clearing can only be the placeholder.
     */
    fun isPlaceholder(
        before: String,
        shown: String,
        hint: CharSequence?,
    ): Boolean {
        if (shown == hint?.toString()) return true
        return before.isNotBlank() && shown !in before && before !in shown
    }
}
