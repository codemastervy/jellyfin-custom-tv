package org.bhullar.tv.plugin

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import org.bhullar.tv.core.BhullarHttp
import org.bhullar.tv.core.HttpResult
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber

/** Whether the "Bhullar TV Companion" plugin is installed on the current server. */
enum class PluginState { Unknown, Present, Absent }

/**
 * Client for the companion plugin API (/BhullarTv/...). Every call is optional: callers fall back
 * to the plugin-less paths when [state] is not [PluginState.Present] or a call fails.
 */
open class PluginClient(
	private val api: ApiClient,
	private val http: BhullarHttp,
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
		val result = http.get(BhullarHttp.join(base, "BhullarTv/Version"), BhullarHttp.authHeaders(api))
		_state.value = when {
			result.ok -> {
				lastVersionInfo = runCatching { BhullarJson.decodeFromString(PluginVersionInfo.serializer(), result.body!!) }.getOrNull()
				PluginState.Present
			}
			result.status == 0 -> PluginState.Unknown // network error: try again later
			else -> PluginState.Absent
		}
		detectedFor = key
		Timber.i("Bhullar companion plugin: %s", _state.value)
		return _state.value
	}

	open suspend fun getRaw(path: String): HttpResult {
		val base = api.baseUrl ?: return HttpResult(0, null)
		if (!isPresent) return HttpResult(404, null)
		return http.get(BhullarHttp.join(base, "BhullarTv/$path"), BhullarHttp.authHeaders(api))
	}

	open suspend fun <T> get(path: String, serializer: KSerializer<T>): T? {
		val result = getRaw(path)
		if (!result.ok) return null
		return try {
			BhullarJson.decodeFromString(serializer, result.body!!)
		} catch (e: Exception) {
			Timber.w(e, "Invalid plugin response for %s", path)
			null
		}
	}

	open suspend fun <T> post(path: String, serializer: KSerializer<T>, body: T): Boolean {
		val base = api.baseUrl ?: return false
		if (!isPresent) return false
		val json = BhullarJson.encodeToString(serializer, body)
		return http.postJson(BhullarHttp.join(base, "BhullarTv/$path"), json, BhullarHttp.authHeaders(api)).status in 200..299
	}
}
