package app.skydive.device.accessibility

/** Whether a list only moves sideways, such as a row of tabs, so that "scroll down" must leave it alone. */
internal fun sidewaysOnly(
    className: String,
    actions: Set<Int>,
    sideways: Set<Int>,
    upAndDown: Set<Int>,
): Boolean {
    val name = className.substringAfterLast('.')
    if ("HorizontalScrollView" in name || "ViewPager" in name) return true
    return actions.any { it in sideways } && actions.none { it in upAndDown }
}
