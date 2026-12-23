package org.homemedia.tv.faststart

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.homemedia.tv.core.LayoutRepository
import org.jellyfin.androidtv.data.compat.StreamInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.PlayMethod
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.util.UUID

/** StreamInfo for a channel played straight from its stream URL; carries the ready Media3 source. */
class DirectStreamInfo(val exoSource: MediaSource, val channelId: String) : StreamInfo()

/**
 * The seam between upstream PlaybackController (Live TV branch of playInternal) and HomeMedia fast start.
 * Upstream calls [start]; we either hand back a [DirectStreamInfo] or run the unchanged upstream path.
 */
object HomeMediaLiveStart : KoinComponent {
	private val repository by inject<FastStartRepository>()
	private val layoutRepository by inject<LayoutRepository>()
	private val warm by inject<WarmManager>()
	private val handler = Handler(Looper.getMainLooper())
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

	/** Max time to wait for stream info before giving up and using the server path. */
	private const val INFO_TIMEOUT_MS = 1_500L

	/** The start that is still looking up its stream; a newer start or a stop cancels it. */
	private var pending: kotlinx.coroutines.Job? = null
	private var postedFallback: Runnable? = null
	private var attempt: DirectPlayAttempt? = null
	private var onFallback: Runnable? = null
	private var requestedAt = 0L
	private var requestedDirect = false
	private var requestedChannel: String? = null

	@JvmStatic
	fun start(owner: LifecycleOwner, item: BaseItemDto, direct: java.util.function.Consumer<StreamInfo>, upstream: Runnable) {
		cancelWatchdog()
		cancelPending()
		requestedAt = SystemClock.uptimeMillis()
		requestedChannel = item.id.toString()
		requestedDirect = false
		val enabled = runCatching { layoutRepository.effective.directPlay }.getOrDefault(true)
		// stall recovery asked for the server path for this channel's next start
		val serverOnce = org.homemedia.tv.livetv.timeshift.LiveTvExtras.serverOnceFor == item.id.toString()
		if (serverOnce) org.homemedia.tv.livetv.timeshift.LiveTvExtras.serverOnceFor = null
		if (!enabled || serverOnce) {
			upstream.run()
			return
		}
		pending = owner.lifecycleScope.launch {
			val info = withTimeoutOrNull(INFO_TIMEOUT_MS) { repository.get(item.id) } ?: repository.cached(item.id.toString())
			val decision = DirectPlayDecider.decide(info, enabled, System.currentTimeMillis())
			Timber.i("HomeMedia fast start ${item.name}: ${decision.reason}")
			if (!decision.direct || info == null) {
				upstream.run()
				return@launch
			}
			val source = runCatching {
				warm.takeWarm(item.id.toString()) ?: createSource(info, warm.cachingFactory(HeaderScope.forInfo(info)))
			}.onFailure { Timber.w(it, "direct source") }.getOrNull()
			if (source == null) {
				upstream.run()
				return@launch
			}
			requestedDirect = true
			warm.currentChannelId = item.id.toString()
			val now = SystemClock.uptimeMillis()
			attempt = DirectPlayAttempt(item.id.toString(), now, fallbackMs())
			onFallback = upstream
			handler.postDelayed(watchdog, 500)
			direct.accept(buildStreamInfo(item, info, source))
		}
	}

	/** "Fall back to the server after (seconds)" from the TV app dashboard page: 3-30 s, default 8 s. */
	private fun fallbackMs(): Long = layoutRepository.effective.layout.fastStart.warmupTimeoutSeconds.coerceIn(3, 30) * 1000L

	private val watchdog = object : Runnable {
		override fun run() {
			val a = attempt ?: return
			if (a.onTick(SystemClock.uptimeMillis())) fallBack("no picture in time")
			else if (a.state == DirectPlayAttempt.State.Starting) handler.postDelayed(this, 500)
		}
	}

	/** Called by PlaybackController when the player reports an error. True = handled (we fell back). */
	@JvmStatic
	fun onPlayerError(): Boolean {
		val a = attempt ?: return false
		if (!a.onError()) return false
		fallBack("player error")
		return true
	}

	/** Called while playing; marks the first frame. */
	@JvmStatic
	fun onPlaying() {
		val a = attempt
		if (a != null) {
			a.onFirstFrame(SystemClock.uptimeMillis())?.let { ms ->
				Timber.i("HomeMedia direct play started in $ms ms")
				scope.launch { repository.reportStart(a.channelId, true, ms) }
			}
			attempt = null
			cancelWatchdog()
		} else if (requestedChannel != null && !requestedDirect) {
			val ms = SystemClock.uptimeMillis() - requestedAt
			val channel = requestedChannel!!
			requestedChannel = null
			Timber.i("HomeMedia server path started in $ms ms")
			scope.launch { repository.reportStart(channel, false, ms) }
		}
		if (requestedDirect) requestedChannel = null
	}

	/** Last start time per method, for the settings screen / FASTSTART.md measurements. */
	private fun fallBack(reason: String) {
		val a = attempt
		Timber.w("HomeMedia direct play fell back: $reason")
		cancelWatchdog()
		attempt = null
		requestedDirect = false
		if (a != null) scope.launch { repository.markFailed(a.channelId) }
		onFallback?.let { r ->
			onFallback = null
			postedFallback = r
			handler.post(r)
		}
	}

	/** Zapping quickly or leaving the player: an earlier channel must not start afterwards. */
	private fun cancelPending() {
		pending?.cancel()
		pending = null
		postedFallback?.let(handler::removeCallbacks)
		postedFallback = null
	}

	@JvmStatic
	fun stop() {
		cancelWatchdog()
		cancelPending()
		attempt = null
		onFallback = null
	}

	private fun cancelWatchdog() = handler.removeCallbacks(watchdog)

	@OptIn(UnstableApi::class)
	fun createSource(info: org.homemedia.tv.plugin.FastStartInfo, dataSource: androidx.media3.datasource.DataSource.Factory): MediaSource {
		val url = StreamAddress.of(info, System.currentTimeMillis())
		val mediaItem = MediaItem.Builder().setUri(url).build()
		return when (DirectPlayDecider.containerOf(info)) {
			"ts" -> ProgressiveMediaSource.Factory(dataSource).createMediaSource(mediaItem)
			else -> HlsMediaSource.Factory(dataSource).setAllowChunklessPreparation(true).createMediaSource(mediaItem)
		}
	}

	private fun buildStreamInfo(item: BaseItemDto, info: org.homemedia.tv.plugin.FastStartInfo, source: MediaSource): StreamInfo {
		val mediaSourceId = item.id.toString().replace("-", "")
		return DirectStreamInfo(source, item.id.toString()).apply {
			itemId = item.id
			mediaUrl = info.finalUrl ?: info.url
			playMethod = PlayMethod.DIRECT_PLAY
			container = info.container
			playSessionId = UUID.randomUUID().toString().replace("-", "")
			mediaSource = MediaSourceInfo(
				protocol = MediaProtocol.HTTP,
				id = mediaSourceId,
				path = null,
				type = MediaSourceType.DEFAULT,
				container = info.container,
				isRemote = true,
				readAtNativeFramerate = false,
				ignoreDts = false,
				ignoreIndex = false,
				genPtsInput = false,
				supportsTranscoding = false,
				supportsDirectStream = false,
				supportsDirectPlay = true,
				isInfiniteStream = true,
				useMostCompatibleTranscodingProfile = false,
				requiresOpening = false,
				requiresClosing = false,
				requiresLooping = false,
				supportsProbing = false,
				mediaStreams = emptyList(),
				hasSegments = false,
				transcodingSubProtocol = org.jellyfin.sdk.model.api.MediaStreamProtocol.HTTP,
			)
		}
	}
}
