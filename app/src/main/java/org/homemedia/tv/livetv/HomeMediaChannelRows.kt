package org.homemedia.tv.livetv

import android.content.Context
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import androidx.lifecycle.LifecycleCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.homemedia.tv.core.LayoutRepository
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** Which HomeMedia rows a screen shows. */
enum class ChannelRowsMode { Home, LiveTv }

/** A ListRow owned by [HomeMediaChannelRows], so the rows can be found and replaced. */
class HomeMediaListRow(val key: String, header: HeaderItem, adapter: ArrayObjectAdapter) : ListRow(header, adapter)

/** Pure: which rows to build from channels, recents and countries. Tested in HomeMediaRowPlanTests. */
object ChannelRowPlanner {
	const val RECENT_SHOWN = 10
	fun isCountryKey(key: String) = key.startsWith("country:")

	data class PlannedRow(val key: String, val title: String, val items: List<ChannelRowItem>)

	fun plan(
		channels: List<LiveChannel>,
		recentIds: List<String>,
		resolver: CountryResolver,
		settings: org.homemedia.tv.core.EffectiveSettings,
		mode: ChannelRowsMode,
		recentTitle: String,
		favouritesTitle: String,
	): List<PlannedRow> {
		if (channels.isEmpty()) return emptyList()
		val byKey = channels.associateBy { RecentChannelsStore.key(it.id.toString()) }
		val rows = mutableListOf<PlannedRow>()
		val layout = settings.layout
		fun rowEnabled(id: String) = mode == ChannelRowsMode.LiveTv || layout.homeRows.firstOrNull { it.id == id }?.enabled ?: true

		if (rowEnabled("recentChannels")) {
			val recent = recentIds.mapNotNull { byKey[RecentChannelsStore.key(it)] }
			if (recent.isNotEmpty()) {
				val items = recent.take(RECENT_SHOWN).map<LiveChannel, ChannelRowItem>(ChannelRowItem::Channel).toMutableList()
				if (recent.size > RECENT_SHOWN) items += ChannelRowItem.SeeAll(recentTitle, recent.size)
				rows += PlannedRow("recent", recentTitle, items)
			}
		}
		if (rowEnabled("favouriteChannels")) {
			val favs = channels.filter { it.isFavorite }.sortedWith(compareBy(ChannelGrouper.byNumber) { it.summary() })
			if (favs.isNotEmpty()) rows += PlannedRow("favourites", "★ $favouritesTitle", favs.map(ChannelRowItem::Channel))
		}
		val showCountries = when (mode) {
			ChannelRowsMode.LiveTv -> true
			ChannelRowsMode.Home -> settings.showCountryRowsOnHome && rowEnabled("countryRows")
		}
		if (showCountries) {
			val summaries = channels.map { it.summary() }
			val groups = ChannelGrouper.group(summaries, resolver, layout.countries, layout.maxChannelsPerRow)
			for (g in groups) {
				val items = g.channels.mapNotNull { byKey[RecentChannelsStore.key(it.id)] }.map(ChannelRowItem::Channel)
				val title = listOfNotNull(g.flag?.takeIf { it.isNotBlank() }, g.title).joinToString("  ") + "  ·  ${g.totalCount}"
				rows += PlannedRow("country:${g.country}", title, items)
			}
		}
		return rows
	}
}

/**
 * Adds the HomeMedia channel rows (recent, favourites, countries) to a Leanback rows adapter and keeps
 * them current. Rows are inserted at [insertAt] (or appended), in planner order.
 */
class HomeMediaChannelRows(
	private val context: Context,
	private val scope: LifecycleCoroutineScope,
	private val mode: ChannelRowsMode,
	private val include: (key: String) -> Boolean = { true },
) : KoinComponent {
	private val channelRepository by inject<ChannelRepository>()
	private val countryRepository by inject<CountryRepository>()
	private val recentStore by inject<RecentChannelsStore>()
	private val layoutRepository by inject<LayoutRepository>()
	private val actions by inject<ChannelActions>()
	private val navigationRepository by inject<NavigationRepository>()

	private var job: Job? = null
	private val presenter = ChannelCardPresenter { item ->
		when (item) {
			is ChannelRowItem.Channel -> actions.showMenu(context, item.channel)
			is ChannelRowItem.SeeAll -> Unit
		}
	}

	fun attach(
		rowsAdapter: MutableObjectAdapter<Row>,
		onFirstRows: (() -> Unit)? = null,
		// last, so a trailing lambda is the insert position
		insertAt: () -> Int = { rowsAdapter.size() },
	) {
		var first = true
		job?.cancel()
		job = combine(channelRepository.channels, recentStore.channels, layoutRepository.layout) { channels, _, _ -> channels }
			.onEach { channels ->
				val resolver = countryRepository.resolver()
				val planned = ChannelRowPlanner.plan(
					channels = channels,
					recentIds = recentStore.ids(),
					resolver = resolver,
					settings = layoutRepository.effective,
					mode = mode,
					recentTitle = context.getString(R.string.homemedia_recent_channels),
					favouritesTitle = context.getString(R.string.homemedia_favourite_channels),
				)
				val mine = planned.filter { include(it.key) }
				apply(rowsAdapter, mine, insertAt())
				if (first && mine.isNotEmpty()) {
					first = false
					onFirstRows?.invoke()
				}
			}
			.launchIn(scope)
		refresh()
	}

	fun refresh(force: Boolean = false) {
		scope.launch { channelRepository.get(force) }
	}

	fun detach() {
		job?.cancel()
	}

	/** Click handler for cards in these rows; returns true if handled. */
	fun onItemClicked(item: Any?): Boolean = when (item) {
		is ChannelRowItem.Channel -> {
			actions.play(context, item.channel.item)
			true
		}

		is ChannelRowItem.SeeAll -> {
			navigationRepository.navigate(ChannelGridFragment.recent())
			true
		}

		else -> false
	}

	private fun apply(rowsAdapter: MutableObjectAdapter<Row>, planned: List<ChannelRowPlanner.PlannedRow>, insertAt: Int) {
		val existing = (0 until rowsAdapter.size()).mapNotNull { rowsAdapter.get(it) as? HomeMediaListRow }.filter { include(it.key) }
		val existingByKey = existing.associateBy { it.key }
		val wanted = planned.map { it.key }.toSet()

		// Remove rows that are gone
		existing.filter { it.key !in wanted }.forEach { rowsAdapter.remove(it) }

		// Update in place or insert
		var position = existing.firstOrNull { it.key in wanted }?.let { rowsAdapter.indexOf(it) } ?: insertAt.coerceAtMost(rowsAdapter.size())
		for (row in planned) {
			val current = existingByKey[row.key]
			if (current != null) {
				val adapter = current.adapter as ArrayObjectAdapter
				adapter.setItems(row.items, null)
				current.headerItem = HeaderItem(row.title)
				val idx = rowsAdapter.indexOf(current)
				if (idx >= 0) {
					rowsAdapter.set(idx, current)
					position = idx + 1
				}
			} else {
				val adapter = ArrayObjectAdapter(presenter).apply { setItems(row.items, null) }
				rowsAdapter.add(position.coerceAtMost(rowsAdapter.size()), HomeMediaListRow(row.key, HeaderItem(row.title), adapter))
				position++
			}
		}
	}
}
