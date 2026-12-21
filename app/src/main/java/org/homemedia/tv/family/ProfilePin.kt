package org.homemedia.tv.family

import android.content.Context
import android.widget.Toast
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.koin.core.context.GlobalContext
import timber.log.Timber

/**
 * Profile PINs on the user picker: after a user is picked (or the app starts into one), Home waits until the PIN
 * is checked. Back goes to the user picker. This guards the TV app's screens, not the user's server token.
 */
object ProfilePin {
	/** Upstream hook (StartupActivity.openNextActivity): true to carry on, false to sign out to the picker. */
	@JvmStatic
	suspend fun gate(context: Context): Boolean {
		val plugin = Family.plugin() ?: return true
		runCatching { plugin.detect() }
		if (!plugin.isPresent) return true
		val status = runCatching { Family.pinStatus() }.getOrNull() ?: return true
		if (!status.enabled || !status.hasPin) return true
		val name = GlobalContext.getOrNull()?.getOrNull<UserRepository>()?.currentUser?.value?.name.orEmpty()
		var message: String? = if (status.lockedForSeconds > 0) Family.lockedText(status.lockedForSeconds) else null
		while (true) {
			val pin = PinPad.ask(context, if (name.isBlank()) "Enter your PIN" else "PIN for $name", message, "Switch user") ?: return false
			val check = runCatching { Family.verify(pin) }.onFailure { Timber.w(it, "PIN check") }.getOrNull()
			when {
				check == null -> {
					Toast.makeText(context, "Couldn't check the PIN with the server", Toast.LENGTH_LONG).show()
					return false
				}
				check.ok -> return true
				check.lockedForSeconds > 0 -> message = Family.lockedText(check.lockedForSeconds)
				else -> message = "That PIN isn't right."
			}
		}
	}

	private suspend fun choose(context: Context, title: String, items: List<String>): Int? =
		kotlinx.coroutines.suspendCancellableCoroutine { cont ->
			var done = false
			val dialog = android.app.AlertDialog.Builder(context)
				.setTitle(title)
				.setItems(items.toTypedArray()) { _, which -> if (!done) { done = true; cont.resumeWith(Result.success(which)) } }
				.setOnCancelListener { if (!done) { done = true; cont.resumeWith(Result.success(null)) } }
				.create()
			cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
			dialog.show()
		}

	/** Settings: set, change or remove this user's PIN. Returns a line to show. */
	suspend fun manage(context: Context): String? {
		val plugin = Family.plugin() ?: return "The server doesn't have the Home Media TV Companion plugin."
		val status = Family.pinStatus() ?: return "Couldn't reach the server."
		if (!status.enabled) return "Profile PINs are switched off on the server."
		var current: String? = null
		if (status.hasPin) {
			val remove = choose(context, "Profile PIN", listOf("Change my PIN", "Remove my PIN")) ?: return null
			current = PinPad.ask(context, "Current PIN") ?: return null
			if (remove == 1) {
				val r = plugin.postFor("Pin/Delete", PinBody.serializer(), PinBody(current = current), PinCheck.serializer())
				return when {
					r == null -> "Couldn't reach the server."
					r.ok -> "PIN removed."
					r.lockedForSeconds > 0 -> Family.lockedText(r.lockedForSeconds)
					else -> "That PIN isn't right."
				}
			}
		}
		val next = PinPad.ask(context, "New PIN", "4 to 8 digits") ?: return null
		if (!LocalPin.valid(next)) return "A PIN is 4 to 8 digits."
		val again = PinPad.ask(context, "New PIN again") ?: return null
		if (again != next) return "The PINs don't match."
		val r = plugin.postFor("Pin/Set", PinBody.serializer(), PinBody(current = current, pin = next), PinCheck.serializer())
		return when {
			r == null -> "Couldn't reach the server."
			r.ok -> "PIN saved. It's asked for when this user is picked."
			r.lockedForSeconds > 0 -> Family.lockedText(r.lockedForSeconds)
			else -> "That PIN isn't right."
		}
	}
}
