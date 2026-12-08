package org.homemedia.tv.dvdmenu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.homemedia.tv.core.HomeMediaHttp
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Client for the "DVD Menus" server plugin (Jellyfin server API only). Every call is optional: without the plugin
 * [itemInfo] says no menu and the app plays the movie file as always.
 */
class DvdMenuClient(private val api: ApiClient, http: HomeMediaHttp) {
	private val client: OkHttpClient = http.client.newBuilder().readTimeout(20, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()
	private val infoCache = ConcurrentHashMap<String, DvdItemInfo>()

	val baseUrl get() = api.baseUrl
	fun authHeaders() = HomeMediaHttp.authHeaders(api)

	/** Full URL of a plugin asset path ("DvdMenus/Assets/..."). */
	fun assetUrl(path: String): String = HomeMediaHttp.join(api.baseUrl ?: "", path)

	suspend fun itemInfo(itemId: String, refresh: Boolean = false): DvdItemInfo {
		val key = "${api.baseUrl}|${api.accessToken}|$itemId"
		if (!refresh) infoCache[key]?.let { return it }
		val info = call("GET", "DvdMenus/Items/$itemId", null, DvdItemInfo.serializer()) ?: DvdItemInfo()
		infoCache[key] = info
		return info
	}

	suspend fun create(req: DvdCreate) = call("POST", "DvdMenus/Sessions", DvdJson.encodeToString(DvdCreate.serializer(), req), DvdState.serializer())
	suspend fun poll(id: String, since: Long, waitSeconds: Int = 15) = call("GET", "DvdMenus/Sessions/$id?since=$since&wait=$waitSeconds", null, DvdState.serializer())
	suspend fun input(id: String, req: DvdInput) = call("POST", "DvdMenus/Sessions/$id/Input", DvdJson.encodeToString(DvdInput.serializer(), req), DvdState.serializer())
	suspend fun sync(id: String, req: DvdSync) = call("POST", "DvdMenus/Sessions/$id/Sync", DvdJson.encodeToString(DvdSync.serializer(), req), DvdState.serializer())
	suspend fun close(id: String) { call<Unit>("DELETE", "DvdMenus/Sessions/$id", null, null) }

	/** Raw bytes of an asset (highlight PNGs). */
	suspend fun bytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
		try {
			val b = Request.Builder().url(assetUrl(path))
			authHeaders().forEach { (k, v) -> b.header(k, v) }
			client.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.bytes() else null }
		} catch (e: Exception) {
			Timber.d(e, "DVD menu asset failed: %s", path)
			null
		}
	}

	/** Status 404 = the session is gone (expired or the server restarted). */
	class Gone : Exception()

	private suspend fun <T> call(method: String, path: String, json: String?, serializer: KSerializer<T>?): T? = withContext(Dispatchers.IO) {
		val base = api.baseUrl ?: return@withContext null
		val b = Request.Builder().url(HomeMediaHttp.join(base, path))
		authHeaders().forEach { (k, v) -> b.header(k, v) }
		when (method) {
			"POST" -> b.post((json ?: "{}").toRequestBody("application/json".toMediaType()))
			"DELETE" -> b.delete()
		}
		try {
			client.newCall(b.build()).execute().use { r ->
				if (r.code == 404 && path.startsWith("DvdMenus/Sessions/")) throw Gone()
				val body = r.body?.string()
				if (!r.isSuccessful || body.isNullOrEmpty() || serializer == null) null
				else DvdJson.decodeFromString(serializer, body)
			}
		} catch (e: Gone) {
			throw e
		} catch (e: Exception) {
			Timber.d(e, "DVD menu call failed: %s %s", method, path)
			null
		}
	}

	companion object {
		val DvdJson = Json {
			ignoreUnknownKeys = true
			explicitNulls = false
			encodeDefaults = true
		}
	}
}
