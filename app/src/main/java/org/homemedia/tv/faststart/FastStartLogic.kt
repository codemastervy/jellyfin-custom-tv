package org.homemedia.tv.faststart

import org.homemedia.tv.plugin.FastStartInfo
import java.net.URI

/** Why a channel does or doesn't start with direct play. */
data class DirectPlayDecision(val direct: Boolean, val reason: String)

/**
 * Decides whether a channel can be played straight from its stream URL on this TV (skipping the
 * server's remux/transcode): HLS or MPEG-TS over http(s), H.264/HEVC video, AAC/AC-3/E-AC-3 audio.
 */
object DirectPlayDecider {
	const val FAILURE_COOLDOWN_MS = 30 * 60 * 1000L

	private val VIDEO = listOf("avc", "h264", "hvc", "hev", "hevc", "h265")
	private val AUDIO = listOf("mp4a", "aac", "ac-3", "ac3", "ec-3", "eac3")

	fun decide(info: FastStartInfo?, enabled: Boolean, now: Long): DirectPlayDecision {
		if (!enabled) return DirectPlayDecision(false, "direct play turned off")
		if (info == null) return DirectPlayDecision(false, "no cached stream info")
		val failedAt = info.lastFailureAt
		if (failedAt != null && now - failedAt < FAILURE_COOLDOWN_MS) return DirectPlayDecision(false, "failed recently")
		val url = info.finalUrl ?: info.url
		val uri = runCatching { URI(url) }.getOrNull() ?: return DirectPlayDecision(false, "bad url")
		if (uri.scheme?.lowercase() !in setOf("http", "https")) return DirectPlayDecision(false, "unsupported protocol")
		val container = containerOf(info)
		if (container == null) return DirectPlayDecision(false, "unsupported container")
		val v = info.videoCodec?.lowercase()
		val a = info.audioCodec?.lowercase()
		if (v == null || VIDEO.none { v.startsWith(it) }) return DirectPlayDecision(false, "video codec ${v ?: "unknown"}")
		if (a != null && AUDIO.none { a.startsWith(it) }) return DirectPlayDecision(false, "audio codec $a")
		return DirectPlayDecision(true, "direct $container")
	}

	/** "hls" or "ts" when the stream is one the TV player handles natively; null otherwise. */
	fun containerOf(info: FastStartInfo): String? {
		val c = info.container?.lowercase()
		val path = runCatching { URI(info.finalUrl ?: info.url).path?.lowercase() }.getOrNull().orEmpty()
		return when {
			c == "hls" || c == "m3u8" || path.endsWith(".m3u8") || path.endsWith(".m3u") -> "hls"
			c == "ts" || c == "mpegts" || path.endsWith(".ts") -> "ts"
			else -> null
		}
	}

	/** Parse an HLS CODECS attribute ("avc1.64001f,mp4a.40.2") into video/audio codecs. */
	fun splitCodecs(codecs: String?): Pair<String?, String?> {
		val parts = codecs?.split(',')?.map { it.trim().lowercase() }.orEmpty()
		val v = parts.firstOrNull { p -> VIDEO.any { p.startsWith(it) } }
		val a = parts.firstOrNull { p -> AUDIO.any { p.startsWith(it) } } ?: parts.firstOrNull { it != v }
		return v to a
	}
}

/**
 * State of one direct-play attempt: success on first frame; fall back to the normal Jellyfin path
 * on any player error or when nothing has rendered within [timeoutMs].
 */
class DirectPlayAttempt(val channelId: String, val startedAt: Long, private val timeoutMs: Long = 8_000) {
	enum class State { Starting, Playing, FellBack }

	var state = State.Starting
		private set

	/** @return true if this event should trigger a fallback now. */
	fun onError(): Boolean = transitionToFallback()

	fun onTick(now: Long): Boolean = if (state == State.Starting && now - startedAt >= timeoutMs) transitionToFallback() else false

	fun onFirstFrame(now: Long): Long? {
		if (state != State.Starting) return null
		state = State.Playing
		return now - startedAt
	}

	private fun transitionToFallback(): Boolean {
		if (state != State.Starting) return false
		state = State.FellBack
		return true
	}
}

/**
 * Per-channel request headers (#EXTVLCOPT user agent / referrer) are only sent to that channel's
 * stream host and hosts it redirects to - never to Jellyfin, logo hosts or other channels.
 */
class HeaderScope(streamUrl: String, private val headers: Map<String, String>) {
	private val allowedHosts = mutableSetOf<String>().apply { hostOf(streamUrl)?.let(::add) }

	@Synchronized
	fun headersFor(url: String): Map<String, String> {
		val host = hostOf(url) ?: return emptyMap()
		return if (host in allowedHosts) headers else emptyMap()
	}

	/** Record a redirect; the target host is allowed only if the source host was. */
	@Synchronized
	fun onRedirect(fromUrl: String, toUrl: String) {
		val from = hostOf(fromUrl) ?: return
		val to = hostOf(toUrl) ?: return
		if (from in allowedHosts) allowedHosts += to
	}

	@Synchronized
	fun allowed(): Set<String> = allowedHosts.toSet()

	companion object {
		fun hostOf(url: String): String? = runCatching { URI(url).host?.lowercase() }.getOrNull()

		/** Scope for cached stream info: the original URL's host plus the host it was seen redirecting to. */
		fun forInfo(info: org.homemedia.tv.plugin.FastStartInfo): HeaderScope = HeaderScope(info.url, info.headers).also { scope ->
			info.finalUrl?.let { scope.onRedirect(info.url, it) }
		}
	}
}

/**
 * Which address to open. The one the stream redirected to skips a round trip, but such links often carry a token that
 * runs out, so it is only used for a short time; after that the channel's own address is asked again.
 */
object StreamAddress {
	const val REDIRECT_LIFE_MS = 10 * 60 * 1000L

	fun of(info: org.homemedia.tv.plugin.FastStartInfo, now: Long): String =
		info.finalUrl?.takeIf { now - info.checkedAt in 0..REDIRECT_LIFE_MS } ?: info.url
}

/** Which channels to keep warm (pre-buffered) on the TV. */
object WarmPlanner {
	const val MAX_WARM = 5

	fun candidates(
		recent: List<String>,
		favourites: List<String>,
		count: Int,
		currentChannelId: String?,
		isDirectPlayable: (String) -> Boolean,
	): List<String> {
		val n = count.coerceIn(0, MAX_WARM)
		val seen = mutableSetOf<String>()
		currentChannelId?.let { seen += key(it) }
		val out = mutableListOf<String>()
		for (id in recent + favourites) {
			if (out.size >= n) break
			if (!seen.add(key(id))) continue
			if (isDirectPlayable(id)) out += id
		}
		return out
	}

	private fun key(id: String) = id.replace("-", "").lowercase()
}

/** Warming is allowed only while the app is in front, not in the screensaver, and the remote was used recently. */
class IdleGate(private val idleLimitMs: Long = 10 * 60 * 1000L) {
	@Volatile var lastInputAt: Long = 0
	@Volatile var foreground: Boolean = false
	@Volatile var screensaver: Boolean = false

	fun onInput(now: Long) {
		lastInputAt = now
	}

	fun canWarm(now: Long): Boolean = foreground && !screensaver && now - lastInputAt < idleLimitMs
}

/** Limits for a pre-buffered channel and the live-edge rule. */
object PreloadPolicy {
	const val MAX_BUFFER_MS = 10_000L
	const val MAX_BYTES = 20L * 1024 * 1024

	/** A warm source may be used only if its live playlist was refreshed within ~2 target durations. */
	fun isFresh(lastPlaylistRefreshAt: Long, now: Long, targetDurationMs: Long): Boolean =
		lastPlaylistRefreshAt > 0 && now - lastPlaylistRefreshAt <= 2 * targetDurationMs.coerceAtLeast(1_000)

	fun withinBudget(bufferedMs: Long, bytes: Long) = bufferedMs < MAX_BUFFER_MS && bytes < MAX_BYTES
}

/** Minimal scheduler abstraction so focus prefetch can be unit-tested without real time. */
interface DelayScheduler {
	fun schedule(delayMs: Long, block: () -> Unit): Cancellable
}

fun interface Cancellable {
	fun cancel()
}

/**
 * Prefetch after a card in Recent/Favourites/mini guide has had focus for [dwellMs]; cancelled as
 * soon as focus moves.
 */
class FocusPrefetcher(
	private val scheduler: DelayScheduler,
	private val dwellMs: Long = 1_000,
	private val prefetch: (channelId: String) -> Cancellable,
) {
	private var pendingTimer: Cancellable? = null
	private var running: Cancellable? = null
	var focusedId: String? = null
		private set

	fun onFocus(channelId: String) {
		if (focusedId == channelId) return
		clear()
		focusedId = channelId
		pendingTimer = scheduler.schedule(dwellMs) {
			if (focusedId == channelId) running = prefetch(channelId)
		}
	}

	fun onFocusLost() {
		clear()
		focusedId = null
	}

	private fun clear() {
		pendingTimer?.cancel()
		pendingTimer = null
		running?.cancel()
		running = null
	}
}
