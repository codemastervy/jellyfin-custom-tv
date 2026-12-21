package org.homemedia.tv.livetv.timeshift

/**
 * Notices a live channel that stopped moving after it had started: [stallMs] of buffering, or the position not
 * advancing, while it should be playing. First it re-prepares at the live edge on the same path; if that hasn't
 * helped within [retryMs], it falls back to the Jellyfin path. At most [maxRecoveries] in [windowMs], then it gives
 * up once (the player shows its error). Paused playback is never a stall. Pure, so it's tested.
 */
class StallWatchdog(
	private val stallMs: Long = 8_000,
	private val retryMs: Long = 10_000,
	private val maxRecoveries: Int = 3,
	private val windowMs: Long = 600_000,
) {
	enum class Action { NONE, REPREPARE, FALLBACK, GIVE_UP }

	private var started = false
	private var lastPosition = -1L
	private var stuckSince = -1L
	private var reprepareAt = -1L
	private var gaveUp = false
	private val recoveries = ArrayDeque<Long>()

	val recoveryCount: Int get() = recoveries.size

	/** A new start (or the fallback started): keep the recovery history, forget the stall. */
	fun reset() {
		started = false
		lastPosition = -1L
		stuckSince = -1L
		reprepareAt = -1L
	}

	fun tick(now: Long, positionMs: Long, wantsToPlay: Boolean, buffering: Boolean, playing: Boolean): Action {
		if (gaveUp) return Action.NONE
		if (playing && positionMs > 0) started = true
		if (!started || !wantsToPlay) {
			stuckSince = -1L
			lastPosition = positionMs
			return Action.NONE
		}
		val moving = playing && !buffering && positionMs != lastPosition
		lastPosition = positionMs
		if (moving) {
			stuckSince = -1L
			reprepareAt = -1L
			return Action.NONE
		}
		if (stuckSince < 0) stuckSince = now
		while (recoveries.isNotEmpty() && now - recoveries.first() > windowMs) recoveries.removeFirst()
		if (reprepareAt >= 0) {
			if (now - reprepareAt < retryMs) return Action.NONE
			reprepareAt = -1L
			stuckSince = now
			return record(now, Action.FALLBACK)
		}
		if (now - stuckSince < stallMs) return Action.NONE
		val action = record(now, Action.REPREPARE)
		if (action == Action.REPREPARE) reprepareAt = now
		return action
	}

	private fun record(now: Long, action: Action): Action {
		if (recoveries.size >= maxRecoveries) {
			gaveUp = true
			return Action.GIVE_UP
		}
		recoveries.addLast(now)
		return action
	}
}
