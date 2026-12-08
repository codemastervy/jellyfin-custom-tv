package org.homemedia.tv.dvdmenu

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import timber.log.Timber
import java.util.UUID

/**
 * The bridge between a disc menu session and the app's normal video player while a title from the disc plays.
 * The player reports its real position here (hooks in PlaybackController / CustomPlaybackOverlayFragment, see
 * CUSTOMIZATIONS.md); this sends it to the server at the disc's sync points, so the server's libdvdnav follows the
 * movie (cell commands, end of title), and closes the player when the disc leaves the title.
 */
class DvdMenuPlayback(private val client: DvdMenuClient, private val videoQueueManager: VideoQueueManager) {
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private val main = Handler(Looper.getMainLooper())

	@Volatile var sessionId: String? = null
		private set
	@Volatile var playing: DvdPlay? = null
		private set
	/** The last state the server sent after a report from the player, for the menu screen to pick up. */
	@Volatile var latest: DvdState? = null
	@Volatile var stoppedAtTicks: Long? = null
		private set
	@Volatile var menuRequested = false
		private set
	/** The server moved on by itself (from a progress report): nothing more to tell it, show [latest]. */
	@Volatile var movedOn = false
		private set
	private var lastSync = -1L
	private var lastReportAt = 0L
	private var lastTicks = -1L
	private var lastAt = 0L
	private var closer: Runnable? = null

	fun begin(session: String, play: DvdPlay) {
		sessionId = session
		playing = play
		stoppedAtTicks = null
		menuRequested = false
		movedOn = false
		latest = null
		lastSync = play.startTicks
		lastReportAt = 0
		lastTicks = -1
		videoQueueManager.setDiscStreams(play.audioStreamIndex, play.subtitleStreamIndex)
	}

	/** The menu screen took the result of this title. */
	fun finish() {
		playing = null
		stoppedAtTicks = null
		menuRequested = false
		videoQueueManager.setDiscStreams(null, null)
	}

	fun end() {
		finish()
		sessionId = null
	}

	val active get() = playing != null

	/** Ends a server session without waiting (screen closed). */
	fun closeQuietly(id: String) {
		scope.launch { runCatching { client.close(id) } }
	}

	private fun isOurs(itemId: UUID?) = itemId != null && playing?.itemId?.let { normalize(it) } == normalize(itemId.toString())

	/** Player position (main thread, frequent). */
	fun onPosition(itemId: UUID?, positionMs: Long) {
		val p = playing ?: return
		if (!isOurs(itemId) || stoppedAtTicks != null) return
		val ticks = positionMs * 10_000
		val now = System.currentTimeMillis()
		// a jump the player made (seek, chapter skip): tell the server at once so libdvdnav re-anchors
		val expected = if (lastTicks < 0) ticks else lastTicks + (now - lastAt) * 10_000
		val seek = lastTicks >= 0 && kotlin.math.abs(ticks - expected) > 30_000_000
		lastTicks = ticks
		lastAt = now
		val due = p.syncTicks.filter { it in (lastSync + 1)..ticks }.maxOrNull()
		when {
			seek -> { lastSync = p.syncTicks.filter { it <= ticks }.maxOrNull() ?: -1; report("seek", ticks) }
			due != null -> { lastSync = due; report("progress", ticks) }
			now - lastReportAt > 10_000 -> report("progress", ticks)
		}
	}

	/** Player stopped (end of the title, Back, or after Menu). */
	fun onStopped(itemId: UUID?, positionMs: Long) {
		if (!isOurs(itemId)) return
		stoppedAtTicks = positionMs * 10_000
	}

	/** The player screen is open: [close] closes it (when the disc moves on without the player). */
	fun attach(close: Runnable?) { closer = close }

	/** Menu / Guide / long-press Back in the player. Returns true when the key was taken. */
	fun onPlayerKey(keyCode: Int, repeatCount: Int): Boolean {
		if (!active || DvdMenuKeyMap.mapPlaying(keyCode, repeatCount) == null) return false
		menuRequested = true
		closer?.run()
		return true
	}

	/** What the menu screen tells the server when the player has closed. */
	fun resultEvent(): DvdSync? {
		val p = playing ?: return null
		if (movedOn) return null
		val pos = stoppedAtTicks ?: lastTicks.coerceAtLeast(p.startTicks)
		val event = when {
			menuRequested -> "menu"
			p.endTicks > 0 && pos >= p.endTicks - 30_000_000 -> "ended"
			else -> "stopped"
		}
		return DvdSync(event, itemId = p.itemId, positionTicks = pos)
	}

	private fun report(event: String, ticks: Long) {
		val id = sessionId ?: return
		val p = playing ?: return
		lastReportAt = System.currentTimeMillis()
		scope.launch {
			val st = try { client.sync(id, DvdSync(event, itemId = p.itemId, positionTicks = ticks)) } catch (e: DvdMenuClient.Gone) { null }
			if (st == null) return@launch
			latest = st
			val stillOurs = st.mode == "play" && st.play?.itemId?.let(::normalize) == normalize(p.itemId)
			if (!stillOurs && playing === p) {
				// the disc left this title mid-movie (a cell command, a jump): back to the menu screen, which shows `latest`
				Timber.i("DVD menu: the disc left title %d at %d", p.ttn, ticks)
				stoppedAtTicks = ticks
				movedOn = true
				main.post { closer?.run() }
			}
		}
	}

	companion object {
		fun normalize(id: String) = id.replace("-", "").lowercase()

		/** Set by the Koin module; the upstream Java hooks reach the instance through this. */
		@Volatile var instance: DvdMenuPlayback? = null

		@JvmStatic fun hookPosition(itemId: UUID?, positionMs: Long) { instance?.onPosition(itemId, positionMs) }
		@JvmStatic fun hookStopped(itemId: UUID?, positionMs: Long) { instance?.onStopped(itemId, positionMs) }
		@JvmStatic fun hookKey(keyCode: Int, repeatCount: Int): Boolean = instance?.onPlayerKey(keyCode, repeatCount) ?: false
		@JvmStatic fun hookAttach(close: Runnable?) { instance?.attach(close) }
	}
}
