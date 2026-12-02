package org.homemedia.tv.theme

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import org.jellyfin.androidtv.R

/**
 * HomeMedia styling for the upstream Live TV guide (static theme, see THEME.md): glass cells with a
 * thin border, focused cell solid white with black text, rounded corners, theme backgrounds.
 * Every method is a no-op when the HomeMedia theme is not active, so upstream themes are unchanged.
 */
object GuideStyler {
	private const val TAG_TEXT_COLOR = 0x7B4A11

	/** Called from ProgramGridCell / GuideChannelHeader onFocusChanged. Returns true if it handled styling. */
	@JvmStatic
	fun onFocusChanged(view: View, focused: Boolean, unfocusedFill: Int): Boolean {
		val t = HomeMediaTheme.active ?: return false
		val d = view.resources.displayMetrics.density
		val radius = (6 * d)
		val airingNow = view.getTag(R.id.homemedia_airing_now) == true
		view.background = if (focused) {
			ThemeDrawables.rounded(t.color("pillFocusedBackground"), radius)
		} else {
			val fill = when {
				unfocusedFill != 0 -> unfocusedFill.toLong() and 0xFFFFFFFF
				airingNow -> 0x1AFFFFFF
				else -> 0x0AFFFFFF
			}
			val stroke = if (airingNow) (t.accent and 0x00FFFFFF) or 0x59000000 else 0x1AFFFFFF
			ThemeDrawables.rounded(fill, radius, stroke, (1 * d).toInt().coerceAtLeast(1))
		}
		// the inflated child carries upstream's square light_border; the rounded parent replaces it
		(view as? ViewGroup)?.getChildAt(0)?.background = null
		tintTexts(view, if (focused) t.color("pillFocusedText").toInt() else null)
		return true
	}

	/** Initial unfocused style for a cell/header created by the guide. */
	@JvmStatic
	fun styleCell(view: View, unfocusedFill: Int) {
		onFocusChanged(view, false, unfocusedFill)
	}

	/** Program cells: programmes airing now get a brighter fill and an accent border. */
	@JvmStatic
	fun styleProgramCell(view: View, unfocusedFill: Int, start: java.time.LocalDateTime?, end: java.time.LocalDateTime?) {
		val now = java.time.LocalDateTime.now()
		view.setTag(R.id.homemedia_airing_now, start != null && end != null && !start.isAfter(now) && end.isAfter(now))
		styleCell(view, unfocusedFill)
	}

	/** Called once from LiveTvGuideFragment after inflating the guide layout. */
	@JvmStatic
	fun styleGuide(root: View) {
		val t = HomeMediaTheme.active ?: return
		val panel = ((t.bg2 and 0x00FFFFFF) or 0xE6000000).toInt()
		root.background = PageBackgroundDrawable(t)
		for (id in listOf(R.id.channelScroller, R.id.programVScroller)) root.findViewById<View>(id)?.setBackgroundColor(0)
		for (id in listOf(R.id.timelineHScroller, R.id.displayDate)) root.findViewById<View>(id)?.setBackgroundColor(panel)
	}

	private fun tintTexts(view: View, color: Int?) {
		when (view) {
			is TextView -> {
				val original = view.getTag(R.id.homemedia_original_text_color) as? Int
					?: view.currentTextColor.also { view.setTag(R.id.homemedia_original_text_color, it) }
				view.setTextColor(color ?: original)
			}
			is ViewGroup -> view.children.forEach { tintTexts(it, color) }
		}
	}

	@Suppress("unused")
	private val keep = TAG_TEXT_COLOR
}
