package org.homemedia.tv.livetv.timeshift

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.player.PlayerSettings
import org.homemedia.tv.plugin.PluginClient
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Live TV extras for channels played straight from their stream: pause and rewind (a local buffer of the channel's
 * HLS segments) and automatic stall recovery. Both are off by default and switched on on the dashboard.
 */
@OptIn(UnstableApi::class)
object LiveTvExtras {
	private const val TICK_MS = 1_000L
	private const val SEEK_MS = 10_000L

	private val handler by lazy { Handler(Looper.getMainLooper()) }
	private var cache: SimpleCache? = null
	private var player: ExoPlayer? = null
	private var restartViaServer: Runnable? = null
	private var context: Context? = null
	private var watchdog = StallWatchdog()
	private var channelId: String? = null

	/** Server-path fallback hook: the next start of this channel skips direct play (set by stall recovery). */
	@Volatile var serverOnceFor: String? = null

	private fun settings(): PlayerSettings? {
		val koin = GlobalContext.getOrNull() ?: return null
		if (koin.getOrNull<PluginClient>()?.isPresent != true) return null
		return koin.getOrNull<LayoutRepository>()?.cached()?.player
	}

	/** Pure: whether a feature applies on this TV. */
	fun on(server: Boolean?, local: Boolean) = server == true && local

	@JvmStatic
	fun timeshiftOn(): Boolean {
		val p = GlobalContext.getOrNull()?.getOrNull<HomeMediaPreferences>() ?: return false
		return on(settings()?.timeshift, p[HomeMediaPreferences.timeshiftOnTv])
	}

	@JvmStatic
	fun stallRecoveryOn(): Boolean {
		val p = GlobalContext.getOrNull()?.getOrNull<HomeMediaPreferences>() ?: return false
		return on(settings()?.stallRecovery, p[HomeMediaPreferences.stallRecoveryOnTv])
	}

	private fun cacheFor(ctx: Context): SimpleCache = cache ?: synchronized(this) {
		cache ?: run {
			val mb = (settings()?.timeshiftCacheMb ?: 1024).coerceIn(256, 8192)
			SimpleCache(File(ctx.cacheDir, "homemedia-timeshift"), LeastRecentlyUsedCacheEvictor(mb * 1024L * 1024L), StandaloneDatabaseProvider(ctx))
				.also { cache = it }
		}
	}

	/**
	 * The data source for a direct-play channel when pause and rewind are on: playlists from the network with the
	 * older segments kept, segments through the timeshift cache. Null when it's off (the normal path is used).
	 */
	fun factoryOrNull(ctx: Context, network: DataSource.Factory): DataSource.Factory? {
		if (!timeshiftOn()) return null
		return factory(ctx, network, maxSeconds = ((settings()?.timeshiftMinutes ?: 30).coerceIn(1, 120) * 60).toDouble())
	}

	/** Also used by the device tests with their own cache folder. */
	fun factory(ctx: Context, network: DataSource.Factory, maxSeconds: Double, cache: SimpleCache = cacheFor(ctx)): DataSource.Factory {
		val playlists = ConcurrentHashMap<String, TimeshiftPlaylist>()
		val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
			.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
		return DataSource.Factory { TimeshiftDataSource(network.createDataSource(), cached.createDataSource(), playlists, maxSeconds) }
	}

	/** Upstream hook (PlaybackController.onPrepared, Live TV): watch this player. [restart] restarts the channel. */
	@JvmStatic
	fun attach(ctx: Context, exoPlayer: ExoPlayer?, itemId: String?, restart: Runnable) {
		if (exoPlayer == null) return
		if (channelId != itemId) watchdog = StallWatchdog()
		watchdog.reset()
		player = exoPlayer
		channelId = itemId
		restartViaServer = restart
		context = ctx.applicationContext
		handler.removeCallbacks(tick)
		if (stallRecoveryOn()) handler.postDelayed(tick, TICK_MS)
	}

	/** Upstream hook (PlaybackController.stop). */
	@JvmStatic
	fun detach() {
		handler.removeCallbacks(tick)
		player = null
		restartViaServer = null
	}

	private val tick = object : Runnable {
		override fun run() {
			val p = player ?: return
			val action = watchdog.tick(
				SystemClock.uptimeMillis(),
				p.currentPosition,
				wantsToPlay = p.playWhenReady,
				buffering = p.playbackState == Player.STATE_BUFFERING,
				playing = p.isPlaying,
			)
			when (action) {
				StallWatchdog.Action.NONE -> Unit
				StallWatchdog.Action.REPREPARE -> {
					Timber.w("Live TV stalled: re-preparing at the live edge")
					runCatching { p.seekToDefaultPosition(); p.prepare(); p.play() }
				}
				StallWatchdog.Action.FALLBACK -> {
					Timber.w("Live TV still stalled: falling back to the server path")
					serverOnceFor = channelId
					toast("The channel stalled, so it's restarting through the server")
					restartViaServer?.let { handler.post(it) }
				}
				StallWatchdog.Action.GIVE_UP -> {
					Timber.w("Live TV stalled too often: stopping recovery")
					toast("The channel keeps stalling")
				}
			}
			if (player === p) handler.postDelayed(this, TICK_MS)
		}
	}

	private fun toast(text: String) {
		context?.let { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }
	}

	/** Pure: where a rewind or fast-forward lands, within the buffered window [0, duration]. */
	fun seekTarget(position: Long, duration: Long, deltaMs: Long): Long =
		(position + deltaMs).coerceIn(0, if (duration > 0) duration else position)

	/** Pure: "1:05 behind live". */
	fun behindText(behindMs: Long): String {
		val s = (behindMs / 1000).coerceAtLeast(0)
		return if (s < 5) "Live" else "%d:%02d behind live".format(s / 60, s % 60)
	}

	/**
	 * LiveTvPlayerHelper asks this first: Play/Pause, Rewind and Fast-forward on the remote while pause and rewind
	 * are on. True when handled.
	 */
	fun onKey(event: KeyEvent): Boolean {
		if (event.action != KeyEvent.ACTION_DOWN || !timeshiftOn()) return false
		val p = player ?: return false
		if (!p.isCurrentMediaItemLive) return false
		when (event.keyCode) {
			KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (p.playWhenReady) p.pause() else p.play()
			KeyEvent.KEYCODE_MEDIA_PAUSE -> p.pause()
			KeyEvent.KEYCODE_MEDIA_PLAY -> p.play()
			KeyEvent.KEYCODE_MEDIA_REWIND -> p.seekTo(seekTarget(p.currentPosition, p.duration, -SEEK_MS))
			KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
				val target = seekTarget(p.currentPosition, p.duration, SEEK_MS)
				if (p.duration > 0 && p.duration - target < SEEK_MS) p.seekToDefaultPosition() else p.seekTo(target)
			}
			else -> return false
		}
		val behind = if (p.duration > 0) p.duration - p.currentPosition else 0
		toast(if (!p.playWhenReady) "Paused · ${behindText(behind)}" else behindText(behind))
		return true
	}
}
