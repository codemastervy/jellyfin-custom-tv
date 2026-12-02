package org.homemedia.tv.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.jellyfin.androidtv.preference.UserPreferences

/** Decides whether the server's screensaver delay replaces the TV's. Pure; unit-tested. */
object ScreensaverRule {
	const val MIN_MINUTES = 1
	const val MAX_MINUTES = 120

	/**
	 * @param current the upstream in-app screensaver timeout now (ms)
	 * @param lastApplied the value this sync last wrote (ms), 0 if never
	 * @return the timeout to write, or null to leave the TV's value
	 */
	fun wantedMs(serverMinutes: Int): Long = serverMinutes.coerceIn(MIN_MINUTES, MAX_MINUTES) * 60_000L

	fun timeoutToApply(serverMinutes: Int, current: Long, lastApplied: Long, allowOverrides: Boolean): Long? {
		val wanted = wantedMs(serverMinutes)
		if (current == wanted) return null
		// someone picked a different delay on this TV since the last sync, and the admin allows that
		if (allowOverrides && lastApplied != 0L && current != lastApplied) return null
		return wanted
	}
}

/**
 * Screensaver "Start after (minutes)" from the TV app dashboard page becomes the upstream in-app
 * screensaver timeout (Settings › Screensaver), unless TV overrides are allowed and this TV chose its own.
 */
class ScreensaverSync(
	private val layout: LayoutRepository,
	private val userPreferences: UserPreferences,
	private val prefs: HomeMediaPreferences,
) {
	fun install(scope: CoroutineScope) {
		layout.layout.onEach { l ->
			val current = userPreferences[UserPreferences.screensaverInAppTimeout]
			val apply = ScreensaverRule.timeoutToApply(l.screensaver.idleMinutes, current, prefs[HomeMediaPreferences.screensaverApplied], l.allowTvOverrides)
			when {
				apply != null -> {
					userPreferences[UserPreferences.screensaverInAppTimeout] = apply
					prefs[HomeMediaPreferences.screensaverApplied] = apply
				}
				// already in sync: remember it, so a later change on the TV counts as the TV's own choice
				current == ScreensaverRule.wantedMs(l.screensaver.idleMinutes) -> prefs[HomeMediaPreferences.screensaverApplied] = current
			}
		}.launchIn(scope)
	}
}
