package ai.etti.clawhark

import android.widget.ScrollView
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Keeps scrolling screens inside the visible circle of a round watch.
 *
 * Play's Wear quality review rejects apps whose text or controls are cut off by the curved screen
 * edge at the default font size (watch versionCode 27 was rejected for exactly that). On a round
 * screen this insets each scrolling screen the way BoxInsetLayout does: (1 - 1/sqrt(2)) / 2 of the
 * diameter on every side. The scroll view's own top and bottom padding move its clip edge inside
 * the circle, and the content's side padding keeps every line inside the inscribed square, so
 * scrolling content is cut by a straight line inside the screen, never by the curved edge. Square
 * screens keep the layout's own padding.
 */
object RoundScreenInsets {
    const val ROUND_INSET_FRACTION = 0.146f

    fun apply(scroll: ScrollView) {
        val resources = scroll.resources
        if (!resources.configuration.isScreenRound) return
        val content = scroll.getChildAt(0) ?: return
        val metrics = resources.displayMetrics
        val side = insetPx(metrics.widthPixels)
        val vertical = insetPx(metrics.heightPixels)
        scroll.clipToPadding = true
        scroll.setPaddingRelative(
            scroll.paddingStart,
            max(scroll.paddingTop, vertical),
            scroll.paddingEnd,
            max(scroll.paddingBottom, vertical)
        )
        content.setPaddingRelative(
            max(content.paddingStart, side),
            content.paddingTop,
            max(content.paddingEnd, side),
            content.paddingBottom
        )
    }

    fun insetPx(diameterPx: Int): Int = (diameterPx * ROUND_INSET_FRACTION).roundToInt()
}
