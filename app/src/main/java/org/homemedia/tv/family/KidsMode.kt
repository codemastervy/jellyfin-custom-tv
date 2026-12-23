package org.homemedia.tv.family

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.core.context.GlobalContext
import timber.log.Timber

/**
 * Kids Mode on one TV: a simpler Home with the kids libraries, no Settings (and, per the dashboard, no Live TV or
 * Search), and an age limit on playback. Leaving it needs the user's PIN; the PIN hash is kept on the TV so it
 * works offline. This locks the TV app's screens; a separate Jellyfin kids user is the server-enforced option.
 */
object KidsMode {
	private val _active = MutableStateFlow(false)
	val activeFlow: StateFlow<Boolean> = _active.asStateFlow()

	@Volatile private var bypass = false

	private fun prefs(): HomeMediaPreferences? = GlobalContext.getOrNull()?.getOrNull<HomeMediaPreferences>()

	/** Pure: on when this TV switched it on, unless the dashboard switched Kids Mode off (an offline TV stays locked). */
	fun active(local: Boolean, server: FamilySettings?, pluginPresent: Boolean): Boolean =
		local && (!pluginPresent || server?.kidsMode == true)

	@JvmStatic
	fun active(): Boolean {
		val p = prefs() ?: return false
		val on = active(p[HomeMediaPreferences.kidsMode], Family.settings(), Family.plugin()?.isPresent == true)
		if (_active.value != on) _active.value = on
		return on
	}

	/** The dashboard's Kids Mode settings while Kids Mode is on, else null. */
	fun settingsIfActive(): FamilySettings? = if (active()) Family.settings() ?: FamilySettings(kidsMode = true) else null

	private const val FILTER_CHUNK = 500

	/** Pure: the message outside the viewing hours. */
	fun closedText(time: KidsTime): String =
		if (time.opensAt.isEmpty()) "That's all for now." else "That's all for now. You can watch again from ${time.opensAt}."

	private fun lockState(p: HomeMediaPreferences) =
		KidsLock.State(p[HomeMediaPreferences.kidsFails], p[HomeMediaPreferences.kidsLockouts], p[HomeMediaPreferences.kidsLockUntil])

	private fun saveLock(p: HomeMediaPreferences, s: KidsLock.State) {
		p[HomeMediaPreferences.kidsFails] = s.fails
		p[HomeMediaPreferences.kidsLockouts] = s.lockouts
		p[HomeMediaPreferences.kidsLockUntil] = s.lockUntil
	}

	private fun goHome() {
		GlobalContext.getOrNull()?.getOrNull<NavigationRepository>()?.reset(Destinations.home, true)
	}

	/** Settings: switch Kids Mode on (needs the dashboard switch, the HomeMedia theme and a profile PIN). */
	suspend fun enter(context: Context): String? {
		val p = prefs() ?: return null
		if (Family.settings()?.kidsMode != true) return "Kids Mode is switched off on the server."
		if (HomeMediaTheme.active == null) return "Kids Mode needs the Home Media TV theme."
		val status = Family.pinStatus() ?: return "Couldn't reach the server."
		if (!status.hasPin) return "Set a profile PIN first (Profile PIN, above). It's needed to leave Kids Mode."
		val pin = PinPad.ask(context, "Your PIN", "Kids Mode stays on until this PIN is entered.") ?: return null
		val check = Family.verify(pin) ?: return "Couldn't reach the server."
		if (!check.ok) return if (check.lockedForSeconds > 0) Family.lockedText(check.lockedForSeconds) else "That PIN isn't right."
		p[HomeMediaPreferences.kidsPinHash] = withContext(Dispatchers.Default) { LocalPin.hash(pin) }
		saveLock(p, KidsLock.State())
		p[HomeMediaPreferences.kidsMode] = true
		active()
		goHome()
		return null
	}

	/** Top bar: leave Kids Mode with the PIN. */
	suspend fun exit(context: Context) {
		val p = prefs() ?: return
		val hash = p[HomeMediaPreferences.kidsPinHash]
		var message: String? = null
		while (true) {
			val locked = KidsLock.lockedForSeconds(lockState(p), System.currentTimeMillis())
			if (locked > 0) {
				Toast.makeText(context, Family.lockedText(locked), Toast.LENGTH_LONG).show()
				return
			}
			val pin = PinPad.ask(context, "Leave Kids Mode", message ?: "Enter the PIN.") ?: return
			// off the main thread: checking a PIN takes a moment on a TV
			val ok = hash.isNotEmpty() && withContext(Dispatchers.Default) { LocalPin.matches(pin, hash) }
			val next = KidsLock.afterTry(lockState(p), ok, System.currentTimeMillis())
			saveLock(p, next)
			if (ok) {
				p[HomeMediaPreferences.kidsMode] = false
				p[HomeMediaPreferences.kidsPinHash] = ""
				active()
				goHome()
				return
			}
			message = "That PIN isn't right."
		}
	}

	/**
	 * Upstream hook (PlaybackLauncher.launch): while Kids Mode is on, checks the age limit with the server before
	 * playing, then runs [play]. Returns true when it took over the launch.
	 */
	@JvmStatic
	fun intercept(context: Context, items: List<BaseItemDto>, play: Runnable): Boolean {
		if (bypass || items.isEmpty() || !active()) return false
		ProcessLifecycleOwner.get().lifecycleScope.launch {
			val time = runCatching { Family.plugin()?.get("Kids/Time", KidsTime.serializer()) }.getOrNull()
			if (time?.open == false) {
				Toast.makeText(context, closedText(time), Toast.LENGTH_LONG).show()
				return@launch
			}
			val ids = items.map { it.id.toString().replace("-", "") }.distinct()
			val allowed = runCatching {
				// the server answers for 500 at a time (a shuffled library can be longer)
				ids.chunked(FILTER_CHUNK).flatMap { part ->
					Family.plugin()?.postFor("Kids/Filter", IdsBody.serializer(), IdsBody(part), ListSerializer(String.serializer())) ?: error("no answer")
				}
			}.onFailure { Timber.w(it, "Kids Mode check") }.getOrNull()
			if (allowed != null && allowed.toSet().containsAll(ids)) {
				bypass = true
				try {
					play.run()
				} finally {
					bypass = false
				}
			} else {
				Toast.makeText(context, if (allowed == null) "Couldn't check the Kids Mode age limit with the server" else "This is over the Kids Mode age limit", Toast.LENGTH_LONG).show()
			}
		}
		return true
	}
}
