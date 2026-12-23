package org.homemedia.tv.faststart

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.livetv.ChannelRepository
import org.homemedia.tv.livetv.RecentChannelsStore
import org.homemedia.tv.plugin.FastStartInfo
import timber.log.Timber
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Keep-warm on the TV (approved condition C1).
 *
 * Every few seconds, while the app is in front, not in the screensaver and the remote was used in the
 * last 10 minutes, the top N channels (Recent, then Favourites) are pre-buffered: the live playlist is
 * read fresh and its newest segments (≈10 s, max 20 MB per channel) are put in a small on-disk segment
 * cache. Playlists are never cached, so a tuned channel always starts from a fresh playlist at the live
 * edge, and only segments that the fresh playlist still lists can come from the cache.
 */
@OptIn(UnstableApi::class)
class WarmManager(
	private val context: Context,
	private val recent: RecentChannelsStore,
	private val channels: ChannelRepository,
	private val layout: LayoutRepository,
	private val fastStart: FastStartRepository,
) {
	val gate = IdleGate()
	private val cache by lazy {
		SimpleCache(File(context.cacheDir, "homemedia-warm"), LeastRecentlyUsedCacheEvictor(CACHE_BYTES), StandaloneDatabaseProvider(context))
	}
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private var loop: Job? = null
	private val warm = ConcurrentHashMap<String, WarmState>()
	private val bytesWindow = AtomicLong(0)
	@Volatile private var windowStart = SystemClock.uptimeMillis()
	@Volatile var currentChannelId: String? = null

	data class WarmState(val channelId: String, val lastRefresh: Long, val targetMs: Long, val bytes: Long, val bufferedMs: Long)

	fun start() {
		if (loop?.isActive == true) return
		loop = scope.launch {
			while (isActive) {
				val now = SystemClock.uptimeMillis()
				val settings = layout.effective
				val n = settings.layout.fastStart.warmCount
				if (gate.canWarm(now) && settings.directPlay && n > 0) {
					runCatching { warmOnce(n) }.onFailure { Timber.w(it, "warm loop") }
				} else if (warm.isNotEmpty()) {
					warm.clear() // stopped: nothing kept "warm" any more (cache entries simply age out)
				}
				delay(LOOP_MS)
			}
		}
	}

	fun stop() {
		loop?.cancel()
		warm.clear()
	}

	private suspend fun warmOnce(count: Int) {
		val favourites = channels.cached().filter { it.isFavorite }.map { it.id.toString() }
		val candidates = WarmPlanner.candidates(recent.ids(), favourites, count, currentChannelId) { id ->
			val info = fastStart.cached(id)
			DirectPlayDecider.decide(info, true, System.currentTimeMillis()).direct
		}
		// make sure the candidates have stream info (fetches PlaybackInfo / plugin once per day)
		for (id in recent.ids().take(count + 2)) runCatching { fastStart.get(UUID.fromString(normalize(id))) }
		warm.keys.retainAll(candidates.map(RecentChannelsStore::key).toSet())
		for (id in candidates) {
			val info = fastStart.cached(id) ?: continue
			warmChannel(id, info)
		}
	}

	/** Fetch the fresh playlist and cache its newest segments within the per-channel budget. */
	suspend fun warmChannel(id: String, info: FastStartInfo, maxSegments: Int = Int.MAX_VALUE) = withContext(Dispatchers.IO) {
		val scope = HeaderScope.forInfo(info)
		var url = StreamAddress.of(info, System.currentTimeMillis())
		if (DirectPlayDecider.containerOf(info) != "hls") return@withContext
		var fetched = ScopedHttp.get(scope, url) ?: return@withContext
		var playlist = HlsPlaylist.parse(fetched.body.orEmpty(), fetched.finalUrl)
		if (playlist.isMaster) {
			url = playlist.bestVideoVariant()?.uri ?: return@withContext
			fetched = ScopedHttp.get(scope, url) ?: return@withContext
			playlist = HlsPlaylist.parse(fetched.body.orEmpty(), fetched.finalUrl)
		}
		if (!playlist.isValid || playlist.segments.isEmpty()) return@withContext
		val targetMs = (playlist.targetDurationSeconds ?: 6) * 1000L
		val maxSegs = minOf(maxSegments, ((PreloadPolicy.MAX_BUFFER_MS + targetMs - 1) / targetMs).toInt().coerceAtLeast(1))
		val newest = playlist.segments.takeLast(maxSegs)
		var bytes = 0L
		var bufferedMs = 0L
		val factory = CacheDataSource.Factory().setCache(cache)
			.setUpstreamDataSourceFactory(OkHttpDataSource.Factory(ScopedHttp.clientFor(scope)))
		for (segment in newest) {
			if (!PreloadPolicy.withinBudget(bufferedMs, bytes)) break
			val written = runCatching {
				var total = 0L
				CacheWriter(factory.createDataSource(), DataSpec(android.net.Uri.parse(segment)), null) { _, cached, _ -> total = cached }.cache()
				total
			}.getOrElse { 0L }
			bytes += written
			bufferedMs += targetMs
		}
		countBytes(bytes)
		warm[RecentChannelsStore.key(id)] = WarmState(id, SystemClock.uptimeMillis(), targetMs, bytes, bufferedMs)
	}

	private fun countBytes(n: Long) {
		bytesWindow.addAndGet(n)
	}

	/** Average warm download rate since the last call (for the heartbeat). */
	fun takeBytesPerSecond(): Long {
		val now = SystemClock.uptimeMillis()
		val seconds = ((now - windowStart) / 1000).coerceAtLeast(1)
		windowStart = now
		return bytesWindow.getAndSet(0) / seconds
	}

	fun warmChannelIds(): List<String> = warm.values.map { it.channelId }

	/**
	 * Data source for direct play: playlists always go to the network (fresh live edge); media
	 * segments are read from the warm cache when present, otherwise fetched (the LRU cache keeps them
	 * briefly, capped at [CACHE_BYTES] in total).
	 */
	fun cachingFactory(scope: HeaderScope): DataSource.Factory {
		val network = OkHttpDataSource.Factory(ScopedHttp.clientFor(scope))
		// pause and rewind (off by default): playlists keep the older segments, segments go to the bigger buffer
		org.homemedia.tv.livetv.timeshift.LiveTvExtras.factoryOrNull(context, network)?.let { return it }
		val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
			.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
		return DataSource.Factory { PlaylistBypassDataSource(network.createDataSource(), cached.createDataSource()) }
	}

	/** A MediaSource using the warm cache when the channel is warm and its playlist is fresh. */
	fun takeWarm(channelId: String): MediaSource? {
		val state = warm[RecentChannelsStore.key(channelId)] ?: return null
		if (!PreloadPolicy.isFresh(state.lastRefresh, SystemClock.uptimeMillis(), state.targetMs)) return null
		val info = fastStart.cached(channelId) ?: return null
		return HomeMediaLiveStart.createSource(info, cachingFactory(HeaderScope.forInfo(info)))
	}

	/** One-shot prefetch for a focused card (same caps and live-edge rule): playlist + newest segment. */
	fun prefetch(channelId: String): Job = scope.launch {
		val info = runCatching { fastStart.get(UUID.fromString(normalize(channelId))) }.getOrNull() ?: return@launch
		if (!DirectPlayDecider.decide(info, layout.effective.directPlay, System.currentTimeMillis()).direct) return@launch
		warmChannel(channelId, info, maxSegments = 1)
	}

	companion object {
		const val LOOP_MS = 4_000L
		const val CACHE_BYTES = 120L * 1024 * 1024
		fun normalize(id: String) = org.homemedia.tv.livetv.player.LiveTvPlayerHelper.normalizeUuid(id)
	}
}

/** Routes .m3u8 requests around the cache so live playlists are always fresh. */
@OptIn(UnstableApi::class)
class PlaylistBypassDataSource(private val network: DataSource, private val cached: DataSource) : DataSource {
	private var active: DataSource? = null

	override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
		network.addTransferListener(transferListener)
		cached.addTransferListener(transferListener)
	}

	override fun open(dataSpec: DataSpec): Long {
		val path = dataSpec.uri.path.orEmpty().lowercase()
		val source = if (path.endsWith(".m3u8") || path.endsWith(".m3u")) network else cached
		active = source
		return source.open(dataSpec)
	}

	override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active!!.read(buffer, offset, length)
	override fun getUri() = active?.uri
	override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()
	override fun close() {
		active?.close()
		active = null
	}
}

/** Main-thread [DelayScheduler] for [FocusPrefetcher]. */
class HandlerScheduler(private val handler: android.os.Handler = android.os.Handler(android.os.Looper.getMainLooper())) : DelayScheduler {
	override fun schedule(delayMs: Long, block: () -> Unit): Cancellable {
		val r = Runnable(block)
		handler.postDelayed(r, delayMs)
		return Cancellable { handler.removeCallbacks(r) }
	}
}
