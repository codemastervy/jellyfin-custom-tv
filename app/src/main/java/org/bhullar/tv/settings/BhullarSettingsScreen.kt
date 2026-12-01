package org.bhullar.tv.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.bhullar.tv.core.BhullarPreferences
import org.bhullar.tv.core.LayoutRepository
import org.bhullar.tv.faststart.FastStartRepository
import org.bhullar.tv.plugin.PluginClient
import org.bhullar.tv.plugin.PluginState
import org.bhullar.tv.plugin.StartScreen
import org.bhullar.tv.update.UpdateManager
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
internal object BhullarSettingChoices {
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

	fun delayLabel(value: Int) = if (value < 0) "Server default" else "%.1f s".format(value / 1000f)
	fun directLabel(value: String) = when (value) {
		"on" -> "On"
		"off" -> "Off"
		else -> "Server default"
	}
}

@Composable
fun BhullarSettingsScreen() {
	val prefs = koinInject<BhullarPreferences>()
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
	val c = BhullarSettingChoices

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text("Bhullar TV") },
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
			var start by rememberPreference(prefs, BhullarPreferences.startScreen)
			ListButton(
				headingContent = { Text("Open straight into") },
				captionContent = { Text(if (allow) c.startLabel(start) else "$lockedCaption: ${c.startLabel(layout.startScreen.name)}") },
				onClick = { if (allow) start = c.next(c.startScreens, start) },
				modifier = Modifier.focusKey("bhullar_start"),
			)
		}

		item {
			var delay by rememberPreference(prefs, BhullarPreferences.numberEntryDelayMs)
			ListButton(
				headingContent = { Text("Channel number delay") },
				captionContent = { Text(if (allow) c.delayLabel(delay) else "$lockedCaption: ${c.delayLabel(layout.numberEntryDelayMs)}") },
				onClick = { if (allow) delay = c.next(c.numberDelays, delay) },
				modifier = Modifier.focusKey("bhullar_delay"),
			)
		}

		item {
			var direct by rememberPreference(prefs, BhullarPreferences.directPlay)
			ListButton(
				headingContent = { Text("Fast channel start (direct play)") },
				captionContent = {
					Text(if (allow) c.directLabel(direct) else "$lockedCaption: ${if (layout.fastStart.directPlay) "On" else "Off"}")
				},
				onClick = { if (allow) direct = c.next(c.directPlay, direct) },
				modifier = Modifier.focusKey("bhullar_direct"),
			)
		}

		item {
			var countries by rememberPreference(prefs, BhullarPreferences.showCountryRowsOnHome)
			ListButton(
				headingContent = { Text("Country rows on Home") },
				captionContent = { if (!allow) Text(lockedCaption) },
				trailingContent = { Checkbox(checked = if (allow) countries else true) },
				onClick = { if (allow) countries = !countries },
				modifier = Modifier.focusKey("bhullar_home_countries"),
			)
		}

		item {
			var slideshow by rememberPreference(prefs, BhullarPreferences.slideshowEnabled)
			ListButton(
				headingContent = { Text("Featured slideshow on Home") },
				captionContent = { if (!allow) Text(lockedCaption) },
				trailingContent = { Checkbox(checked = if (allow) slideshow else true) },
				onClick = { if (allow) slideshow = !slideshow },
				modifier = Modifier.focusKey("bhullar_slideshow"),
			)
		}

		item {
			ListButton(
				headingContent = { Text("Clear fast-start data") },
				captionContent = { Text("Stream info is fetched again the next time each channel starts") },
				onClick = { fastStart.clear() },
				modifier = Modifier.focusKey("bhullar_clear_faststart"),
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
				is UpdateManager.State.Available -> "Version ${s.info.version} is available – select to download"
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
						is UpdateManager.State.Available -> scope.launch { updates.download(s.info) }
						is UpdateManager.State.Ready -> if (updates.canInstall()) updates.install() else updates.openInstallPermissionSettings()
						is UpdateManager.State.Downloading, UpdateManager.State.Checking -> Unit
						else -> scope.launch { updates.check(manual = true) }
					}
				},
				modifier = Modifier.focusKey("bhullar_update"),
			)
		}

		item {
			var auto by rememberPreference(prefs, BhullarPreferences.autoUpdateCheck)
			ListButton(
				headingContent = { Text("Check for updates daily") },
				trailingContent = { Checkbox(checked = auto) },
				onClick = { auto = !auto },
				modifier = Modifier.focusKey("bhullar_auto_update"),
			)
		}
	}
}
