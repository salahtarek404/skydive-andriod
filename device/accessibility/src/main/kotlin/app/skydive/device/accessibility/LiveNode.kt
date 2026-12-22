package app.skydive.device.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import app.skydive.core.model.Bounds

/** Reads a real accessibility node. */
internal class LiveNode(
    val info: AccessibilityNodeInfo,
) : RawNode {
    override val className get() = info.className?.toString().orEmpty()
    override val text get() = info.text?.toString().orEmpty()
    override val description get() = info.contentDescription?.toString().orEmpty()
    override val hint get() = info.hintText?.toString().orEmpty()

    @Suppress("DEPRECATION") // The replacement needs Android 16.
    override val labelledBy get() =
        info.labeledBy
            ?.text
            ?.toString()
            .orEmpty()
    override val resourceName get() = info.viewIdResourceName.orEmpty()
    override val bounds get() = Rect().also(info::getBoundsInScreen).toBounds()
    override val visible get() = info.isVisibleToUser
    override val password get() = info.isPassword
    override val showingHint get() = info.isShowingHintText
    override val clickable get() = info.isClickable
    override val longClickable get() = info.isLongClickable
    override val editable get() = info.isEditable
    override val scrollable get() = info.isScrollable
    override val checkable get() = info.isCheckable

    @Suppress("DEPRECATION") // The replacement needs Android 16.
    override val checked get() = info.isChecked
    override val selected get() = info.isSelected
    override val focused get() = info.isFocused
    override val enabled get() = info.isEnabled
    override val children get() = (0 until info.childCount).asSequence().mapNotNull(info::getChild).map(::LiveNode)
}

internal fun Rect.toBounds() = Bounds(left, top, right, bottom)
