package org.homemedia.tv.discovery

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.toolbar.HomeMediaTopBar
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.koin.compose.koinInject
import timber.log.Timber

/** "Top rated": movies and shows sorted by IMDb, Rotten Tomatoes, TMDB or the user's own rating, with a minimum score. */
class RatedGridFragment : Fragment() {
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply { setContent { RatedScreen() } }

	companion object {
		const val SECTION = "toprated"
		private const val MAX_ITEMS = 300
		fun destination() = fragmentDestination<RatedGridFragment>()

		internal suspend fun load(discovery: DiscoveryClient, api: ApiClient, sort: String, min: Int, type: String?): List<BaseItemDto> {
			val ids = discovery.ratedIds(sort, min, type).take(MAX_ITEMS).mapNotNull(DiscoveryLogic::uuid)
			if (ids.isEmpty()) return emptyList()
			val items = withContext(Dispatchers.IO) {
				ids.chunked(100).flatMap { chunk -> api.itemsApi.getItems(ids = chunk, fields = ItemRepository.browseFields, enableUserData = true).content.items }
			}.associateBy { it.id }
			return ids.mapNotNull(items::get)
		}
	}
}

@Composable
private fun RatedScreen() {
	val discovery = koinInject<DiscoveryClient>()
	val api = koinInject<ApiClient>()
	val navigation = koinInject<NavigationRepository>()
	var features by remember { mutableStateOf<FeaturesInfo?>(null) }
	var sort by remember { mutableStateOf("") }
	var min by remember { mutableIntStateOf(0) }
	var type by remember { mutableStateOf<String?>(null) }
	var items by remember { mutableStateOf<List<BaseItemDto>?>(null) }
	LaunchedEffect(Unit) {
		val f = discovery.refresh()
		features = f
		sort = DiscoveryLogic.sorts(f).firstOrNull()?.first.orEmpty()
	}
	LaunchedEffect(sort, min, type) {
		if (sort.isEmpty()) return@LaunchedEffect
		items = null
		items = runCatching { RatedGridFragment.load(discovery, api, sort, min, type) }.onFailure { Timber.w(it, "Top rated") }.getOrDefault(emptyList())
	}
	val t = HomeMediaTheme.current
	Column(Modifier.fillMaxSize().background(HomeMediaTheme.c(t.bg1))) {
		HomeMediaTopBar(RatedGridFragment.SECTION)
		val f = features ?: return@Column
		val sorts = DiscoveryLogic.sorts(f)
		if (sorts.isEmpty()) {
			Text("Ratings are switched off on the server.", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(48.dp))
			return@Column
		}
		Row(Modifier.padding(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
			sorts.forEach { (key, label) -> Chip(label, key == sort) { sort = key } }
			Text("·", color = Color.White, fontSize = 18.sp)
			DiscoveryLogic.minScores.forEach { (value, label) -> Chip(label, value == min) { min = value } }
			Text("·", color = Color.White, fontSize = 18.sp)
			listOf(null to "All", "movie" to "Movies", "show" to "Shows").forEach { (value, label) -> Chip(label, value == type) { type = value } }
		}
		val list = items
		when {
			list == null -> Unit
			list.isEmpty() -> Text(
				if (sort == "my") "You haven't rated anything that matches yet." else "No ratings match yet. Ratings fill in overnight once the server has its keys.",
				color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(48.dp),
			)
			else -> LazyVerticalGrid(
				columns = GridCells.Adaptive(130.dp),
				contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
				horizontalArrangement = Arrangement.spacedBy(14.dp),
				verticalArrangement = Arrangement.spacedBy(14.dp),
				modifier = Modifier.fillMaxSize(),
			) {
				items(list, key = { it.id }) { item ->
					Poster(item, remember(item.id) { api.imageApi.getItemImageUrl(itemId = item.id, imageType = ImageType.PRIMARY, maxWidth = 300) }) {
						navigation.navigate(Destinations.itemDetails(item.id))
					}
				}
			}
		}
	}
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(50)
	Box(
		Modifier.clip(shape)
			.background(if (focused) Color.White else if (selected) Color(0x66FFFFFF) else Color(0x22FFFFFF))
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 14.dp, vertical = 6.dp),
	) { Text(label, color = if (focused) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1) }
}

@Composable
private fun Poster(item: BaseItemDto, url: String, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val t = HomeMediaTheme.current
	val shape = RoundedCornerShape(t.cardRadius.dp)
	Column(Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick).focusable(interactionSource = interaction)) {
		AsyncImage(
			model = url, contentDescription = item.name, contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(Color(0xFF202020))
				.border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape),
		)
		Text(item.name.orEmpty(), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
	}
}
