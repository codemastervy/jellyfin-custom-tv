package org.homemedia.tv.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.StartScreen
import org.homemedia.tv.plugin.TvLayout
import java.io.File

/**
 * The admin's TV layout from /HomeMediaTv/Layout (fetched on start and every 30 min), cached on the
 * TV. Without the plugin the built-in [TvLayout] defaults are used.
 */
class LayoutRepository(
	private val context: Context,
	private val plugin: PluginClient,
	private val prefs: HomeMediaPreferences,
) {
	private val cacheFile get() = File(context.filesDir, "homemedia/layout.json")
	private val _layout = MutableStateFlow(loadCached())
	val layout: StateFlow<TvLayout> = _layout.asStateFlow()

	fun cached(): TvLayout = _layout.value

	private fun loadCached(): TvLayout = runCatching {
		cacheFile.takeIf { it.exists() }?.readText()?.let { HomeMediaJson.decodeFromString(TvLayout.serializer(), it) }
	}.getOrNull() ?: TvLayout()

	suspend fun refresh(): Boolean {
		val layout = plugin.get("Layout", TvLayout.serializer()) ?: return false
		_layout.value = layout
		runCatching {
			cacheFile.parentFile?.mkdirs()
			// through a temporary file: a half-written layout would drop Kids Mode's settings at the next start
			val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
			tmp.writeText(HomeMediaJson.encodeToString(TvLayout.serializer(), layout))
			tmp.renameTo(cacheFile)
		}
		prefs[HomeMediaPreferences.layoutFetchedAt] = System.currentTimeMillis()
		return true
	}

	/** Effective settings: TV overrides apply only when the admin allows them. */
	val effective: EffectiveSettings get() = EffectiveSettings.of(_layout.value, prefs)
}

/** Resolved settings combining the server layout and the per-TV preferences. Pure; unit-tested. */
data class EffectiveSettings(
	val startScreen: StartScreen,
	val numberEntryDelayMs: Long,
	val directPlay: Boolean,
	val showCountryRowsOnHome: Boolean,
	val slideshowEnabled: Boolean,
	val layout: TvLayout,
) {
	companion object {
		fun of(layout: TvLayout, prefs: HomeMediaPreferences): EffectiveSettings = of(
			layout,
			startScreenOverride = prefs[HomeMediaPreferences.startScreen],
			numberDelayOverride = prefs[HomeMediaPreferences.numberEntryDelayMs],
			directPlayOverride = prefs[HomeMediaPreferences.directPlay],
			showCountryRowsOnHome = prefs[HomeMediaPreferences.showCountryRowsOnHome],
			slideshowEnabled = prefs[HomeMediaPreferences.slideshowEnabled],
		)

		fun of(
			layout: TvLayout,
			startScreenOverride: String,
			numberDelayOverride: Int,
			directPlayOverride: String,
			showCountryRowsOnHome: Boolean,
			slideshowEnabled: Boolean,
		): EffectiveSettings {
			val allow = layout.allowTvOverrides
			val start = if (allow) StartScreen.entries.firstOrNull { it.name == startScreenOverride } else null
			val delay = if (allow && numberDelayOverride in 500..5000) numberDelayOverride else layout.numberEntryDelayMs
			val direct = if (allow && directPlayOverride in setOf("on", "off")) directPlayOverride == "on" else layout.fastStart.directPlay
			val homeRowEnabled = { id: String -> layout.homeRows.firstOrNull { it.id == id }?.enabled ?: true }
			return EffectiveSettings(
				startScreen = start ?: layout.startScreen,
				numberEntryDelayMs = delay.coerceIn(500, 5000).toLong(),
				directPlay = direct,
				showCountryRowsOnHome = homeRowEnabled(TvLayout.ROW_COUNTRIES) && (!allow || showCountryRowsOnHome),
				slideshowEnabled = homeRowEnabled(TvLayout.ROW_FEATURED) && (!allow || slideshowEnabled),
				layout = layout,
			)
		}
	}
}
