package org.homemedia.tv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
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

/**
 * Featured slideshow at the top of Home: 10 random movies/series that have a backdrop. Not added at all
 * when there is nothing to show or it is turned off. Advances every 8 s, pauses while focused.
 * Static gradient scrim only (no blur, no animated gradients).
 */
@Composable
fun FeaturedSlideshow(modifier: Modifier = Modifier) {
	val api = koinInject<ApiClient>()
	val layout = koinInject<LayoutRepository>()
	val enabled = remember { layout.effective.slideshowEnabled }
	var items by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
	LaunchedEffect(enabled) {
		if (!enabled) return@LaunchedEffect
		items = runCatching {
			withContext(Dispatchers.IO) {
				api.itemsApi.getItems(
					includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
					recursive = true,
					sortBy = listOf(ItemSortBy.RANDOM),
					limit = 10,
					imageTypes = listOf(ImageType.BACKDROP),
					fields = listOf(ItemFields.OVERVIEW),
					enableUserData = true,
				).content.items
			}
		}.onFailure { Timber.w(it, "Slideshow items") }.getOrDefault(emptyList())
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
	val backdrop = remember(item.id) {
		api.imageApi.getItemImageUrl(itemId = item.id, imageType = ImageType.BACKDROP, imageIndex = 0, maxWidth = 1280)
	}

	Box(
		modifier = modifier
			.fillMaxWidth()
			.height(250.dp)
			.padding(start = 48.dp, end = 48.dp, top = 6.dp, bottom = 8.dp)
			.clip(shape)
			.background(HomeMediaTheme.c(t.color("bg2")))
			.onFocusChanged { focused = it.hasFocus },
	) {
		AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
		Box(
			Modifier.fillMaxSize().background(
				Brush.horizontalGradient(0f to Color(0xE6000000), 0.55f to Color(0x80000000), 1f to Color.Transparent)
			)
		)
		Column(
			modifier = Modifier.fillMaxHeight().widthIn(max = 640.dp).padding(start = 28.dp, top = 22.dp, bottom = 18.dp),
			verticalArrangement = Arrangement.SpaceBetween,
		) {
			Column {
				Text(item.name.orEmpty(), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
				val meta = listOfNotNull(item.productionYear?.toString(), item.officialRating, item.genres?.take(2)?.joinToString(" · ")?.ifEmpty { null })
				if (meta.isNotEmpty()) Text(meta.joinToString("  ·  "), color = HomeMediaTheme.c(t.text2), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
				item.overview?.let {
					Text(it, color = HomeMediaTheme.c(t.text), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
				}
			}
			SlideshowButtons(item)
		}
		Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			items.indices.forEach { i ->
				Box(Modifier.size(7.dp).clip(CircleShape).background(if (i == index) Color.White else Color(0x66FFFFFF)))
			}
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
