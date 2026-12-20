package org.homemedia.tv.theme

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.ThemeSettings
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber
import java.io.File

/**
 * Loads theme tokens at startup (cache, else the built-in default that matches the current
 * Glass theme) and refreshes them from the server at most once an hour. New tokens are
 * used right away by Compose screens; View-based screens pick them up on the next app start (THEME.md).
 */
class ThemeRepository(
	private val context: Context,
	private val prefs: HomeMediaPreferences,
	private val http: HomeMediaHttp,
	private val api: ApiClient,
	private val plugin: PluginClient,
) {
	private val cacheFile get() = File(context.filesDir, "homemedia/theme.json")

	val spec: ThemeSpec by lazy { ThemeSpec.parse(readAsset("theme-mapping.json")) }

	/** Synchronous load used before the first frame. Never throws. */
	fun loadInitial(): ThemeTokens {
		val cached = runCatching { cacheFile.takeIf { it.exists() }?.readText()?.let(ThemeTokens::parse) }.getOrNull()
		if (cached != null) return cached
		return runCatching { ThemeTokens.parse(readAsset("default-theme.json")) }
			.getOrElse { ThemeTokens.fromJson(JsonObject(emptyMap())) }
	}

	/** Refresh from the server if the last fetch is older than an hour (or [force]). */
	suspend fun refresh(force: Boolean = false): Boolean {
		val now = System.currentTimeMillis()
		if (!force && now - prefs[HomeMediaPreferences.themeFetchedAt] < HOUR_MS) return false
		val base = api.baseUrl ?: return false
		val fetcher = ThemeFetcher(spec, { url -> http.get(url).takeIf { it.ok }?.body })
		val resolved = pickTheme(
			serverCss = { fetcher.fromServerCss(base) },
			pluginCopy = { if (plugin.isPresent) fetcher.fromPlugin { plugin.getRaw("Theme").takeIf { it.ok }?.body } else null },
		)
		if (resolved == null) {
			Timber.i("Theme refresh failed; keeping cached theme")
			return false
		}
		return runCatching {
			cacheFile.parentFile?.mkdirs()
			cacheFile.writeText(Json.encodeToString(JsonElement.serializer(), resolved))
			prefs[HomeMediaPreferences.themeFetchedAt] = now
			true
		}.getOrDefault(false)
	}

	private fun readAsset(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }

	companion object {
		const val HOUR_MS = 60 * 60 * 1000L

		/**
		 * The server's own CSS (what the web uses) is read and resolved by the app itself, so the TV follows the web
		 * theme exactly whatever plugin version is installed. The plugin's resolved copy is only a fallback.
		 */
		suspend fun pickTheme(serverCss: suspend () -> JsonObject?, pluginCopy: suspend () -> JsonObject?): JsonObject? =
			runCatching { serverCss() }.getOrNull() ?: runCatching { pluginCopy() }.getOrNull()

		/** Apply the admin's manual theme overrides (plugin "TV app" page) on top of web tokens. */
		fun applyOverrides(tokens: ThemeTokens, settings: ThemeSettings?, oled: Boolean = org.homemedia.tv.look.EffectiveLook.current().oled): ThemeTokens =
			manual(tokens, settings).let { if (oled) org.homemedia.tv.look.Oled.apply(it) else it }

		private fun manual(tokens: ThemeTokens, settings: ThemeSettings?): ThemeTokens {
			if (settings == null || settings.mode != "manual") return tokens
			val colors = tokens.colors.toMutableMap()
			settings.accent?.let(::parseUserColor)?.let { accent ->
				for (k in listOf("accent", "progress", "badgeBackground", "playButtonBackground", "pillFocusedBackground")) colors[k] = accent
			}
			var page = tokens.pageBackground
			settings.background?.let(::parseUserColor)?.let { bg ->
				colors["bg1"] = bg; colors["bg2"] = bg; colors["bg3"] = bg
				page = emptyList()
			}
			val logo = settings.logoUrl?.takeIf { it.startsWith("http") }?.let { org.homemedia.tv.theme.css.CssImage.Url(it) } ?: tokens.logo
			return tokens.copy(colors = colors, pageBackground = page, logo = logo)
		}

		private fun parseUserColor(s: String): Long? = org.homemedia.tv.theme.css.CssValues.parseColor(s)?.value
	}
}
