package org.homemedia.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.look.EffectiveLook
import org.homemedia.tv.look.LookSettings
import org.homemedia.tv.look.MediaBarLayout
import org.homemedia.tv.look.MediaBarSource
import org.homemedia.tv.look.NewLabel
import org.homemedia.tv.look.PosterLabels
import org.jellyfin.sdk.model.api.SortOrder
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.compose.koinInject
import timber.log.Timber

/** Pure slideshow rules (unit-tested). */
object SlideshowState {
	const val ADVANCE_MS = 8_000L
	fun visible(itemCount: Int, enabled: Boolean) = enabled && itemCount > 0
	fun next(index: Int, count: Int, focused: Boolean): Int = if (focused || count <= 1) index.coerceAtMost((count - 1).coerceAtLeast(0)) else (index + 1) % count
}

/** Which items the media bar shows, per source. Pure; unit-tested. */
object MediaBarQuery {
	data class Query(val sortBy: List<ItemSortBy>, val descending: Boolean, val types: List<BaseItemKind>, val favouritesOnly: Boolean, val minDateCreatedDaysAgo: Int?)

	fun of(source: MediaBarSource, s: LookSettings): Query = when (source) {
		MediaBarSource.Random -> Query(listOf(ItemSortBy.RANDOM), false, listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), false, null)
		MediaBarSource.NewReleases -> Query(listOf(ItemSortBy.DATE_CREATED), true, listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE),
			false, maxOf(s.newMovieDays, s.newEpisodeDays))
		MediaBarSource.RecentlyAdded -> Query(listOf(ItemSortBy.DATE_CREATED), true, listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), false, null)
		MediaBarSource.Favourites -> Query(listOf(ItemSortBy.RANDOM), false, listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), true, null)
	}
}

/**
 * Featured media bar at the top of Home: Full-bleed, Card or Minimal layout; Random, New Releases, Recently added or
 * Favourites. Not added at all when there is nothing to show or it is turned off. Advances every 8 s, pauses while
 * focused. Static gradient scrim only (no blur, no animated gradients).
 */
@Composable
fun FeaturedSlideshow(modifier: Modifier = Modifier) {
	val api = koinInject<ApiClient>()
	val layout = koinInject<LayoutRepository>()
	val labels = koinInject<PosterLabels>()
	val look = remember { EffectiveLook.current() }
	val enabled = remember { layout.effective.slideshowEnabled && look.mediaBar }
	var items by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
	LaunchedEffect(enabled) {
		if (!enabled) return@LaunchedEffect
		val q = MediaBarQuery.of(look.source, look.settings)
		items = runCatching {
			withContext(Dispatchers.IO) {
				api.itemsApi.getItems(
					includeItemTypes = q.types,
					recursive = true,
					sortBy = q.sortBy,
					sortOrder = if (q.descending) listOf(SortOrder.DESCENDING) else null,
					isFavorite = if (q.favouritesOnly) true else null,
					limit = if (q.minDateCreatedDaysAgo != null) 30 else 10,
					imageTypes = if (q.types.contains(BaseItemKind.EPISODE)) null else listOf(ImageType.BACKDROP),
					fields = listOf(ItemFields.OVERVIEW, ItemFields.DATE_CREATED),
					enableUserData = true,
				).content.items
					.let { list -> if (q.minDateCreatedDaysAgo != null) list.filter { NewLabel.isNew(it, look.settings) }.take(10) else list }
			}.also { runCatching { labels.load(it.map { i -> i.id }) } }
		}.onFailure { Timber.w(it, "Media bar items") }.getOrDefault(emptyList())
	}
	if (!SlideshowState.visible(items.size, enabled)) return

	var index by remember { mutableIntStateOf(0) }
	var focused by remember { mutableStateOf(false) }
	LaunchedEffect(items, focused) {
		while (true) {
			delay(SlideshowState.ADVANCE_MS)
			index = SlideshowState.next(index, items.size, focused)
		}
	}
	val item = items[index.coerceIn(0, items.lastIndex)]
	val t = HomeMediaTheme.current
	val shape = RoundedCornerShape(t.cardRadius.dp)
	// episodes use their series' backdrop
	val backdrop = remember(item.id) {
		val (id, type) = if (item.type == BaseItemKind.EPISODE && item.seriesId != null) item.seriesId!! to ImageType.BACKDROP else item.id to ImageType.BACKDROP
		api.imageApi.getItemImageUrl(itemId = id, imageType = type, imageIndex = 0, maxWidth = 1280)
	}
	val tags = buildList {
		if (look.newLabels && NewLabel.isNew(item, look.settings)) add("NEW")
		addAll(labels.cached(item.id).orEmpty())
	}
	val title = if (item.type == BaseItemKind.EPISODE) item.seriesName ?: item.name.orEmpty() else item.name.orEmpty()
	val meta = listOfNotNull(
		if (item.type == BaseItemKind.EPISODE) listOfNotNull(item.parentIndexNumber?.let { "S$it" }, item.indexNumber?.let { "E$it" }).joinToString("").ifEmpty { null }?.let { "$it · ${item.name}" } else null,
		item.productionYear?.toString(), item.officialRating, item.genres?.take(2)?.joinToString(" · ")?.ifEmpty { null },
	)
	val dots: @Composable (Modifier) -> Unit = { m ->
		Row(m.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			items.indices.forEach { i -> Box(Modifier.size(7.dp).clip(CircleShape).background(if (i == index) Color.White else Color(0x66FFFFFF))) }
		}
	}

	when (look.layout) {
		MediaBarLayout.FullBleed -> Box(
			modifier = modifier.fillMaxWidth().height(250.dp).padding(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 8.dp)
				.clip(shape).background(HomeMediaTheme.c(t.color("bg2"))).onFocusChanged { focused = it.hasFocus },
		) {
			AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
			org.homemedia.tv.look.TrailerPreview(item, focused)
			Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE6000000), 0.55f to Color(0x80000000), 1f to Color.Transparent)))
			Column(
				modifier = Modifier.fillMaxHeight().widthIn(max = 640.dp).padding(start = 28.dp, top = 22.dp, bottom = 18.dp),
				verticalArrangement = Arrangement.SpaceBetween,
			) {
				Column {
					LabelPills(tags)
					Text(title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
					if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = HomeMediaTheme.c(t.text2), fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
					item.overview?.let { Text(it, color = HomeMediaTheme.c(t.text), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp)) }
				}
				SlideshowButtons(item)
			}
			dots(Modifier.align(Alignment.BottomEnd))
		}

		MediaBarLayout.Card -> Row(
			modifier = modifier.fillMaxWidth().height(250.dp).padding(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 8.dp).onFocusChanged { focused = it.hasFocus },
			horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically,
		) {
			Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(shape).background(HomeMediaTheme.c(t.color("bg2")))) {
				AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
				org.homemedia.tv.look.TrailerPreview(item, focused)
				dots(Modifier.align(Alignment.BottomCenter))
			}
			Column(Modifier.fillMaxHeight().padding(vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
				Column {
					LabelPills(tags)
					Text(title, color = HomeMediaTheme.c(t.color("title")), fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
					if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = HomeMediaTheme.c(t.text2), fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
					item.overview?.let { Text(it, color = HomeMediaTheme.c(t.text), fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp)) }
				}
				SlideshowButtons(item)
			}
		}

		MediaBarLayout.Minimal -> Box(
			modifier = modifier.fillMaxWidth().height(120.dp).padding(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 8.dp)
				.clip(shape).background(HomeMediaTheme.c(t.color("bg2"))).onFocusChanged { focused = it.hasFocus },
		) {
			AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
			Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF0000000), 0.7f to Color(0x99000000), 1f to Color(0x40000000))))
			Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
				Column(Modifier.weight(1f)) {
					Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
						Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
						LabelPills(tags)
					}
					if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = HomeMediaTheme.c(t.text2), fontSize = 13.sp, maxLines = 1)
				}
				SlideshowButtons(item)
			}
		}
	}
}

/** Small label pills (NEW, 4K, DV, HDR, Atmos). NEW uses the accent colour. */
@Composable
fun LabelPills(tags: List<String>, modifier: Modifier = Modifier) {
	if (tags.isEmpty()) return
	val t = HomeMediaTheme.current
	Row(modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
		tags.take(4).forEach { tag ->
			val isNew = tag == "NEW"
			Box(
				Modifier.clip(RoundedCornerShape(4.dp))
					.background(if (isNew) HomeMediaTheme.c(t.color("accent")) else Color(0x33FFFFFF))
					.border(1.dp, if (isNew) Color.Transparent else Color(0x66FFFFFF), RoundedCornerShape(4.dp))
					.padding(horizontal = 6.dp, vertical = 1.dp),
			) { Text(tag, color = if (isNew) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
		}
	}
}

@Composable
private fun SlideshowButtons(item: BaseItemDto) {
	val context = LocalContext.current
	val playbackHelper = koinInject<PlaybackHelper>()
	val navigation = koinInject<NavigationRepository>()
	val t = HomeMediaTheme.current
	Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		SlideButton("▶  Play", HomeMediaTheme.c(t.color("playButtonBackground")), HomeMediaTheme.c(t.color("playButtonContent"))) {
			playbackHelper.retrieveAndPlay(item.id, false, context)
		}
		SlideButton("More info", Color(0x33FFFFFF), Color.White) {
			navigation.navigate(Destinations.itemDetails(item.id))
		}
	}
}

@Composable
private fun SlideButton(label: String, background: Color, content: Color, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(50)
	Box(
		Modifier
			.clip(shape)
			.background(if (focused) Color.White else background)
			.border(1.dp, if (focused) Color.Transparent else Color(0x40FFFFFF), shape)
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 22.dp, vertical = 9.dp),
	) {
		Text(label, color = if (focused) Color.Black else content, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
	}
}
