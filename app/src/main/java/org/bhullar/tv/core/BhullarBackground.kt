package org.bhullar.tv.core

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.bhullar.tv.faststart.WarmManager
import org.bhullar.tv.livetv.RecentChannelsStore
import org.bhullar.tv.plugin.Heartbeat
import org.bhullar.tv.plugin.PluginClient
import org.bhullar.tv.plugin.RecentList
import org.jellyfin.androidtv.BuildConfig
import timber.log.Timber

/**
 * Plugin sync while signed in: Recent channels (merge on start, push on change) and the 60 s
 * heartbeat (warm channels + bandwidth) while the app is in front. Nothing runs without the plugin.
 */
class BhullarBackground(
	private val context: Context,
	private val session: BhullarSession,
	private val plugin: PluginClient,
	private val recent: RecentChannelsStore,
	private val warm: WarmManager,
	private val updates: org.bhullar.tv.update.UpdateManager,
) {
	private var heartbeat: Job? = null
	private var push: Job? = null

	fun install() {
		session.onSessionReady { onReady() }
	}

	private suspend fun onReady() {
		checkForUpdate()
		if (!plugin.isPresent) return
		plugin.get("Recent", RecentList.serializer())?.let { recent.merge(it.channels) }
		push?.cancel()
		push = recent.channels.drop(1).onEach { list ->
			if (plugin.isPresent) plugin.post("Recent", RecentList.serializer(), RecentList(list.take(RecentChannelsStore.LIMIT)))
		}.launchIn(session.scope)
		heartbeat?.cancel()
		heartbeat = session.scope.launch {
			while (isActive) {
				if (warm.gate.foreground && plugin.isPresent) {
					val beat = Heartbeat(
						deviceId = deviceId(),
						deviceName = Build.MODEL ?: "TV",
						appVersion = BuildConfig.VERSION_NAME,
						warmChannels = warm.warmChannelIds(),
						warmBytesPerSecond = warm.takeBytesPerSecond(),
						watchingChannelId = warm.currentChannelId,
					)
					runCatching { plugin.post("Heartbeat", Heartbeat.serializer(), beat) }.onFailure { Timber.w(it, "heartbeat") }
				}
				delay(HEARTBEAT_MS)
			}
		}
	}

	/** Daily automatic update check; a short notice points to Settings › Bhullar TV. */
	private suspend fun checkForUpdate() {
		val offer = runCatching { updates.check(manual = false) }.getOrNull() ?: return
		kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
			android.widget.Toast.makeText(
				context,
				"Bhullar TV ${offer.version} is available – Settings › Bhullar TV › Check for updates",
				android.widget.Toast.LENGTH_LONG,
			).show()
		}
	}

	private fun deviceId(): String = context.getSharedPreferences("bhullar", Context.MODE_PRIVATE).let { p ->
		p.getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("device_id", it).apply() }
	}

	companion object {
		const val HEARTBEAT_MS = 60_000L
	}
}
