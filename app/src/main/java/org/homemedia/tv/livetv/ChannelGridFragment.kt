package org.homemedia.tv.livetv

import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.leanback.app.VerticalGridSupportFragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.VerticalGridPresenter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.koin.android.ext.android.inject

/** Grid of channels: "See all" for Recent (newest first) or the Channels pill (all, by number). */
class ChannelGridFragment : VerticalGridSupportFragment() {
	private val channelRepository by inject<ChannelRepository>()
	private val recentStore by inject<RecentChannelsStore>()
	private val actions by inject<ChannelActions>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val recentMode = arguments?.getString(ARG_MODE) == MODE_RECENT
		title = getString(if (recentMode) R.string.homemedia_recent_channels else R.string.homemedia_live_channels)
		setGridPresenter(VerticalGridPresenter().apply { numberOfColumns = 5 })
		val presenter = ChannelCardPresenter { item ->
			if (item is ChannelRowItem.Channel) actions.showMenu(requireContext(), item.channel)
		}
		val adapter = ArrayObjectAdapter(presenter)
		this.adapter = adapter
		onItemViewClickedListener = OnItemViewClickedListener { _, item, _, _ ->
			if (item is ChannelRowItem.Channel) actions.play(requireContext(), item.channel.item)
		}
		combine(channelRepository.channels, recentStore.channels) { channels, recent ->
			if (recentMode) {
				val byKey = channels.associateBy { RecentChannelsStore.key(it.id.toString()) }
				recent.mapNotNull { byKey[RecentChannelsStore.key(it.channelId)] }
			} else {
				channels.sortedWith(compareBy(ChannelGrouper.byNumber) { it.summary() })
			}.map(ChannelRowItem::Channel)
		}.onEach { adapter.setItems(it, null) }.launchIn(lifecycleScope)
		lifecycleScope.launch { channelRepository.get() }
	}

	companion object {
		private const val ARG_MODE = "mode"
		private const val MODE_RECENT = "recent"
		private const val MODE_ALL = "all"

		fun recent() = fragmentDestination<ChannelGridFragment> { putAll(bundleOf(ARG_MODE to MODE_RECENT)) }
		fun all() = fragmentDestination<ChannelGridFragment> { putAll(bundleOf(ARG_MODE to MODE_ALL)) }
	}
}
