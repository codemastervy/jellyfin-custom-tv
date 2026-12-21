package org.homemedia.tv.details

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.homemedia.tv.dvdmenu.DiscMenuFragment
import org.homemedia.tv.dvdmenu.DvdMenuClient
import org.homemedia.tv.home.LabelPills
import org.homemedia.tv.look.EffectiveLook
import org.homemedia.tv.look.NewLabel
import org.homemedia.tv.look.PosterLabels
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemdetail.FullDetailsFragment
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.UUID

/**
 * Spotlight and Quick Look detail screens for movies, series and episodes. Anything else (or a load failure) is handed
 * to upstream's Classic details. Uses the same actions as Classic: play/resume through PlaybackHelper, favourite and
 * watched through the Jellyfin API, the DVD Menus "Disc menu", local trailers, and "More" opens Classic.
 */
class SpotlightFragment : Fragment() {
	private val navigation by inject<NavigationRepository>()

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply {
			val id = UUID.fromString(requireArguments().getString(ARG_ITEM))
			val compact = requireArguments().getBoolean(ARG_COMPACT)
			setContent { Screen(id, compact) { navigation.navigate(classic(id), true) } }
		}

	companion object {
		private const val ARG_ITEM = "ItemId"
		private const val ARG_COMPACT = "compact"
		fun destination(itemId: UUID, compact: Boolean) = fragmentDestination<SpotlightFragment> {
			putAll(bundleOf(ARG_ITEM to itemId.toString(), ARG_COMPACT to compact))
		}
		fun classic(itemId: UUID) = fragmentDestination<FullDetailsFragment> { putString("ItemId", itemId.toString()) }
	}
}

@Composable
private fun Screen(id: UUID, compact: Boolean, toClassic: () -> Unit) {
	val api = koinInject<ApiClient>()
	val labelsRepo = koinInject<PosterLabels>()
	var item by remember { mutableStateOf<BaseItemDto?>(null) }
	var seasons by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
	var nextUp by remember { mutableStateOf<BaseItemDto?>(null) }
	var trailers by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
	var disc by remember { mutableStateOf(0) } // 0 none, 1 menu, 2 menu and Play opens it
	val dvd = koinInject<DvdMenuClient>()
	LaunchedEffect(id) {
		val loaded = runCatching { withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content } }
			.onFailure { Timber.w(it, "Spotlight item") }.getOrNull()
		if (loaded == null || !DetailStyles.supports(loaded.type)) { toClassic(); return@LaunchedEffect }
		item = loaded
		runCatching { labelsRepo.load(listOf(loaded.id)) }
		withContext(Dispatchers.IO) {
			if (loaded.type == BaseItemKind.SERIES) {
				seasons = runCatching { api.tvShowsApi.getSeasons(seriesId = loaded.id).content.items }.getOrDefault(emptyList())
				nextUp = runCatching { api.tvShowsApi.getNextUp(seriesId = loaded.id, limit = 1, fields = ItemRepository.browseFields).content.items.firstOrNull() }.getOrNull()
			}
			if ((loaded.localTrailerCount ?: 0) > 0) trailers = runCatching { api.userLibraryApi.getLocalTrailers(itemId = loaded.id).content }.getOrDefault(emptyList())
		}
		if (loaded.type == BaseItemKind.MOVIE || loaded.type == BaseItemKind.VIDEO) disc = runCatching { dvd.itemInfo(loaded.id.toString().replace("-", "")).let { i -> if (!i.hasMenu) 0 else if (i.defaultToMenu) 2 else 1 } }.getOrDefault(0)
	}
	val it = item ?: return Box(Modifier.fillMaxSize().background(Color.Black))
	val t = HomeMediaTheme.current
	val look = remember { EffectiveLook.current() }
	val tags = buildList {
		if (look.newLabels && NewLabel.isNew(it, look.settings)) add("NEW")
		addAll(labelsRepo.cached(it.id).orEmpty())
	}
	val backdropId = if (it.type == BaseItemKind.EPISODE) it.seriesId ?: it.id else it.id
	val backdrop = remember(backdropId) { api.imageApi.getItemImageUrl(itemId = backdropId, imageType = ImageType.BACKDROP, imageIndex = 0, maxWidth = 1920) }
	val logo = remember(backdropId) { if (it.imageTags?.containsKey(ImageType.LOGO) == true || it.type == BaseItemKind.EPISODE) api.imageApi.getItemImageUrl(itemId = backdropId, imageType = ImageType.LOGO, maxWidth = 600) else null }
	val poster = remember(it.id) { api.imageApi.getItemImageUrl(itemId = it.id, imageType = ImageType.PRIMARY, maxWidth = 500) }
	val meta = DetailStyles.metaLine(it)

	Box(Modifier.fillMaxSize().background(Color.Black)) {
		AsyncImage(model = backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
		Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF2000000), 0.6f to Color(0x99000000), 1f to Color(0x33000000))))
		Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xE6000000))))
		Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
			if (compact) {
				AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop,
					modifier = Modifier.fillMaxHeight(0.75f).aspectRatio(2f / 3f).clip(RoundedCornerShape(t.cardRadius.dp)).align(Alignment.CenterVertically))
			}
			Column(Modifier.widthIn(max = if (compact) 620.dp else 760.dp).fillMaxHeight(), verticalArrangement = if (compact) Arrangement.Center else Arrangement.Bottom) {
				LabelPills(tags)
				if (logo != null && !compact) {
					AsyncImage(model = logo, contentDescription = it.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
						modifier = Modifier.height(110.dp).widthIn(max = 480.dp))
				}
				val title = if (it.type == BaseItemKind.EPISODE) "${it.seriesName.orEmpty()} · ${it.name.orEmpty()}" else it.name.orEmpty()
				if (logo == null || compact) Text(title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				else if (it.type == BaseItemKind.EPISODE) Text(it.name.orEmpty(), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
				if (meta.isNotEmpty()) Text(meta, color = HomeMediaTheme.c(t.text2), fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
				org.homemedia.tv.discovery.ItemRatingChips(it.id, Modifier.padding(top = 8.dp))
				it.overview?.let { o -> Text(o, color = HomeMediaTheme.c(t.text), fontSize = 15.sp, maxLines = if (compact) 6 else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
				Spacer(Modifier.height(18.dp))
				Actions(it, nextUp, trailers.firstOrNull(), disc, toClassic)
				if (!compact && seasons.isNotEmpty()) Seasons(seasons)
			}
		}
	}
}

@Composable
private fun Actions(item: BaseItemDto, nextUp: BaseItemDto?, trailer: BaseItemDto?, disc: Int, toClassic: () -> Unit) {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val playback = koinInject<PlaybackHelper>()
	val navigation = koinInject<NavigationRepository>()
	val scope = rememberCoroutineScope()
	val t = HomeMediaTheme.current
	var favourite by remember { mutableStateOf(item.userData?.isFavorite == true) }
	var played by remember { mutableStateOf(item.userData?.played == true) }
	val focus = remember { FocusRequester() }
	val resumeTicks = item.userData?.playbackPositionTicks ?: 0
	Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
		val playLabel = when {
			item.type == BaseItemKind.SERIES && nextUp != null -> "▶  Play ${listOfNotNull(nextUp.parentIndexNumber?.let { "S$it" }, nextUp.indexNumber?.let { "E$it" }).joinToString("")}"
			resumeTicks > 0 -> "▶  Resume"
			else -> "▶  Play"
		}
		Pill(playLabel, HomeMediaTheme.c(t.color("playButtonBackground")), HomeMediaTheme.c(t.color("playButtonContent")), Modifier.focusRequester(focus)) {
			when {
				disc == 2 -> navigation.navigate(DiscMenuFragment.destination(item.id))
				item.type == BaseItemKind.SERIES && nextUp != null -> playback.retrieveAndPlay(listOf(nextUp.id), false, null, 0, context)
				item.type == BaseItemKind.SERIES -> playback.retrieveAndPlay(item.id, false, context)
				else -> playback.retrieveAndPlay(listOf(item.id), false, null, 0, context)
			}
		}
		if (resumeTicks > 0 && item.type != BaseItemKind.SERIES) Pill("From start") { playback.retrieveAndPlay(listOf(item.id), false, 0L, 0, context) }
		if (disc == 1) Pill("Disc menu") { navigation.navigate(DiscMenuFragment.destination(item.id)) }
		if (disc == 2) Pill("Play movie") { playback.retrieveAndPlay(listOf(item.id), false, null, 0, context) }
		if (trailer != null) Pill("Trailer") { playback.retrieveAndPlay(listOf(trailer.id), false, 0L, 0, context) }
		Pill(if (favourite) "♥ Favourite" else "♡ Favourite") {
			scope.launch {
				runCatching {
					withContext(Dispatchers.IO) { if (favourite) api.userLibraryApi.unmarkFavoriteItem(item.id) else api.userLibraryApi.markFavoriteItem(item.id) }
					favourite = !favourite
				}
			}
		}
		Pill(if (played) "✓ Watched" else "Mark watched") {
			scope.launch {
				runCatching {
					withContext(Dispatchers.IO) { if (played) api.playStateApi.markUnplayedItem(item.id) else api.playStateApi.markPlayedItem(item.id) }
					played = !played
				}
			}
		}
		org.homemedia.tv.discovery.RateButton(item.id)
		Pill("More…") { toClassic() }
	}
	LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun Seasons(seasons: List<BaseItemDto>) {
	val navigation = koinInject<NavigationRepository>()
	Text("Seasons", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 22.dp, bottom = 8.dp))
	LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
		items(seasons, key = { s -> s.id }) { s -> Pill(s.name.orEmpty()) { navigation.navigate(Destinations.itemDetails(s.id)) } }
	}
}

@Composable
private fun Pill(label: String, background: Color = Color(0x33FFFFFF), content: Color = Color.White, modifier: Modifier = Modifier, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(50)
	Box(
		modifier.clip(shape).background(if (focused) Color.White else background)
			.border(1.dp, if (focused) Color.Transparent else Color(0x40FFFFFF), shape)
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 20.dp, vertical = 10.dp),
	) { Text(label, color = if (focused) Color.Black else content, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}
