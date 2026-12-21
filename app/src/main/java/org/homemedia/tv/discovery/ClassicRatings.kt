package org.homemedia.tv.discovery

import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** The ratings line on upstream's Classic details screen: plain text chips added to its info row. */
object ClassicRatings {
	private const val TAG = "homemedia_classic_ratings"

	/** Upstream hook (MyDetailsOverviewRowPresenter.setItem), after the info row is filled. */
	@JvmStatic
	fun attach(infoRow: LinearLayout, item: BaseItemDto) {
		infoRow.findViewWithTag<View>(TAG)?.let { infoRow.removeView(it) }
		val discovery = GlobalContext.getOrNull()?.getOrNull<DiscoveryClient>() ?: return
		val text = TextView(infoRow.context).apply {
			tag = TAG
			setTextColor(Color.argb(230, 255, 255, 255))
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
			visibility = View.GONE
			val pad = (12 * resources.displayMetrics.density).toInt()
			setPadding(pad, 0, 0, 0)
		}
		infoRow.addView(text)
		val owner = infoRow.findViewTreeLifecycleOwner() ?: return
		owner.lifecycleScope.launch {
			val chips = runCatching {
				discovery.refresh()
				discovery.ratings(item.id)
			}.onFailure { Timber.w(it, "Classic ratings") }.getOrDefault(emptyList())
			val line = line(chips)
			if (line.isNotEmpty() && text.parent === infoRow) {
				text.text = line
				text.visibility = View.VISIBLE
			}
		}
	}

	/** Pure: "IMDb 7.8 · RT 91%". */
	fun line(chips: List<String>): String = chips.joinToString("  ·  ")
}
