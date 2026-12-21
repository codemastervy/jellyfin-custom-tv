package org.homemedia.tv.discovery

import android.content.Context
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.koin.core.context.GlobalContext
import timber.log.Timber

/**
 * Smart Search: puts a "Smart results" row above the normal search results, with what the sentence was understood as
 * ("Understood: Comedy · 1990–1999 · With Shah Rukh Khan"). The typed text still runs the normal search.
 */
object SmartSearchRow {
	@Volatile private var generation = 0

	/** Header text for the row. */
	fun header(understood: List<String>) = "Smart results · " + understood.joinToString(" · ")

	suspend fun show(context: Context, rows: MutableObjectAdapter<Row>, query: String) {
		val mine = ++generation
		runCatching {
			val koin = GlobalContext.get()
			val discovery = koin.get<DiscoveryClient>()
			if (!discovery.refresh().smartSearch || query.isBlank()) return
			val result = discovery.smartSearch(query) ?: return
			val ids = result.itemIds.mapNotNull(DiscoveryLogic::uuid)
			if (ids.isEmpty() || result.understood.isEmpty()) return
			val api = koin.get<ApiClient>()
			val items = withContext(Dispatchers.IO) {
				api.itemsApi.getItems(ids = ids, fields = ItemRepository.browseFields, enableUserData = true).content.items
			}.sortedBy { ids.indexOf(it.id) }
			if (mine != generation || items.isEmpty()) return
			val adapter = ItemRowAdapter(context, items, CardPresenter(), rows, QueryType.StaticItems)
			val row = ListRow(HeaderItem(header(result.understood)), adapter)
			adapter.setRow(row)
			adapter.Retrieve()
			rows.add(0, row)
		}.onFailure { Timber.w(it, "Smart Search") }
	}
}
