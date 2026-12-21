package org.homemedia.tv.discovery

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.ClassPresenterSelector
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** A chart card for a title that isn't in the library. */
data class GhostCard(val ghost: GhostTitle, val imageBase: String?)

/** A Home row owned by the chart rows (so a reload can find and replace it). */
class ChartListRow(val key: String, header: HeaderItem, adapter: MutableObjectAdapter<Any>) : ListRow(header, adapter)

/**
 * Chart rows on Home (TMDB trending/popular, IMDb Top) and, when Seerr is set up, its discover rows. Owned titles use
 * the normal cards; titles that aren't in the library get a dimmed card that opens [GhostDetailsFragment].
 */
object ChartHomeRows {
	private val seerrKinds = listOf("trending", "upcoming-movies", "upcoming-shows")

	fun attach(scope: CoroutineScope, adapter: MutableObjectAdapter<Row>, cardPresenter: Presenter) {
		scope.launch {
			runCatching {
				val koin = GlobalContext.get()
				val discovery = koin.get<DiscoveryClient>()
				val api = koin.get<ApiClient>()
				val features = discovery.refresh()
				val rows = buildList {
					features.charts.forEach { id -> discovery.chart(id)?.let { add(it) } }
					if (features.seerr) seerrKinds.forEach { kind -> discovery.seerrRow(kind)?.let { add(it) } }
				}
				for (row in rows) {
					if (row.entries.isEmpty()) continue
					val ids = row.entries.mapNotNull { DiscoveryLogic.uuid(it.itemId) }
					val owned = if (ids.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
						api.itemsApi.getItems(ids = ids, fields = ItemRepository.browseFields, enableUserData = true).content.items
					}.associateBy { it.id }
					val selector = ClassPresenterSelector()
						.addClassPresenter(BaseItemDtoBaseRowItem::class.java, cardPresenter)
						.addClassPresenter(GhostCard::class.java, GhostCardPresenter())
					// MutableObjectAdapter: upstream's click handler casts the row adapter to it
					val rowAdapter = MutableObjectAdapter<Any>(selector)
					row.entries.forEach { e ->
						val item = DiscoveryLogic.uuid(e.itemId)?.let(owned::get)
						when {
							item != null -> rowAdapter.add(BaseItemDtoBaseRowItem(item))
							e.ghost != null -> rowAdapter.add(GhostCard(e.ghost, api.baseUrl))
						}
					}
					if (rowAdapter.size() == 0) continue
					val existing = (0 until adapter.size()).mapNotNull { adapter.get(it) as? ChartListRow }.firstOrNull { it.key == row.id }
					if (existing != null) adapter.remove(existing)
					adapter.add(ChartListRow(row.id, HeaderItem(row.title), rowAdapter))
				}
			}.onFailure { Timber.w(it, "Chart rows") }
		}
	}

	/** Click handler for Home rows; true when it was a chart ghost card. */
	fun onItemClicked(item: Any?): Boolean {
		val card = item as? GhostCard ?: return false
		val id = card.ghost.tmdbId ?: return true
		GlobalContext.get().get<NavigationRepository>().navigate(GhostDetailsFragment.destination(card.ghost.kind, id))
		return true
	}
}

/** Leanback presenter for [GhostCard] (ComposeView, like upstream CardPresenter). */
class GhostCardPresenter : Presenter() {
	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true
			if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
		}
		return Holder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) = (viewHolder as Holder).bind(item as? GhostCard)

	override fun onUnbindViewHolder(viewHolder: ViewHolder) = (viewHolder as Holder).bind(null)

	private class Holder(view: ComposeView) : ViewHolder(view) {
		private val card = MutableStateFlow<GhostCard?>(null)
		private val focused = MutableStateFlow(false)

		init {
			view.setContent {
				val current by card.collectAsState()
				val isFocused by focused.collectAsState()
				GhostCardContent(current, isFocused)
			}
			view.onFocusChangeListener = android.view.View.OnFocusChangeListener { _, has -> focused.value = has }
		}

		fun bind(value: GhostCard?) {
			card.value = value
			focused.value = view.isFocused
		}
	}
}

@Composable
private fun GhostCardContent(card: GhostCard?, focused: Boolean) {
	val t = HomeMediaTheme.current
	val shape = RoundedCornerShape(t.cardRadius.dp)
	Column(Modifier.size(width = 132.dp, height = 236.dp).padding(4.dp)) {
		Box(
			Modifier.size(width = 124.dp, height = 186.dp).clip(shape).background(Color(0xFF202020))
				.border(if (focused) 3.dp else 1.dp, if (focused) Color.White else Color(0x33FFFFFF), shape),
		) {
			if (card != null) {
				AsyncImage(
					model = DiscoveryLogic.imageUrl(card.imageBase, card.ghost.posterUrl),
					contentDescription = card.ghost.title,
					contentScale = ContentScale.Crop,
					modifier = Modifier.fillMaxSize().alpha(if (focused) 0.9f else 0.55f),
				)
				Box(
					Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(vertical = 4.dp),
					contentAlignment = Alignment.Center,
				) { Text("Not in library", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
			}
		}
		Text(
			card?.ghost?.let { g -> g.title + (g.year?.let { " ($it)" } ?: "") }.orEmpty(),
			color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 4.dp),
		)
	}
}
