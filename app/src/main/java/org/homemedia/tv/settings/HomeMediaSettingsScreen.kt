package org.homemedia.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.faststart.FastStartRepository
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.PluginState
import org.homemedia.tv.plugin.StartScreen
import org.homemedia.tv.update.UpdateManager
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

/** Values a per-TV setting cycles through; "" / -1 = use the server (admin) default. */
internal object HomeMediaSettingChoices {
	val startScreens = listOf("", StartScreen.Home.name, StartScreen.LiveTv.name, StartScreen.LastChannel.name)
	val numberDelays = listOf(-1, 1000, 1500, 2000, 3000)
	val directPlay = listOf("", "on", "off")

	fun <T> next(values: List<T>, current: T): T = values[(values.indexOf(current) + 1).mod(values.size)]

	fun startLabel(value: String) = when (value) {
		StartScreen.Home.name -> "Home"
		StartScreen.LiveTv.name -> "Live TV"
		StartScreen.LastChannel.name -> "Last channel"
		else -> "Server default"
	}

	val mediaBarLayouts = listOf("", "FullBleed", "Card", "Minimal")
	val mediaBarSources = listOf("", "Random", "NewReleases", "RecentlyAdded", "Favourites")
	fun lookLabel(value: String, serverDefault: String): String {
		fun name(v: String) = when (v) {
			"FullBleed" -> "Full-bleed"
			"NewReleases" -> "New releases"
			"RecentlyAdded" -> "Recently added"
			else -> v
		}
		return if (value.isEmpty()) "Server default (${name(serverDefault)})" else name(value)
	}

	fun delayLabel(value: Int) = if (value < 0) "Server default" else "%.1f s".format(value / 1000f)
	fun directLabel(value: String) = when (value) {
		"on" -> "On"
		"off" -> "Off"
		else -> "Server default"
	}
}

@Composable
fun HomeMediaSettingsScreen() {
	val prefs = koinInject<HomeMediaPreferences>()
	val layoutRepository = koinInject<LayoutRepository>()
	val plugin = koinInject<PluginClient>()
	val updates = koinInject<UpdateManager>()
	val fastStart = koinInject<FastStartRepository>()
	val scope = rememberCoroutineScope()
	val layout by layoutRepository.layout.collectAsState()
	val pluginState by plugin.state.collectAsState()
	val updateState by updates.state.collectAsState()
	val allow = layout.allowTvOverrides
	val lockedCaption = "Set by the server"
	val c = HomeMediaSettingChoices

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.brand_short_name)) },
				captionContent = {
					Text(
						when (pluginState) {
							PluginState.Present -> "Companion plugin found on the server"
							PluginState.Absent -> "Companion plugin not installed (built-in defaults are used)"
							PluginState.Unknown -> "Checking the server…"
						}
					)
				},
			)
		}

		item {
			var start by rememberPreference(prefs, HomeMediaPreferences.startScreen)
			ListButton(
				headingContent = { Text("Open straight into") },
				captionContent = { Text(if (allow) c.startLabel(start) else "$lockedCaption: ${c.startLabel(layout.startScreen.name)}") },
				onClick = { if (allow) start = c.next(c.startScreens, start) },
				modifier = Modifier.focusKey("homemedia_start"),
			)
		}

		item {
			var delay by rememberPreference(prefs, HomeMediaPreferences.numberEntryDelayMs)
			ListButton(
				headingContent = { Text("Channel number delay") },
				captionContent = { Text(if (allow) c.delayLabel(delay) else "$lockedCaption: ${c.delayLabel(layout.numberEntryDelayMs)}") },
				onClick = { if (allow) delay = c.next(c.numberDelays, delay) },
				modifier = Modifier.focusKey("homemedia_delay"),
			)
		}

		item {
			var direct by rememberPreference(prefs, HomeMediaPreferences.directPlay)
			ListButton(
				headingContent = { Text("Fast channel start (direct play)") },
				captionContent = {
					Text(if (allow) c.directLabel(direct) else "$lockedCaption: ${if (layout.fastStart.directPlay) "On" else "Off"}")
				},
				onClick = { if (allow) direct = c.next(c.directPlay, direct) },
				modifier = Modifier.focusKey("homemedia_direct"),
			)
		}

		item {
			var countries by rememberPreference(prefs, HomeMediaPreferences.showCountryRowsOnHome)
			ListButton(
				headingContent = { Text("Country rows on Home") },
				captionContent = { if (!allow) Text(lockedCaption) },
				trailingContent = { Checkbox(checked = if (allow) countries else true) },
				onClick = { if (allow) countries = !countries },
				modifier = Modifier.focusKey("homemedia_home_countries"),
			)
		}

		item {
			var slideshow by rememberPreference(prefs, HomeMediaPreferences.slideshowEnabled)
			ListButton(
				headingContent = { Text("Featured slideshow on Home") },
				captionContent = { if (!allow) Text(lockedCaption) },
				trailingContent = { Checkbox(checked = if (allow) slideshow else true) },
				onClick = { if (allow) slideshow = !slideshow },
				modifier = Modifier.focusKey("homemedia_slideshow"),
			)
		}

		item { ListSection(headingContent = { Text("Look") }) }

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.mediaBarLayout)
			ListButton(
				headingContent = { Text("Media bar layout") },
				captionContent = { Text(c.lookLabel(value, layout.look.mediaBarLayout)) },
				onClick = { value = c.next(c.mediaBarLayouts, value) },
				modifier = Modifier.focusKey("homemedia_mediabar_layout"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.mediaBarSource)
			val sources = if (layout.look.newReleases) c.mediaBarSources else c.mediaBarSources - "NewReleases"
			ListButton(
				headingContent = { Text("Media bar shows") },
				captionContent = { Text(c.lookLabel(value, layout.look.mediaBarSource)) },
				onClick = { value = c.next(sources, value) },
				modifier = Modifier.focusKey("homemedia_mediabar_source"),
			)
		}

		item {
			// live preview of the Look choices, drawn with artwork from this library
			val barLayout by rememberPreference(prefs, HomeMediaPreferences.mediaBarLayout)
			val oledPref by rememberPreference(prefs, HomeMediaPreferences.oled)
			val detailPref by rememberPreference(prefs, HomeMediaPreferences.detailStyle)
			val rowPref by rememberPreference(prefs, HomeMediaPreferences.rowStyles)
			val look = org.homemedia.tv.look.EffectiveLook.of(layout.look, barLayout, "", oledPref, "")
			val previewItems = org.homemedia.tv.setup.rememberPreviewItems()
			org.homemedia.tv.setup.LookPreview(
				org.homemedia.tv.setup.PreviewChoice(
					look.layout,
					org.homemedia.tv.look.HomeRowStyles.styleFor("*", org.homemedia.tv.look.HomeRowStyles.decode(rowPref), layout.look),
					org.homemedia.tv.details.DetailStyles.styleOf(detailPref, layout.look),
					look.oled, look.posterLabels,
				),
				previewItems,
				Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
			)
		}

		if (layout.look.detailStyles) item {
			var value by rememberPreference(prefs, HomeMediaPreferences.detailStyle)
			ListButton(
				headingContent = { Text("Details screen") },
				captionContent = { Text(if (value.isEmpty()) "Server default (${layout.look.defaultDetailStyle})" else org.homemedia.tv.details.DetailStyle.entries.firstOrNull { it.name == value }?.label ?: value) },
				onClick = { value = c.next(listOf("") + org.homemedia.tv.details.DetailStyle.entries.map { it.name }, value) },
				modifier = Modifier.focusKey("homemedia_detail_style"),
			)
		}

		if (layout.look.rowStyles) {
			val titles = listOf("*") + prefs[HomeMediaPreferences.rowStyleTitles].split('\n').filter { it.isNotBlank() }
			titles.forEach { title ->
				item {
					var json by rememberPreference(prefs, HomeMediaPreferences.rowStyles)
					val map = org.homemedia.tv.look.HomeRowStyles.decode(json)
					val current = map[title].orEmpty()
					ListButton(
						headingContent = { Text(if (title == "*") "Row style (all rows)" else "Row style: $title") },
						captionContent = { Text(if (current.isEmpty()) (if (title == "*") "Server default (${layout.look.defaultRowStyle})" else "Same as all rows") else current) },
						onClick = {
							val next = c.next(listOf("") + org.homemedia.tv.look.RowStyle.entries.map { it.name }, current)
							json = org.homemedia.tv.look.HomeRowStyles.encode(if (next.isEmpty()) map - title else map + (title to next))
						},
						modifier = Modifier.focusKey("homemedia_row_style_$title"),
					)
				}
			}
		}

		item {
			val navigation = koinInject<org.jellyfin.androidtv.ui.navigation.NavigationRepository>()
			ListButton(
				headingContent = { Text("Run the setup wizard again") },
				onClick = { navigation.navigate(org.homemedia.tv.setup.SetupWizard.destination()) },
				modifier = Modifier.focusKey("homemedia_setup_again"),
			)
		}

		if (layout.look.oledAvailable) item {
			var value by rememberPreference(prefs, HomeMediaPreferences.oled)
			val themeRepository = koinInject<org.homemedia.tv.theme.ThemeRepository>()
			ListButton(
				headingContent = { Text("OLED true black") },
				captionContent = { Text(c.directLabel(value)) },
				onClick = {
					value = c.next(c.directPlay, value)
					// apply right away (Compose screens redraw; other screens on next start)
					val on = org.homemedia.tv.look.EffectiveLook.of(layout.look, "", "", value, "").oled
					org.homemedia.tv.theme.HomeMediaTheme.tokens = org.homemedia.tv.theme.ThemeRepository.applyOverrides(themeRepository.loadInitial(), layout.theme, on)
				},
				modifier = Modifier.focusKey("homemedia_oled"),
			)
		}

		if (layout.look.trailerPreview) item {
			var value by rememberPreference(prefs, HomeMediaPreferences.trailerPreview)
			ListButton(
				headingContent = { Text("Trailer preview in the media bar") },
				captionContent = { Text("Muted local trailers after a few seconds of focus") },
				trailingContent = { Checkbox(checked = value != "off") },
				onClick = { value = if (value == "off") "" else "off" },
				modifier = Modifier.focusKey("homemedia_trailer_preview"),
			)
		}

		item {
			ListButton(
				headingContent = { Text("Clear fast-start data") },
				captionContent = { Text("Stream info is fetched again the next time each channel starts") },
				onClick = { fastStart.clear() },
				modifier = Modifier.focusKey("homemedia_clear_faststart"),
			)
		}

		item { ListSection(headingContent = { Text("Ratings and discovery") }) }

		item {
			val discovery = koinInject<org.homemedia.tv.discovery.DiscoveryClient>()
			var value by rememberPreference(prefs, HomeMediaPreferences.ratingsOnTv)
			ListButton(
				headingContent = { Text("Show ratings") },
				captionContent = { Text("IMDb, Rotten Tomatoes and more on the details screens, when the server has them") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value; discovery.applyLocal() },
				modifier = Modifier.focusKey("homemedia_ratings_on_tv"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.ratingScale)
			ListButton(
				headingContent = { Text("My ratings use") },
				captionContent = { Text(org.homemedia.tv.discovery.RatingScale.of(value).label) },
				onClick = { value = c.next(org.homemedia.tv.discovery.RatingScale.entries.map { it.key }, org.homemedia.tv.discovery.RatingScale.of(value).key) },
				modifier = Modifier.focusKey("homemedia_rating_scale"),
			)
		}

		item {
			val discovery = koinInject<org.homemedia.tv.discovery.DiscoveryClient>()
			var value by rememberPreference(prefs, HomeMediaPreferences.chartRowsOnTv)
			ListButton(
				headingContent = { Text("Chart rows on Home") },
				captionContent = { Text("Trending, popular and top titles, when the server has them") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value; discovery.applyLocal() },
				modifier = Modifier.focusKey("homemedia_charts_on_tv"),
			)
		}

		item {
			val discovery = koinInject<org.homemedia.tv.discovery.DiscoveryClient>()
			var value by rememberPreference(prefs, HomeMediaPreferences.smartSearchOnTv)
			ListButton(
				headingContent = { Text("Smart Search") },
				captionContent = { Text("Search with sentences like \"90s comedy with Shah Rukh Khan\", when the server has it on") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value; discovery.applyLocal() },
				modifier = Modifier.focusKey("homemedia_smart_on_tv"),
			)
		}

		item { ListSection(headingContent = { Text("Player and Live TV") }) }

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.skipButtonStyle)
			val styles = listOf("") + org.homemedia.tv.player.SkipStyle.entries.map { it.name }
			ListButton(
				headingContent = { Text("Skip button style") },
				captionContent = { Text(org.homemedia.tv.player.SkipStyle.entries.firstOrNull { it.name == value }?.label ?: "Server default") },
				onClick = { value = c.next(styles, value) },
				modifier = Modifier.focusKey("homemedia_skip_style"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.dualSubsOnTv)
			ListButton(
				headingContent = { Text("Second subtitle") },
				captionContent = { Text("Adds \"Second subtitle…\" to the subtitle button, when the server has it on") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value },
				modifier = Modifier.focusKey("homemedia_dual_subs"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.dualSubsSize)
			ListButton(
				headingContent = { Text("Second subtitle size") },
				captionContent = { Text(value) },
				onClick = { value = c.next(org.homemedia.tv.player.HomeMediaDualSubs.sizes, value) },
				modifier = Modifier.focusKey("homemedia_dual_subs_size"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.dualSubsColour)
			ListButton(
				headingContent = { Text("Second subtitle colour") },
				captionContent = { Text(value) },
				onClick = { value = c.next(org.homemedia.tv.player.HomeMediaDualSubs.colours, value) },
				modifier = Modifier.focusKey("homemedia_dual_subs_colour"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.dualSubsPlace)
			ListButton(
				headingContent = { Text("Second subtitle position") },
				captionContent = { Text(if (value == "AboveFirst") "Just above the first subtitle" else "Top of the screen") },
				onClick = { value = c.next(org.homemedia.tv.player.HomeMediaDualSubs.places, value) },
				modifier = Modifier.focusKey("homemedia_dual_subs_place"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.cinemaMode)
			ListButton(
				headingContent = { Text("Cinema Mode") },
				captionContent = { Text("Pre-rolls and trailers before a movie, when the server has it on") },
				trailingContent = { Checkbox(checked = value != "off") },
				onClick = { value = if (value == "off") "" else "off" },
				modifier = Modifier.focusKey("homemedia_cinema"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.timeshiftOnTv)
			ListButton(
				headingContent = { Text("Pause and rewind live channels") },
				captionContent = { Text("Play/Pause, Rewind and Fast-forward on the remote, when the server has it on") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value },
				modifier = Modifier.focusKey("homemedia_timeshift"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.stallRecoveryOnTv)
			ListButton(
				headingContent = { Text("Restart stalled channels") },
				captionContent = { Text("When a channel freezes, try again, then switch to the server, when the server has it on") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value },
				modifier = Modifier.focusKey("homemedia_stall_recovery"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.recordingsManagerOnTv)
			ListButton(
				headingContent = { Text("Manage recordings") },
				captionContent = { Text("A Manage button next to Recordings in Live TV, when the server has it on") },
				trailingContent = { Checkbox(checked = value) },
				onClick = { value = !value },
				modifier = Modifier.focusKey("homemedia_rec_manager"),
			)
		}

		item { ListSection(headingContent = { Text("Family") }) }

		item {
			val context = androidx.compose.ui.platform.LocalContext.current
			val scope = androidx.compose.runtime.rememberCoroutineScope()
			ListButton(
				headingContent = { Text("Profile PIN") },
				captionContent = { Text("Set, change or remove the PIN asked for when this user is picked") },
				onClick = {
					scope.launch {
						val line = runCatching { org.homemedia.tv.family.ProfilePin.manage(context) }.getOrElse { "Couldn't reach the server." }
						if (line != null) android.widget.Toast.makeText(context, line, android.widget.Toast.LENGTH_LONG).show()
					}
				},
				modifier = Modifier.focusKey("homemedia_profile_pin"),
			)
		}

		item {
			val context = androidx.compose.ui.platform.LocalContext.current
			val scope = androidx.compose.runtime.rememberCoroutineScope()
			ListButton(
				headingContent = { Text("Kids Mode") },
				captionContent = { Text("A simpler Home with the kids libraries and an age limit. Leaving it needs your PIN. Needs the server's Kids Mode switch.") },
				onClick = {
					scope.launch {
						val line = runCatching { org.homemedia.tv.family.KidsMode.enter(context) }.getOrElse { "Couldn't reach the server." }
						if (line != null) android.widget.Toast.makeText(context, line, android.widget.Toast.LENGTH_LONG).show()
					}
				},
				modifier = Modifier.focusKey("homemedia_kids_mode"),
			)
		}

		item {
			var value by rememberPreference(prefs, HomeMediaPreferences.syncUseTvProfile)
			val scope = androidx.compose.runtime.rememberCoroutineScope()
			ListButton(
				headingContent = { Text("Use a TV profile for synced settings") },
				captionContent = { Text("When the server syncs settings: keep this user's TV settings apart from their other devices") },
				trailingContent = { Checkbox(checked = value) },
				onClick = {
					value = !value
					scope.launch { runCatching { org.homemedia.tv.family.SettingsSyncClient.sync() } }
				},
				modifier = Modifier.focusKey("homemedia_sync_tv_profile"),
			)
		}

		item {
			ListSection(headingContent = { Text("Updates") })
		}

		item {
			val caption = when (val s = updateState) {
				UpdateManager.State.Idle -> "Installed: ${BuildConfig.VERSION_NAME}"
				UpdateManager.State.Checking -> "Checking…"
				UpdateManager.State.UpToDate -> "Up to date (${BuildConfig.VERSION_NAME})"
				is UpdateManager.State.Available ->
					if (BuildConfig.SELF_UPDATE) "Version ${s.info.version} is available – select to download"
					// this build has its own branding: the published APK is a different app, so it is rebuilt instead
					else "Version ${s.info.version} is available – rebuild and install this app from your computer"
				is UpdateManager.State.Downloading -> "Downloading… ${s.percent}%"
				is UpdateManager.State.Ready ->
					if (updates.canInstall()) "Downloaded – select to install"
					else "Select, then allow \"Install unknown apps\" for this app and come back"
				is UpdateManager.State.Failed -> s.message
			}
			ListButton(
				headingContent = { Text("Check for updates") },
				captionContent = { Text(caption) },
				onClick = {
					when (val s = updateState) {
						is UpdateManager.State.Available -> if (BuildConfig.SELF_UPDATE) scope.launch { updates.download(s.info) }
						is UpdateManager.State.Ready -> if (updates.canInstall()) updates.install() else updates.openInstallPermissionSettings()
						is UpdateManager.State.Downloading, UpdateManager.State.Checking -> Unit
						else -> scope.launch { updates.check(manual = true) }
					}
				},
				modifier = Modifier.focusKey("homemedia_update"),
			)
		}

		item {
			var auto by rememberPreference(prefs, HomeMediaPreferences.autoUpdateCheck)
			ListButton(
				headingContent = { Text("Check for updates daily") },
				trailingContent = { Checkbox(checked = auto) },
				onClick = { auto = !auto },
				modifier = Modifier.focusKey("homemedia_auto_update"),
			)
		}
	}
}
