package org.homemedia.tv.family

import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import org.homemedia.tv.discovery.DiscoveryLogic
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** Kids Mode's Home: Continue watching, Favourites and the latest in each kids library, all within the age limit. */
object KidsHome {
	/** Upstream hook (HomeRowsFragment): adds the Kids Mode rows in place of the normal ones. */
	fun attach(scope: CoroutineScope, adapter: MutableObjectAdapter<Row>, presenter: Presenter) {
		scope.launch {
			runCatching {
				val koin = GlobalContext.get()
				val rows = Family.plugin()?.get("Kids/Rows", ListSerializer(KidsRowInfo.serializer())).orEmpty()
				val api = koin.get<ApiClient>()
				for (row in rows) {
					val ids = row.itemIds.mapNotNull(DiscoveryLogic::uuid)
					if (ids.isEmpty() || row.title.isBlank()) continue
					val items = withContext(Dispatchers.IO) {
						api.itemsApi.getItems(ids = ids, fields = ItemRepository.browseFields, enableUserData = true).content.items
					}.sortedBy { ids.indexOf(it.id) }
					// MutableObjectAdapter: upstream's click handler casts the row adapter to it
					val rowAdapter = MutableObjectAdapter<Any>(presenter)
					items.forEach { rowAdapter.add(BaseItemDtoBaseRowItem(it)) }
					adapter.add(ListRow(HeaderItem(row.title), rowAdapter))
				}
			}.onFailure { Timber.w(it, "Kids Mode rows") }
		}
	}

	/** Pure: which top-bar library pills Kids Mode keeps (only the kids libraries; none when none are chosen). */
	fun keepLibrary(id: String, kids: FamilySettings): Boolean {
		val n = id.replace("-", "").lowercase()
		return kids.kidsLibraries.any { it.replace("-", "").lowercase() == n }
	}
}
