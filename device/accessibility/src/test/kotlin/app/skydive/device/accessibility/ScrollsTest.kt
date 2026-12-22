package app.skydive.device.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollsTest {
    private val sideways = setOf(1, 2)
    private val upAndDown = setOf(3, 4)

    private fun across(
        name: String,
        vararg actions: Int,
    ) = sidewaysOnly(name, actions.toSet(), sideways, upAndDown)

    @Test
    fun `rows of tabs and pages are left alone when scrolling down`() {
        assertTrue(across("android.widget.HorizontalScrollView"))
        assertTrue(across("androidx.viewpager.widget.ViewPager"))
        assertTrue(across("android.view.View", 1, 9))
        assertFalse(across("android.widget.ScrollView", 3))
        assertFalse(across("androidx.recyclerview.widget.RecyclerView", 1, 3))
        assertFalse(across("android.widget.ListView", 9))
    }
}
