package org.homemedia.tv.family

import android.app.Activity
import android.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.builtins.ListSerializer
import timber.log.Timber
import kotlin.coroutines.resume

/** Server messages and settings sync while the main screen is open: on each resume, then every 2 minutes; a changed setting is sent after 5 s. */
object FamilyRuntime {
	private const val INTERVAL_MS = 120_000L
	private const val SYNC_DELAY_MS = 5_000L
	private var job: Job? = null
	private var syncJob: Job? = null
	private val shown = mutableSetOf<String>()
	private var listening = false

	// held strongly: SharedPreferences keeps only weak references to its listeners
	private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
		val synced = key != null && (key in SettingsSyncClient.registry || "up.$key" in SettingsSyncClient.registry)
		if (!synced || SettingsSyncClient.applying || Family.settings()?.settingsSync != true) return@OnSharedPreferenceChangeListener
		// a setting changed on this TV: send it after 5 s (more changes in that time go together)
		syncJob?.cancel()
		syncJob = androidx.lifecycle.ProcessLifecycleOwner.get().lifecycleScope.launch {
			delay(SYNC_DELAY_MS)
			runCatching { SettingsSyncClient.sync() }.onFailure { Timber.w(it, "Settings sync") }
		}
	}

	private fun listen(activity: Activity) {
		if (listening) return
		listening = true
		val app = activity.applicationContext
		app.getSharedPreferences("homemedia", android.content.Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(listener)
		androidx.preference.PreferenceManager.getDefaultSharedPreferences(app).registerOnSharedPreferenceChangeListener(listener)
	}

	/** Called from HomeMediaActivityWatcher when the main activity resumes. */
	fun onMainResumed(activity: Activity) {
		val owner = activity as? LifecycleOwner ?: return
		listen(activity)
		job?.cancel()
		job = owner.lifecycleScope.launch {
			KidsMode.active()
			while (isActive && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
				runCatching { SettingsSyncClient.sync() }.onFailure { Timber.w(it, "Settings sync") }
				runCatching { showMessages(activity) }.onFailure { Timber.w(it, "Server messages") }
				delay(INTERVAL_MS)
			}
		}
	}

	private suspend fun showMessages(activity: Activity) {
		if (Family.settings()?.serverMessages != true) return
		val plugin = Family.plugin() ?: return
		val messages = plugin.get("Messages", ListSerializer(TvMessage.serializer())).orEmpty()
		for (m in messages) {
			if (!shown.add(m.id)) continue
			try {
				show(activity, m)
			} catch (e: kotlinx.coroutines.CancellationException) {
				shown.remove(m.id) // the screen went away before it was read: show it again next time
				throw e
			}
			plugin.post("Messages/${m.id}/Seen", IdsBody.serializer(), IdsBody())
		}
	}

	private suspend fun show(activity: Activity, m: TvMessage) = suspendCancellableCoroutine<Unit> { cont ->
		val title = m.title.ifBlank {
			when (m.severity) {
				"urgent" -> "Urgent message"
				"warning" -> "Warning"
				else -> "Message"
			}
		}
		val dialog = AlertDialog.Builder(activity)
			.setTitle(title)
			.setMessage(m.text)
			.setPositiveButton(android.R.string.ok, null)
			.setOnDismissListener { if (cont.isActive) cont.resume(Unit) }
			.create()
		cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
		dialog.show()
	}
}
