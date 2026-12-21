package org.homemedia.tv.family

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.plugin.HomeMediaJson
import org.jellyfin.preference.Preference
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** What one sync does: values to apply on this TV, values to send, the new snapshot and push version. */
data class SyncPlan(
	val apply: Map<String, String>,
	val send: Map<String, SyncedValue>,
	val snapshot: Map<String, SyncedValue>,
	val pushVersion: Int,
)

/**
 * Settings sync per user through the plugin (off by default). The Home Media TV settings listed in [registry] go
 * to the user's "all" profile (or "tv" when "Use a TV profile" is on); per key, the newest change wins. Admin
 * defaults fill keys nobody has set; admin pushes are applied once. Device-only state (Kids Mode, caches) never syncs.
 */
object SettingsSyncClient {
	/** Synced settings: key → (preference, default as text). */
	val registry: Map<String, Pair<Preference<*>, String>> = listOf<Preference<*>>(
		HomeMediaPreferences.startScreen, HomeMediaPreferences.numberEntryDelayMs, HomeMediaPreferences.directPlay,
		HomeMediaPreferences.showCountryRowsOnHome, HomeMediaPreferences.slideshowEnabled, HomeMediaPreferences.autoUpdateCheck,
		HomeMediaPreferences.mediaBarLayout, HomeMediaPreferences.mediaBarSource, HomeMediaPreferences.oled,
		HomeMediaPreferences.trailerPreview, HomeMediaPreferences.rowStyles, HomeMediaPreferences.detailStyle,
		HomeMediaPreferences.ratingsOnTv, HomeMediaPreferences.chartRowsOnTv, HomeMediaPreferences.smartSearchOnTv,
		HomeMediaPreferences.ratingScale, HomeMediaPreferences.skipButtonStyle, HomeMediaPreferences.cinemaMode,
		HomeMediaPreferences.dualSubsOnTv, HomeMediaPreferences.recordingsManagerOnTv,
		HomeMediaPreferences.dualSubsSize, HomeMediaPreferences.dualSubsColour, HomeMediaPreferences.dualSubsPlace,
	).associate { it.key to (it to it.defaultValue.toString()) }

	private fun view(reply: SettingsReply, useTv: Boolean): Map<String, SyncedValue> {
		val all = reply.profiles["all"].orEmpty()
		return if (useTv) all + reply.profiles["tv"].orEmpty() else all
	}

	/** Pure: works out one sync. [local] holds this TV's values as text for every registry key. */
	fun plan(
		local: Map<String, String>,
		defaults: Map<String, String>,
		snapshot: Map<String, SyncedValue>,
		reply: SettingsReply,
		useTv: Boolean,
		pushVersion: Int,
		now: Long,
	): SyncPlan {
		val server = view(reply, useTv)
		val first = snapshot.isEmpty()
		val snap = snapshot.toMutableMap()
		val send = mutableMapOf<String, SyncedValue>()
		val apply = mutableMapOf<String, String>()
		for ((key, value) in local) {
			val changed = if (first) value != defaults[key] && server[key] == null else snapshot[key]?.v != null && snapshot[key]!!.v != value
			if (changed) {
				val v = SyncedValue(value, now)
				send[key] = v
				snap[key] = v
			}
		}
		for ((key, value) in local) {
			if (key in send) continue
			val remote = server[key]
			val mine = snap[key]
			if (remote != null) {
				if (remote.t > (mine?.t ?: 0)) {
					if (remote.v != value) apply[key] = remote.v
					snap[key] = remote
				}
			} else if ((mine?.t ?: 0L) == 0L) {
				val d = reply.defaults[key]
				if (d != null && d != value) apply[key] = d
				snap[key] = SyncedValue(d ?: value, 0)
			}
		}
		var version = pushVersion
		for (push in reply.pushes.sortedBy { it.version }) {
			if (push.version <= pushVersion) continue
			for ((key, value) in push.values) {
				if (key !in local) continue
				apply[key] = value
				val v = SyncedValue(value, now)
				snap[key] = v
				send[key] = v
			}
			version = maxOf(version, push.version)
		}
		return SyncPlan(apply, send, snap, version)
	}

	private val snapshotSerializer = MapSerializer(String.serializer(), SyncedValue.serializer())

	@Suppress("UNCHECKED_CAST")
	private fun read(prefs: HomeMediaPreferences, pref: Preference<*>): String = prefs[pref as Preference<Any>].toString()

	@Suppress("UNCHECKED_CAST")
	private fun write(prefs: HomeMediaPreferences, pref: Preference<*>, value: String) {
		when (pref.defaultValue) {
			is Boolean -> prefs[pref as Preference<Boolean>] = value.toBooleanStrictOrNull() ?: return
			is Int -> prefs[pref as Preference<Int>] = value.toIntOrNull() ?: return
			is Long -> prefs[pref as Preference<Long>] = value.toLongOrNull() ?: return
			is String -> prefs[pref as Preference<String>] = value
		}
	}

	/** One sync with the server; quiet when it's off or the server can't be reached. */
	suspend fun sync() {
		if (Family.settings()?.settingsSync != true) return
		val koin = GlobalContext.getOrNull() ?: return
		val prefs = koin.get<HomeMediaPreferences>()
		val plugin = Family.plugin() ?: return
		val reply = plugin.get("Settings", SettingsReply.serializer()) ?: return
		val local = registry.mapValues { (_, p) -> read(prefs, p.first) }
		val defaults = registry.mapValues { it.value.second }
		val snapshot = runCatching { HomeMediaJson.decodeFromString(snapshotSerializer, prefs[HomeMediaPreferences.syncSnapshot]) }.getOrDefault(emptyMap())
		val useTv = prefs[HomeMediaPreferences.syncUseTvProfile]
		val plan = plan(local, defaults, snapshot, reply, useTv, prefs[HomeMediaPreferences.syncPushVersion], System.currentTimeMillis())
		for ((key, value) in plan.apply) registry[key]?.let { write(prefs, it.first, value) }
		if (plan.send.isNotEmpty()) {
			val ok = plugin.post("Settings", SettingsBody.serializer(), SettingsBody(if (useTv) "tv" else "all", plan.send))
			if (!ok) {
				Timber.w("Settings sync: send failed; trying again next time")
				return
			}
		}
		prefs[HomeMediaPreferences.syncSnapshot] = HomeMediaJson.encodeToString(snapshotSerializer, plan.snapshot)
		prefs[HomeMediaPreferences.syncPushVersion] = plan.pushVersion
	}
}
