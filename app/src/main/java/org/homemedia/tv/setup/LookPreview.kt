package org.homemedia.tv.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.homemedia.tv.details.DetailStyle
import org.homemedia.tv.home.LabelPills
import org.homemedia.tv.look.MediaBarLayout
import org.homemedia.tv.look.RowStyle
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.compose.koinInject

/** What the preview shows. */
data class PreviewChoice(val layout: MediaBarLayout, val rowStyle: RowStyle, val detail: DetailStyle, val oled: Boolean, val labels: Boolean, val showDetail: Boolean = false)

/** A few random items from the user's own library, for previews. */
@Composable
fun rememberPreviewItems(): List<BaseItemDto> {
	val api = koinInject<ApiClient>()
	var items by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
	LaunchedEffect(Unit) {
		items = runCatching {
			withContext(Dispatchers.IO) {
				api.itemsApi.getItems(includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), recursive = true,
					sortBy = listOf(ItemSortBy.RANDOM), imageTypes = listOf(ImageType.BACKDROP), limit = 6).content.items
			}
		}.getOrDefault(emptyList())
	}
	return items
}

/** Scaled-down Home (or details) mock with the user's own artwork, redrawn live as the choices change. */
@Composable
fun LookPreview(choice: PreviewChoice, items: List<BaseItemDto>, modifier: Modifier = Modifier) {
	val api = koinInject<ApiClient>()
	val t = HomeMediaTheme.current
	val hero = items.firstOrNull()
	fun backdrop(i: BaseItemDto) = api.imageApi.getItemImageUrl(itemId = i.id, imageType = ImageType.BACKDROP, maxWidth = 640)
	fun poster(i: BaseItemDto) = api.imageApi.getItemImageUrl(itemId = i.id, imageType = ImageType.PRIMARY, maxWidth = 200)
	val page = if (choice.oled) Color.Black else HomeMediaTheme.c(t.color("bg1"))
	val shape = RoundedCornerShape(8.dp)
	Box(modifier.aspectRatio(16f / 9f).clip(shape).background(page)) {
		if (hero == null) { Text("Loading your library…", color = Color.White, modifier = Modifier.align(Alignment.Center)); return@Box }
		if (choice.showDetail) {
			AsyncImage(model = backdrop(hero), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
			Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF2000000), 1f to Color(0x33000000))))
			Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
				when (choice.detail) {
					DetailStyle.Classic -> {
						AsyncImage(model = poster(hero), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxHeight(0.7f).aspectRatio(2f / 3f).clip(shape))
						Column { Text(hero.name.orEmpty(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold); Text("Classic details", color = Color(0xB3FFFFFF), fontSize = 10.sp) }
					}
					DetailStyle.Spotlight -> Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
						Text(hero.name.orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
						Text("Spotlight: full-screen artwork", color = Color(0xB3FFFFFF), fontSize = 10.sp)
					}
					DetailStyle.QuickLook -> {
						AsyncImage(model = poster(hero), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxHeight(0.8f).aspectRatio(2f / 3f).clip(shape))
						Column { Text(hero.name.orEmpty(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold); Text("Quick Look: poster and the essentials", color = Color(0xB3FFFFFF), fontSize = 10.sp) }
					}
				}
			}
			return@Box
		}
		Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
			val barHeight = when (choice.layout) { MediaBarLayout.FullBleed -> 0.5f; MediaBarLayout.Card -> 0.5f; MediaBarLayout.Minimal -> 0.25f }
			Box(Modifier.fillMaxWidth().fillMaxHeight(barHeight)) {
				when (choice.layout) {
					MediaBarLayout.Card -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						AsyncImage(model = backdrop(hero), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxHeight().aspectRatio(16f / 9f).clip(shape))
						Column { if (choice.labels) LabelPills(listOf("NEW", "4K")); Text(hero.name.orEmpty(), color = HomeMediaTheme.c(t.color("title")), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
					}
					else -> Box(Modifier.fillMaxSize().clip(shape)) {
						AsyncImage(model = backdrop(hero), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
						Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE6000000), 1f to Color.Transparent)))
						Column(Modifier.padding(10.dp).align(Alignment.CenterStart)) {
							if (choice.labels) LabelPills(listOf("NEW", "4K"))
							Text(hero.name.orEmpty(), color = Color.White, fontSize = if (choice.layout == MediaBarLayout.Minimal) 11.sp else 14.sp, fontWeight = FontWeight.Bold)
						}
					}
				}
			}
			Text("Continue watching", color = Color.White, fontSize = 10.sp)
			Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				items.drop(1).take(5).forEachIndexed { index, i ->
					when (choice.rowStyle) {
						RowStyle.Classic -> AsyncImage(model = poster(i), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.height(64.dp).aspectRatio(2f / 3f).clip(shape))
						RowStyle.Modern -> AsyncImage(model = backdrop(i), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.height(44.dp).aspectRatio(16f / 9f).clip(shape))
						RowStyle.Carousel -> AsyncImage(model = poster(i), contentDescription = null, contentScale = ContentScale.Crop,
							modifier = Modifier.height(if (index == 0) 84.dp else 64.dp).aspectRatio(2f / 3f).clip(shape))
					}
				}
			}
		}
	}
}
