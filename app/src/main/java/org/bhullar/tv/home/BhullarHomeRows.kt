package org.bhullar.tv.home

import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import org.bhullar.tv.livetv.BhullarListRow
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter

object BhullarHomeRows {
	/**
	 * Recent/favourite channel rows go after the upstream "special" rows (notifications, now playing)
	 * that sit at the top, before the first media row.
	 */
	fun topInsertIndex(adapter: MutableObjectAdapter<Row>): Int {
		for (i in 0 until adapter.size()) {
			val row = adapter.get(i)
			if (row is BhullarListRow) return i
			if (row is ListRow && row.adapter is org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter) return i
		}
		return adapter.size()
	}

	/** Selected Home row; the featured slideshow is shown only while the first row (or the slideshow) has focus. */
	val selectedRow = kotlinx.coroutines.flow.MutableStateFlow(0)

	/**
	 * Row titles are drawn just above each row, outside the grid's top edge; below the featured
	 * slideshow the first title was cut off. Moves the alignment line down and tracks the selected row.
	 */
	fun setUp(grid: androidx.leanback.widget.VerticalGridView?) {
		selectedRow.value = 0
		if (grid == null || org.bhullar.tv.theme.BhullarTheme.active == null) return
		val extra = (TITLE_ROOM_DP * grid.resources.displayMetrics.density).toInt()
		// rows are placed by the window alignment line, not the grid edge
		grid.windowAlignmentOffset = grid.windowAlignmentOffset + extra
		grid.addOnChildViewHolderSelectedListener(object : androidx.leanback.widget.OnChildViewHolderSelectedListener() {
			override fun onChildViewHolderSelected(
				parent: androidx.recyclerview.widget.RecyclerView,
				child: androidx.recyclerview.widget.RecyclerView.ViewHolder?,
				position: Int,
				subposition: Int,
			) {
				selectedRow.value = position
			}
		})
	}

	private const val TITLE_ROOM_DP = 22
}
