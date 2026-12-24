package org.homemedia.tv.faststart

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.livetv.RecentChannelsStore
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.plugin.FastStartInfo
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.StartReport
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import timber.log.Timber
import java.io.File
import java.util.UUID

/**
 * Per-channel stream info for direct play, kept on the TV (files/homemedia/faststart.json).
 * Source order: plugin /HomeMediaTv/FastStart/{id} (has #EXTVLCOPT headers and server-side checks),
 * else PlaybackInfo (no stream opened) + reading the HLS master playlist for codecs.
 */
class FastStartRepository(
	context: Context,
	private val api: ApiClient,
	private val plugin: PluginClient,
) {
	private val file = File(context.filesDir, "homemedia/faststart.json")
	private val mutex = Mutex()
	private val cache: MutableMap<String, FastStartInfo> = load()

	private fun load(): MutableMap<String, FastStartInfo> = runCatching {
		HomeMediaJson.decodeFromString(MapSerializer(String.serializer(), FastStartInfo.serializer()), file.readText()).toMutableMap()
	}.getOrElse { mutableMapOf() }

	private fun save() {
		runCatching {
			file.parentFile?.mkdirs()
			val tmp = File(file.parentFile, file.name + ".tmp")
			tmp.writeText(HomeMediaJson.encodeToString(MapSerializer(String.serializer(), FastStartInfo.serializer()), cache))
			tmp.renameTo(file)
		}
	}

	fun cached(channelId: String): FastStartInfo? = cache[RecentChannelsStore.key(channelId)]

	/** Info for a channel, refreshed when older than [MAX_AGE_MS]. Never throws. */
	suspend fun get(channelId: UUID, now: Long = System.currentTimeMillis()): FastStartInfo? = mutex.withLock {
		val key = RecentChannelsStore.key(channelId.toString())
		val existing = cache[key]
		if (existing != null && now - existing.checkedAt < MAX_AGE_MS) return existing
		val fresh = withContext(Dispatchers.IO) { fetch(channelId, now) }
		if (fresh != null) {
			// keep the failure mark from earlier attempts
			cache[key] = fresh.copy(lastFailureAt = fresh.lastFailureAt ?: existing?.lastFailureAt)
			save()
		}
		cache[key] ?: existing
	}

	private suspend fun fetch(channelId: UUID, now: Long): FastStartInfo? {
		if (plugin.isPresent) {
			plugin.get("FastStart/$channelId", FastStartInfo.serializer())?.let { return it.copy(source = "plugin") }
		}
		return runCatching { fromPlaybackInfo(channelId, now) }
			.onFailure { Timber.w(it, "FastStart: PlaybackInfo failed for $channelId") }
			.getOrNull()
	}

	private suspend fun fromPlaybackInfo(channelId: UUID, now: Long): FastStartInfo? {
		val info by api.mediaInfoApi.getPostedPlaybackInfo(
			itemId = channelId,
			data = PlaybackInfoDto(autoOpenLiveStream = false, enableDirectPlay = true, enableDirectStream = true),
		)
		val source = info.mediaSources.firstOrNull() ?: return null
		val path = source.path?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
		val headers = source.requiredHttpHeaders.orEmpty().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
		return probe(channelId.toString(), path, headers, now, "app")
	}

	/**
	 * Read the playlist (or detect TS) to learn final URL, container and codecs. Null when the stream didn't answer:
	 * remembering that as "not playable" would switch direct play off for a day after one hiccup.
	 */
	fun probe(channelId: String, url: String, headers: Map<String, String>, now: Long, sourceName: String): FastStartInfo? {
		val scope = HeaderScope(url, headers)
		val fetched = ScopedHttp.get(scope, url, maxBytes = 64 * 1024)?.takeIf { it.status in 200..299 } ?: return null
		val finalUrl = fetched.finalUrl
		val body = fetched.body.orEmpty()
		val playlist = HlsPlaylist.parse(body, finalUrl)
		return if (playlist.isValid) {
			val best = playlist.bestVideoVariant()
			val (v, a) = DirectPlayDecider.splitCodecs(best?.codecs)
			FastStartInfo(
				channelId = channelId, url = url, finalUrl = finalUrl, headers = headers, container = "hls",
				videoCodec = v ?: if (best?.codecs == null) "avc1" else null,
				audioCodec = a, width = best?.width, height = best?.height, bitrate = best?.bandwidth,
				checkedAt = now, source = sourceName,
			)
		} else {
			val ts = finalUrl.substringBefore('?').endsWith(".ts", true)
			FastStartInfo(
				channelId = channelId, url = url, finalUrl = finalUrl, headers = headers,
				container = if (ts) "ts" else null, videoCodec = if (ts) "avc1" else null,
				checkedAt = now, source = sourceName,
			)
		}
	}

	suspend fun markFailed(channelId: String, now: Long = System.currentTimeMillis()) {
		mutex.withLock {
			val key = RecentChannelsStore.key(channelId)
			cache[key]?.let { cache[key] = it.copy(lastFailureAt = now) }
			save()
		}
		if (plugin.isPresent) plugin.post("FastStart/$channelId/Result", StartReport.serializer(), StartReport(channelId, "direct", false, 0))
	}

	suspend fun reportStart(channelId: String, direct: Boolean, millis: Long) {
		if (plugin.isPresent) plugin.post("FastStart/$channelId/Result", StartReport.serializer(), StartReport(channelId, if (direct) "direct" else "server", true, millis))
	}

	fun clear() {
		cache.clear()
		save()
	}

	companion object {
		const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
	}
}
