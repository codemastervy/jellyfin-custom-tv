package org.homemedia.tv.look

import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.homemedia.tv.plugin.PluginClient
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.util.UUID

/** GET /HomeMediaTv/Seasonal */
@Serializable
data class SeasonalRowInfo(val key: String = "", val title: String = "", val itemIds: List<String> = emptyList())

/** The seasonal Home row (Christmas, Halloween, Diwali…), built by the plugin from this user's library. */
object SeasonalHomeRow {
	/** Where the row goes: after the first two upstream rows (Continue watching, Next up), or at the end. */
	fun insertIndex(size: Int) = minOf(2, size)

	fun attach(scope: CoroutineScope, adapter: MutableObjectAdapter<Row>, presenter: Presenter) {
		if (!EffectiveLook.current().seasonalRow) return
		scope.launch {
			runCatching {
				val koin = GlobalContext.get()
				val info = koin.get<PluginClient>().get("Seasonal", SeasonalRowInfo.serializer()) ?: return@launch
				val ids = info.itemIds.mapNotNull { runCatching { UUID.fromString(it.replace(Regex("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})"), "$1-$2-$3-$4-$5")) }.getOrNull() }
				if (info.title.isBlank() || ids.isEmpty()) return@launch
				val items = withContext(Dispatchers.IO) {
					koin.get<ApiClient>().itemsApi.getItems(ids = ids, fields = ItemRepository.browseFields, enableUserData = true).content.items
				}.sortedBy { ids.indexOf(it.id) }
				// MutableObjectAdapter: upstream's click handler casts the row adapter to it
				val rowAdapter = MutableObjectAdapter<Any>(presenter)
				items.forEach { rowAdapter.add(BaseItemDtoBaseRowItem(it)) }
				adapter.add(insertIndex(adapter.size()), ListRow(HeaderItem(info.title), rowAdapter))
			}.onFailure { Timber.w(it, "Seasonal row") }
		}
	}
}
