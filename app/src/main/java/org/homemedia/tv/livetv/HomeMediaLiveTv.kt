package org.homemedia.tv.livetv

import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.leanback.widget.Row
import androidx.lifecycle.lifecycleScope
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.homemedia.tv.toolbar.PillItem
import org.homemedia.tv.toolbar.PillRow
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * HomeMedia additions to the upstream Live TV library screen (BrowseViewFragment, LIVETV):
 * a pill row (Programs / Guide / Channels / Recordings / Schedule / Series) above the rows, and the
 * Recent, Favourite and country channel rows at the top of the rows list.
 */
class HomeMediaLiveTv(private val fragment: Fragment) : KoinComponent {
	private val navigationRepository by inject<NavigationRepository>()
	private val rows = HomeMediaChannelRows(fragment.requireContext(), fragment.lifecycleScope, ChannelRowsMode.LiveTv)

	/** Upstream "Favorite channels" / "Other channels" rows are replaced by ours. */
	fun replacesUpstreamChannelRows() = true

	/** Called from onViewCreated: put the pill row where the summary text sits. */
	fun installPills(root: View, onPrograms: Runnable) {
		val container = root as? RelativeLayout ?: return
		val summary = root.findViewById<View>(R.id.summary)
		val rowsFrame = root.findViewById<View>(R.id.rowsFragment)
		val pills = buildList {
			add(PillItem("programs", fragment.getString(R.string.homemedia_live_programs), R.drawable.ic_tv))
			add(PillItem("guide", fragment.getString(R.string.homemedia_live_guide), R.drawable.ic_guide))
			add(PillItem("channels", fragment.getString(R.string.homemedia_live_channels), R.drawable.ic_grid))
			add(PillItem("recordings", fragment.getString(R.string.homemedia_live_recordings), R.drawable.ic_record))
			if (RecordingsManagerFragment.on()) add(PillItem("manage", fragment.getString(R.string.homemedia_live_manage), R.drawable.ic_settings))
			// all six for every user, like the web (Schedule and Series only list recordings)
			add(PillItem("schedule", fragment.getString(R.string.homemedia_live_schedule), R.drawable.ic_calendar))
			add(PillItem("series", fragment.getString(R.string.homemedia_live_series), R.drawable.ic_record_series))
		}
		val compose = ComposeView(root.context).apply {
			id = View.generateViewId()
			setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
			setContent {
				PillRow(pills, selectedKey = null, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp), onClick = { item ->
					when (item.key) {
						"programs" -> onPrograms.run()
						"guide" -> navigationRepository.navigate(Destinations.liveTvGuide)
						"channels" -> navigationRepository.navigate(ChannelGridFragment.all())
						"recordings" -> navigationRepository.navigate(Destinations.liveTvRecordings)
						"manage" -> navigationRepository.navigate(RecordingsManagerFragment.destination())
						"schedule" -> navigationRepository.navigate(Destinations.liveTvSchedule)
						"series" -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
					}
				})
			}
		}
		val params = RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
			addRule(RelativeLayout.BELOW, R.id.infoRow)
			topMargin = (8 * root.resources.displayMetrics.density).toInt()
		}
		container.addView(compose, params)
		summary?.visibility = View.GONE
		// Up from the first channel row should land on the pills: Android hands that focus move to the
		// Home button in the corner instead, so send it to the pills (Down from Home still works normally)
		if (rowsFrame != null) {
			val redirect = android.view.ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
				if (old != null && new != null && old.isInside(rowsFrame) && !new.isInside(rowsFrame) && !new.isInside(compose)) {
					compose.post { compose.requestFocus(View.FOCUS_DOWN) } // enters at the first pill
				}
			}
			root.viewTreeObserver.addOnGlobalFocusChangeListener(redirect)
			root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
				override fun onViewAttachedToWindow(v: View) = Unit
				override fun onViewDetachedFromWindow(v: View) {
					v.viewTreeObserver.removeOnGlobalFocusChangeListener(redirect)
				}
			})
		}
		(rowsFrame?.layoutParams as? RelativeLayout.LayoutParams)?.let {
			it.addRule(RelativeLayout.BELOW, compose.id)
			rowsFrame.layoutParams = it
		}
	}

	/** Called whenever upstream (re)builds its rows adapter. */
	fun attachRows(adapter: MutableObjectAdapter<Row>, selectFirstRow: Runnable) =
		rows.attach(adapter, insertAt = { 0 }, onFirstRows = { selectFirstRow.run() })

	fun onItemClicked(item: Any?): Boolean = rows.onItemClicked(item)

	fun refresh() = rows.refresh()
}

private fun View.isInside(ancestor: View): Boolean {
	var v: View? = this
	while (v != null) {
		if (v === ancestor) return true
		v = v.parent as? View
	}
	return false
}
