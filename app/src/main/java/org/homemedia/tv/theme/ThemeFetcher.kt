package org.homemedia.tv.theme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.homemedia.tv.theme.css.CssParser
import org.homemedia.tv.theme.css.CssSheet

/**
 * Fetches and resolves the web theme. With the plugin: GET /HomeMediaTv/Theme (already resolved).
 * Without: GET /Branding/Css, follow @import url(...) one level deep (theme CSS only, font hosts
 * are skipped), then resolve with the shared spec. Returns null when nothing usable was fetched,
 * so the caller keeps its cache / built-in default.
 */
class ThemeFetcher(
	private val spec: ThemeSpec,
	private val fetch: suspend (url: String) -> String?,
	private val maxImports: Int = 4,
) {
	suspend fun fromPlugin(fetchPluginTheme: suspend () -> String?): JsonObject? {
		val body = fetchPluginTheme() ?: return null
		return try {
			val obj = Json.parseToJsonElement(body).jsonObject
			// validate it can be read
			ThemeTokens.fromJson(obj)
			obj
		} catch (_: Exception) {
			null
		}
	}

	suspend fun fromServerCss(serverBaseUrl: String): JsonObject? {
		val cssUrl = serverBaseUrl.trimEnd('/') + "/Branding/Css"
		val custom = fetch(cssUrl) ?: return null
		val customSheet = CssParser.parse(custom, cssUrl)
		val sheets = mutableListOf<CssSheet>()
		for (import in customSheet.imports.take(maxImports)) {
			val url = runCatching { java.net.URI(cssUrl).resolve(import).toString() }.getOrNull() ?: continue
			if (!ThemeResolver.shouldFollowImport(url, spec)) continue
			// one level deep only: imports inside imported sheets are ignored
			fetch(url)?.let { sheets += CssParser.parse(it, url) }
		}
		sheets += customSheet
		return ThemeResolver(spec).resolve(sheets)
	}
}
