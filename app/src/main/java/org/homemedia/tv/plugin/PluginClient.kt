package org.homemedia.tv.plugin

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HttpResult
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber

/** Whether the "Home Media TV Companion" plugin is installed on the current server. */
enum class PluginState { Unknown, Present, Absent }

/**
 * Client for the companion plugin API (/HomeMediaTv/...). Every call is optional: callers fall back
 * to the plugin-less paths when [state] is not [PluginState.Present] or a call fails.
 */
open class PluginClient(
	private val api: ApiClient,
	private val http: HomeMediaHttp,
) {
	private val _state = MutableStateFlow(PluginState.Unknown)
	val state: StateFlow<PluginState> = _state.asStateFlow()
	val isPresent get() = _state.value == PluginState.Present

	private var detectedFor: String? = null
	var lastVersionInfo: PluginVersionInfo? = null
		private set

	/** Detect the plugin for the current server/session (cached per server+token). */
	open suspend fun detect(force: Boolean = false): PluginState {
		val key = "${api.baseUrl}|${api.accessToken}"
		if (!force && detectedFor == key && _state.value != PluginState.Unknown) return _state.value
		val base = api.baseUrl
		if (base == null || api.accessToken == null) {
			_state.value = PluginState.Unknown
			return _state.value
		}
		val result = http.get(HomeMediaHttp.join(base, "HomeMediaTv/Version"), HomeMediaHttp.authHeaders(api))
		_state.value = when {
			result.ok -> {
				lastVersionInfo = runCatching { HomeMediaJson.decodeFromString(PluginVersionInfo.serializer(), result.body!!) }.getOrNull()
				PluginState.Present
			}
			result.status == 0 -> PluginState.Unknown // network error: try again later
			else -> PluginState.Absent
		}
		detectedFor = key
		Timber.i("HomeMedia companion plugin: %s", _state.value)
		return _state.value
	}

	open suspend fun getRaw(path: String): HttpResult {
		val base = api.baseUrl ?: return HttpResult(0, null)
		if (!isPresent) return HttpResult(404, null)
		return http.get(HomeMediaHttp.join(base, "HomeMediaTv/$path"), HomeMediaHttp.authHeaders(api))
	}

	open suspend fun <T> get(path: String, serializer: KSerializer<T>): T? {
		val result = getRaw(path)
		if (!result.ok) return null
		return try {
			HomeMediaJson.decodeFromString(serializer, result.body!!)
		} catch (e: Exception) {
			Timber.w(e, "Invalid plugin response for %s", path)
			null
		}
	}

	open suspend fun <T> post(path: String, serializer: KSerializer<T>, body: T): Boolean {
		val base = api.baseUrl ?: return false
		if (!isPresent) return false
		val json = HomeMediaJson.encodeToString(serializer, body)
		return http.postJson(HomeMediaHttp.join(base, "HomeMediaTv/$path"), json, HomeMediaHttp.authHeaders(api)).status in 200..299
	}

	/** POST JSON and decode the reply (null on any failure). */
	open suspend fun <B, T> postFor(path: String, bodySerializer: KSerializer<B>, body: B, serializer: KSerializer<T>): T? {
		val base = api.baseUrl ?: return null
		if (!isPresent) return null
		val result = http.postJson(HomeMediaHttp.join(base, "HomeMediaTv/$path"), HomeMediaJson.encodeToString(bodySerializer, body), HomeMediaHttp.authHeaders(api))
		if (result.status !in 200..299 || result.body == null) return null
		return runCatching { HomeMediaJson.decodeFromString(serializer, result.body!!) }.getOrNull()
	}
}
