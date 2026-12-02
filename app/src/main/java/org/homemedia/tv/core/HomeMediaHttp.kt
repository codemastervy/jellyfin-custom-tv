package org.homemedia.tv.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import timber.log.Timber
import java.util.concurrent.TimeUnit

/** Result of an HTTP call: body on 2xx, the status code otherwise (0 = network error). */
data class HttpResult(val status: Int, val body: String?) {
	val ok get() = status in 200..299 && body != null
}

/**
 * Small HTTP helper used for the allowed HomeMedia calls (see CLAUDE.md): Jellyfin server (incl. the
 * companion plugin), /Branding/Css + theme imports, the countries JSON URL and the GitHub Releases API.
 */
class HomeMediaHttp(val client: OkHttpClient = defaultClient()) {
	suspend fun get(url: String, headers: Map<String, String> = emptyMap()): HttpResult = call(url, headers, null)

	suspend fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap()): HttpResult =
		call(url, headers, json)

	private suspend fun call(url: String, headers: Map<String, String>, json: String?): HttpResult = withContext(Dispatchers.IO) {
		try {
			val builder = Request.Builder().url(url)
			headers.forEach { (k, v) -> builder.header(k, v) }
			if (json != null) builder.post(json.toRequestBody("application/json".toMediaType()))
			client.newCall(builder.build()).execute().use { r ->
				HttpResult(r.code, if (r.isSuccessful) r.body?.string() else null)
			}
		} catch (e: Exception) {
			Timber.d(e, "HomeMedia HTTP call failed: %s", url)
			HttpResult(0, null)
		}
	}

	companion object {
		fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
			.connectTimeout(6, TimeUnit.SECONDS)
			.readTimeout(10, TimeUnit.SECONDS)
			.callTimeout(15, TimeUnit.SECONDS)
			.build()

		/** Jellyfin "Authorization: MediaBrowser ..." header for the current session. */
		fun authHeaders(api: ApiClient): Map<String, String> {
			val token = api.accessToken ?: return emptyMap()
			val header = AuthorizationHeaderBuilder.buildHeader(
				api.clientInfo.name,
				api.clientInfo.version,
				api.deviceInfo.id,
				api.deviceInfo.name,
				token,
			)
			return mapOf("Authorization" to header)
		}

		fun join(base: String, path: String): String = base.trimEnd('/') + "/" + path.trimStart('/')
	}
}
