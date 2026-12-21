package org.homemedia.tv.family

import android.os.Bundle
import android.view.View
import androidx.core.os.bundleOf
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Row
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import org.homemedia.tv.discovery.DiscoveryLogic
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.browsing.EnhancedBrowseFragment
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.koin.android.ext.android.inject
import timber.log.Timber

/** A kids library in Kids Mode: only the titles within the age limit (the server filters them). */
class KidsLibraryFragment : EnhancedBrowseFragment() {
	private val api by inject<ApiClient>()

	override fun setupViews() {
		showViews = false
	}

	override fun addAdditionalRows(rowAdapter: MutableObjectAdapter<Row>) {
		val libraryId = arguments?.getString(ARG_LIBRARY) ?: return
		val presenter = CardPresenter()
		lifecycleScope.launch {
			runCatching {
				val rows = Family.plugin()?.get("Kids/Library/$libraryId", ListSerializer(KidsRowInfo.serializer())).orEmpty()
				for (row in rows) {
					val ids = row.itemIds.mapNotNull(DiscoveryLogic::uuid)
					val items = withContext(Dispatchers.IO) {
						ids.chunked(100).flatMap { chunk ->
							api.itemsApi.getItems(ids = chunk, fields = ItemRepository.browseFields, enableUserData = true).content.items
						}
					}.sortedBy { ids.indexOf(it.id) }
					// MutableObjectAdapter: upstream's click handler casts the row adapter to it
					val adapter = MutableObjectAdapter<Any>(presenter)
					items.forEach { adapter.add(BaseItemDtoBaseRowItem(it)) }
					if (adapter.size() > 0) rowAdapter.add(ListRow(HeaderItem(row.title), adapter))
				}
			}.onFailure { Timber.w(it, "Kids library") }
		}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		mTitle.text = arguments?.getString(ARG_NAME).orEmpty()
	}

	companion object {
		private const val ARG_LIBRARY = "homemedia_kids_library"
		private const val ARG_NAME = "homemedia_kids_name"

		fun destination(libraryId: String, name: String) =
			fragmentDestination<KidsLibraryFragment> { putAll(bundleOf(ARG_LIBRARY to libraryId.replace("-", ""), ARG_NAME to name)) }
	}
}
