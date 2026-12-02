package org.homemedia.tv.home

import android.os.Bundle
import android.view.View
import androidx.leanback.widget.Row
import androidx.lifecycle.lifecycleScope
import org.homemedia.tv.livetv.HomeMediaChannelRows
import org.homemedia.tv.livetv.ChannelRowsMode
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.androidtv.ui.browsing.BrowseRowDef
import org.jellyfin.androidtv.ui.browsing.EnhancedBrowseFragment
import org.jellyfin.androidtv.ui.browsing.RowLoader
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** "Favorites" top-bar tab: favourite channels, movies, shows, episodes (like the web's Favorites tab). */
class FavoritesFragment : EnhancedBrowseFragment() {
	private val channelRows by lazy {
		HomeMediaChannelRows(requireContext(), lifecycleScope, ChannelRowsMode.LiveTv) { it == "favourites" }
	}

	override fun setupQueries(rowLoader: RowLoader) {
		val triggers = arrayOf(ChangeTriggerType.FavoriteUpdate, ChangeTriggerType.LibraryUpdated)
		mRows.add(BrowseRowDef(getString(R.string.lbl_movies), favourites(BaseItemKind.MOVIE), 60, triggers))
		mRows.add(BrowseRowDef(getString(R.string.lbl_tv_series), favourites(BaseItemKind.SERIES), 60, triggers))
		mRows.add(BrowseRowDef(getString(R.string.lbl_episodes), favourites(BaseItemKind.EPISODE), 60, triggers))
		rowLoader.loadRows(mRows)
	}

	override fun addAdditionalRows(rowAdapter: MutableObjectAdapter<Row>) {
		channelRows.attach(
			rowAdapter,
			// the channel row goes above the selected row; keep the selection on the first row
			onFirstRows = { mRowsFragment?.view?.post { mRowsFragment?.setSelectedPosition(0, false) } },
			insertAt = { 0 },
		)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		mTitle.text = getString(R.string.homemedia_favorites_tab)
		mClickedListener.registerListener { _, item, _, _ -> channelRows.onItemClicked(item) }
	}

	private fun favourites(kind: BaseItemKind) = GetItemsRequest(
		fields = ItemRepository.itemFields,
		includeItemTypes = setOf(kind),
		recursive = true,
		imageTypeLimit = 1,
		filters = setOf(ItemFilter.IS_FAVORITE),
		sortBy = setOf(ItemSortBy.SORT_NAME),
		sortOrder = setOf(SortOrder.ASCENDING),
	)

	companion object {
		fun destination() = fragmentDestination<FavoritesFragment>()
	}
}
