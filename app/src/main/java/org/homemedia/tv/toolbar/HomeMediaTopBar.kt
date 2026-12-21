package org.homemedia.tv.toolbar

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.filterNotNull
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.theme.css.CssImage
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarClock
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel
import java.io.File

/** Which section the top bar highlights. */
object TopBarSection {
	const val HOME = "home"
	const val SEARCH = "search"
	const val FAVORITES = "favorites"
	const val LIVE_TV = "livetv"
}

/**
 * Pills for the top bar: Favorites, Live TV (if the user has it), Top rated and Calendar (when the server has them on),
 * then one per library in server order.
 */
fun topBarPills(
	views: Collection<BaseItemDto>,
	favoritesLabel: String,
	liveTvLabel: String,
	features: org.homemedia.tv.discovery.FeaturesInfo = org.homemedia.tv.discovery.FeaturesInfo(),
	kids: org.homemedia.tv.family.FamilySettings? = null,
): List<PillItem> = buildList {
	// Kids Mode: Favourites are a row on the Kids Mode Home instead (within the age limit)
	if (kids == null) add(PillItem(TopBarSection.FAVORITES, favoritesLabel))
	if (views.any { it.collectionType == CollectionType.LIVETV } && kids?.kidsHideLiveTv != true) add(PillItem(TopBarSection.LIVE_TV, liveTvLabel))
	// Kids Mode: no Top rated or Calendar, and only the kids libraries
	if (kids == null && (features.ratings || features.personalRatings)) add(PillItem(org.homemedia.tv.discovery.RatedGridFragment.SECTION, "Top rated"))
	if (kids == null && features.calendar) add(PillItem(org.homemedia.tv.discovery.CalendarFragment.SECTION, "Calendar"))
	for (view in views) {
		if (view.collectionType == CollectionType.LIVETV) continue
		if (kids != null && !org.homemedia.tv.family.KidsHome.keepLibrary(view.id.toString(), kids)) continue
		add(PillItem(view.id.toString(), view.name.orEmpty()))
	}
}

/**
 * Web-style top bar: wordmark | pill tabs | search, settings, avatar, clock.
 * Replaces the upstream MainToolbar while the HomeMedia theme is active.
 */
@Composable
fun HomeMediaTopBar(selected: String) {
	val context = LocalContext.current
	val activity = LocalActivity.current
	val navigationRepository = koinInject<NavigationRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val userRepository = koinInject<UserRepository>()
	val sessionRepository = koinInject<SessionRepository>()
	val mediaManager = koinInject<MediaManager>()
	val api = koinInject<ApiClient>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()

	val views by remember { userViewsRepository.views }.collectAsState(emptyList())
	val currentUser by remember { userRepository.currentUser.filterNotNull() }.collectAsState(null)
	val userImage = remember(currentUser) { currentUser?.primaryImage?.getUrl(api) }
	val discovery = koinInject<org.homemedia.tv.discovery.DiscoveryClient>()
	val features by discovery.features.collectAsState()
	androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { discovery.refresh() } }
	val favoritesLabel = stringResource(R.string.homemedia_favorites_tab)
	val liveTvLabel = stringResource(R.string.homemedia_live_tv_tab)
	val kidsOn by org.homemedia.tv.family.KidsMode.activeFlow.collectAsState()
	val kids = remember(kidsOn) { org.homemedia.tv.family.KidsMode.settingsIfActive() }
	val scope = androidx.compose.runtime.rememberCoroutineScope()
	val pills = remember(views, features, favoritesLabel, liveTvLabel, kids) {
		topBarPills(views, favoritesLabel, liveTvLabel, features, kids)
	}
	Row(
		modifier = Modifier
			.fillMaxWidth()
			.height(84.dp)
			.padding(horizontal = 48.dp, vertical = 14.dp)
			.focusRestorer()
			.focusGroup(),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(12.dp),
	) {
		// logo capped so Favorites, Live TV and every library pill fit next to it on a 960dp-wide TV
		Wordmark(Modifier.widthIn(max = 245.dp))
		PillRow(
			items = pills,
			selectedKey = selected,
			modifier = Modifier.weight(1f),
			contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
			onClick = { pill ->
				when (pill.key) {
					TopBarSection.FAVORITES -> navigationRepository.navigate(org.homemedia.tv.home.FavoritesFragment.destination())
					org.homemedia.tv.discovery.RatedGridFragment.SECTION -> if (selected != pill.key) navigationRepository.navigate(org.homemedia.tv.discovery.RatedGridFragment.destination())
					org.homemedia.tv.discovery.CalendarFragment.SECTION -> if (selected != pill.key) navigationRepository.navigate(org.homemedia.tv.discovery.CalendarFragment.destination())
					TopBarSection.LIVE_TV -> views.firstOrNull { it.collectionType == CollectionType.LIVETV }
						?.let { ItemLauncherHelper.launchUserView(context, it) }

					else -> views.firstOrNull { it.id.toString() == pill.key }?.let {
						if (kids != null) navigationRepository.navigate(org.homemedia.tv.family.KidsLibraryFragment.destination(it.id.toString(), it.name.orEmpty()))
						else ItemLauncherHelper.launchUserView(context, it)
					}
				}
			},
		)
		Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
			if (kids?.kidsHideSearch != true) IconButton(onClick = { if (selected != TopBarSection.SEARCH) navigationRepository.navigate(Destinations.search()) }) {
				Icon(ImageVector.vectorResource(R.drawable.ic_search), contentDescription = stringResource(R.string.lbl_search))
			}
			if (kids != null) {
				// Kids Mode: no Settings or user switching; this button leaves Kids Mode with the PIN
				IconButton(onClick = { scope.launch { org.homemedia.tv.family.KidsMode.exit(context) } }) {
					Icon(ImageVector.vectorResource(R.drawable.ic_logout), contentDescription = stringResource(R.string.homemedia_kids_exit))
				}
			} else IconButton(onClick = { settingsViewModel.show() }) {
				Icon(ImageVector.vectorResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.lbl_settings))
			}
			if (kids == null) IconButton(
				onClick = {
					mediaManager.clearAudioQueue()
					sessionRepository.destroyCurrentSession()
					activity?.startActivity(ActivityDestinations.startup(activity))
					activity?.finishAfterTransition()
				},
				contentPadding = PaddingValues(3.dp),
			) {
				ProfilePicture(
					url = userImage,
					contentDescription = stringResource(R.string.lbl_switch_user),
					modifier = Modifier.aspectRatio(1f).clip(IconButtonDefaults.Shape),
				)
			}
			Spacer(Modifier.width(4.dp))
			ToolbarClock()
		}
	}
}

/** The web theme's logo (--jt-logo) if it has one, else a text wordmark. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
	val context = LocalContext.current
	val tokens = HomeMediaTheme.current
	val logoModel: Any? = remember(tokens.logo) {
		when (val logo = tokens.logo) {
			is CssImage.Svg -> runCatching {
				val svg = svgForAndroid(logo.svg)
				File(context.cacheDir, "homemedia-logo-${svg.hashCode()}.svg").apply { if (!exists()) writeText(svg) }
			}.getOrNull()

			is CssImage.Url -> logo.url
			null -> null
		}
	}
	if (logoModel != null) {
		AsyncImage(model = logoModel, contentDescription = stringResource(R.string.app_name), modifier = modifier.height(26.dp))
	} else {
		// no web logo: the branding folder's name, bold part + lighter part (same look as the web logo)
		val title = HomeMediaTheme.c(tokens.title)
		Text(
			text = buildAnnotatedString {
				withStyle(SpanStyle(fontWeight = FontWeight.ExtraBold)) { append(stringResource(R.string.brand_wordmark)) }
				withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = title.copy(alpha = 0.65f))) {
					append(stringResource(R.string.brand_wordmark_light))
				}
			},
			fontSize = 22.sp,
			color = title,
			maxLines = 1,
			modifier = modifier,
		)
	}
}

/**
 * AndroidSVG trims whitespace at the start of every <tspan> (it ignores xml:space, and Android's regex \s
 * also matches a non-breaking space), which turns "Home Media" + " Server" into
 * "Home MediaServer". The leading space is moved in front of the <tspan>, which renders the same
 * in browsers and is kept by AndroidSVG.
 */
fun svgForAndroid(svg: String): String =
	svg.replace(Regex("<tspan(\\s[^>]*)?>\\s+")) { m -> " <tspan${m.groupValues[1]}>" }
