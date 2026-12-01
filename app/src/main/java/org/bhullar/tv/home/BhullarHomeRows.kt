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
}
