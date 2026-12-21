package org.homemedia.tv.plugin

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** JSON used for all Home Media TV payloads (plugin API, caches). Tolerant of unknown/missing fields. */
val HomeMediaJson = Json {
	ignoreUnknownKeys = true
	explicitNulls = false
	encodeDefaults = true
	isLenient = true
	coerceInputValues = true
}

/** GET /HomeMediaTv/Version */
@Serializable
data class PluginVersionInfo(
	val pluginVersion: String? = null,
	val latestAppVersion: String? = null,
	val apkUrl: String? = null,
	val releaseNotes: String? = null,
	val releaseUrl: String? = null,
	val publishedAt: String? = null,
)

/** GET /HomeMediaTv/Countries */
@Serializable
data class CountriesResponse(
	val channels: List<ChannelCountry> = emptyList(),
	val order: List<String> = emptyList(),
	val flags: Map<String, String> = emptyMap(),
	val hidden: List<String> = emptyList(),
	val displayNames: Map<String, String> = emptyMap(),
)

@Serializable
data class ChannelCountry(
	val channelId: String,
	val number: String? = null,
	val group: String? = null,
	val country: String,
	val flag: String? = null,
)

enum class StartScreen { Home, LiveTv, LastChannel }

@Serializable
data class HomeRowSetting(val id: String, val enabled: Boolean = true)

@Serializable
data class CountrySetting(
	val name: String,
	val displayName: String? = null,
	val flag: String? = null,
	val visible: Boolean = true,
)

@Serializable
data class FastStartSettings(
	val directPlay: Boolean = true,
	val recentToCache: Int = 30,
	val warmCount: Int = 2,
	val warmOnlyWhileActive: Boolean = true,
	val warmupTimeoutSeconds: Int = 8,
)

@Serializable
data class ScreensaverSettings(val idleMinutes: Int = 5, val showClock: Boolean = true)

@Serializable
data class ThemeSettings(
	/** "follow" = follow the web theme, "manual" = use the overrides below. */
	val mode: String = "follow",
	val accent: String? = null,
	val background: String? = null,
	val logoUrl: String? = null,
)

/** GET /HomeMediaTv/Layout - the TV layout chosen by the admin. Also the app's built-in defaults. */
@Serializable
data class TvLayout(
	val startScreen: StartScreen = StartScreen.Home,
	val homeRows: List<HomeRowSetting> = DEFAULT_HOME_ROWS,
	val countries: List<CountrySetting> = DEFAULT_COUNTRIES,
	val maxChannelsPerRow: Int = 80,
	val numberEntryDelayMs: Int = 1500,
	val showStartingScreen: Boolean = true,
	val miniGuideEnabled: Boolean = true,
	val fastStart: FastStartSettings = FastStartSettings(),
	val screensaver: ScreensaverSettings = ScreensaverSettings(),
	val theme: ThemeSettings = ThemeSettings(),
	val allowTvOverrides: Boolean = true,
	val look: org.homemedia.tv.look.LookSettings = org.homemedia.tv.look.LookSettings(),
	val family: org.homemedia.tv.family.FamilySettings = org.homemedia.tv.family.FamilySettings(),
	val player: org.homemedia.tv.player.PlayerSettings = org.homemedia.tv.player.PlayerSettings(),
) {
	companion object {
		const val ROW_FEATURED = "featured"
		const val ROW_RECENT = "recentChannels"
		const val ROW_FAVOURITES = "favouriteChannels"
		const val ROW_CONTINUE = "continueWatching"
		const val ROW_NEXT_UP = "nextUp"
		const val ROW_LATEST = "latestMedia"
		const val ROW_COUNTRIES = "countryRows"

		val DEFAULT_HOME_ROWS = listOf(
			HomeRowSetting(ROW_FEATURED), HomeRowSetting(ROW_RECENT), HomeRowSetting(ROW_FAVOURITES),
			HomeRowSetting(ROW_CONTINUE), HomeRowSetting(ROW_NEXT_UP), HomeRowSetting(ROW_LATEST),
			HomeRowSetting(ROW_COUNTRIES),
		)

		val DEFAULT_COUNTRIES = listOf(
			CountrySetting("New Zealand", flag = "🇳🇿"),
			CountrySetting("India", flag = "🇮🇳"),
			CountrySetting("Australia", flag = "🇦🇺"),
			CountrySetting("United Kingdom", flag = "🇬🇧"),
			CountrySetting("Canada", flag = "🇨🇦"),
			CountrySetting("Pakistan", flag = "🇵🇰"),
			CountrySetting("United States", flag = "🇺🇸"),
		)
	}
}

/** GET/POST /HomeMediaTv/Recent */
@Serializable
data class RecentChannel(val channelId: String, val watchedAt: Long)

@Serializable
data class RecentList(val channels: List<RecentChannel> = emptyList())

/** GET /HomeMediaTv/FastStart/{channelId} */
@Serializable
data class FastStartInfo(
	val channelId: String,
	val url: String,
	val finalUrl: String? = null,
	val headers: Map<String, String> = emptyMap(),
	val container: String? = null,
	val videoCodec: String? = null,
	val audioCodec: String? = null,
	val width: Int? = null,
	val height: Int? = null,
	val bitrate: Long? = null,
	val checkedAt: Long = 0,
	val lastFailureAt: Long? = null,
	val source: String = "plugin",
)

/** POST /HomeMediaTv/Heartbeat */
@Serializable
data class Heartbeat(
	val deviceId: String,
	val deviceName: String,
	val appVersion: String,
	val warmChannels: List<String> = emptyList(),
	val warmBytesPerSecond: Long = 0,
	val watchingChannelId: String? = null,
)

/** POST /HomeMediaTv/FastStart/{id}/Result - start timing / failure report. */
@Serializable
data class StartReport(
	val channelId: String,
	val method: String,
	val success: Boolean,
	val millis: Long,
)
