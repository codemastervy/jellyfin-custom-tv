package org.homemedia.tv.family

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.HomeMediaSession
import org.homemedia.tv.plugin.HomeMediaJson
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.preference.Preference
import org.jellyfin.preference.store.PreferenceStore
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
 * Settings sync per user through the plugin (off by default). The settings listed in [registry] (Home Media TV's,
 * plus upstream's subtitle look and skip actions) go
 * to the user's "all" profile (or "tv" when "Use a TV profile" is on); per key, the newest change wins. Admin
 * defaults fill keys nobody has set; admin pushes are applied once. Device-only state (Kids Mode, caches) never syncs.
 */
object SettingsSyncClient {
	/** Where a synced setting lives: this app's own settings, or upstream's user settings (keys start with "up."). */
	enum class Store { HOME_MEDIA, UPSTREAM }

	private val homeMedia = listOf<Preference<*>>(
		HomeMediaPreferences.startScreen, HomeMediaPreferences.numberEntryDelayMs, HomeMediaPreferences.directPlay,
		HomeMediaPreferences.showCountryRowsOnHome, HomeMediaPreferences.slideshowEnabled, HomeMediaPreferences.autoUpdateCheck,
		HomeMediaPreferences.mediaBarLayout, HomeMediaPreferences.mediaBarSource, HomeMediaPreferences.oled,
		HomeMediaPreferences.trailerPreview, HomeMediaPreferences.rowStyles, HomeMediaPreferences.detailStyle,
		HomeMediaPreferences.ratingsOnTv, HomeMediaPreferences.chartRowsOnTv, HomeMediaPreferences.smartSearchOnTv,
		HomeMediaPreferences.ratingScale, HomeMediaPreferences.skipButtonStyle, HomeMediaPreferences.cinemaMode,
		HomeMediaPreferences.dualSubsOnTv, HomeMediaPreferences.recordingsManagerOnTv,
		HomeMediaPreferences.dualSubsSize, HomeMediaPreferences.dualSubsColour, HomeMediaPreferences.dualSubsPlace,
	)

	/** Upstream's subtitle look and skip actions. */
	private val upstream = listOf<Preference<*>>(
		UserPreferences.subtitlesTextSize, UserPreferences.subtitlesTextColor, UserPreferences.subtitlesBackgroundColor,
		UserPreferences.subtitleTextStrokeColor, UserPreferences.subtitlesTextWeight, UserPreferences.subtitlesOffsetPosition,
		UserPreferences.mediaSegmentActions,
	)

	/** Synced settings: key → (store, preference, default as text). */
	val registry: Map<String, Triple<Store, Preference<*>, String>> =
		homeMedia.associate { it.key to Triple(Store.HOME_MEDIA, it, it.defaultValue.toString()) } +
			upstream.associate { "up." + it.key to Triple(Store.UPSTREAM, it, it.defaultValue.toString()) }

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

	/**
	 * Pure: the snapshot to start from when another user signed in on this TV. What is on the TV now was somebody
	 * else's choice, so nothing counts as changed (and gets sent); the new user's own values and the admin defaults win.
	 */
	fun snapshotForNewUser(local: Map<String, String>): Map<String, SyncedValue> = local.mapValues { SyncedValue(it.value, 0) }

	private val versionsSerializer = MapSerializer(String.serializer(), Int.serializer())
	private val snapshotSerializer = MapSerializer(String.serializer(), SyncedValue.serializer())

	@Suppress("UNCHECKED_CAST")
	private fun read(prefs: PreferenceStore<*, *>, pref: Preference<*>): String = prefs[pref as Preference<Any>].toString()

	@Suppress("UNCHECKED_CAST")
	private fun write(prefs: PreferenceStore<*, *>, pref: Preference<*>, value: String) {
		when (pref.defaultValue) {
			is Boolean -> prefs[pref as Preference<Boolean>] = value.toBooleanStrictOrNull() ?: return
			is Int -> prefs[pref as Preference<Int>] = value.toIntOrNull() ?: return
			is Long -> prefs[pref as Preference<Long>] = value.toLongOrNull() ?: return
			is Float -> prefs[pref as Preference<Float>] = value.toFloatOrNull() ?: return
			is String -> prefs[pref as Preference<String>] = value
		}
	}

	/** True while a sync writes settings, so the change listener doesn't send them straight back. */
	@Volatile var applying = false
		private set

	/** One sync with the server; quiet when it's off or the server can't be reached. */
	suspend fun sync() {
		if (Family.settings()?.settingsSync != true) return
		val koin = GlobalContext.getOrNull() ?: return
		val prefs = koin.get<HomeMediaPreferences>()
		val user = koin.get<UserPreferences>()
		fun store(s: Store): PreferenceStore<*, *> = if (s == Store.UPSTREAM) user else prefs
		val plugin = Family.plugin() ?: return
		val reply = plugin.get("Settings", SettingsReply.serializer()) ?: return
		val local = registry.mapValues { (_, p) -> read(store(p.first), p.second) }
		val defaults = registry.mapValues { it.value.third }
		val userId = koin.get<HomeMediaSession>().userId ?: return
		val owner = prefs[HomeMediaPreferences.syncOwner]
		val switched = owner.isNotEmpty() && owner != userId
		val versions = runCatching { HomeMediaJson.decodeFromString(versionsSerializer, prefs[HomeMediaPreferences.syncPushVersions]) }.getOrDefault(emptyMap())
		val snapshot = if (switched) snapshotForNewUser(local)
			else runCatching { HomeMediaJson.decodeFromString(snapshotSerializer, prefs[HomeMediaPreferences.syncSnapshot]) }.getOrDefault(emptyMap())
		val pushVersion = if (switched) versions[userId] ?: 0 else prefs[HomeMediaPreferences.syncPushVersion]
		val useTv = prefs[HomeMediaPreferences.syncUseTvProfile]
		val plan = plan(local, defaults, snapshot, reply, useTv, pushVersion, System.currentTimeMillis())
		if (koin.get<HomeMediaSession>().userId != userId) return // somebody else signed in meanwhile
		applying = true
		try {
			for ((key, value) in plan.apply) registry[key]?.let { write(store(it.first), it.second, value) }
		} finally {
			applying = false
		}
		if (plan.send.isNotEmpty()) {
			val ok = plugin.post("Settings", SettingsBody.serializer(), SettingsBody(if (useTv) "tv" else "all", plan.send))
			if (!ok) {
				Timber.w("Settings sync: send failed; trying again next time")
				return
			}
		}
		prefs[HomeMediaPreferences.syncSnapshot] = HomeMediaJson.encodeToString(snapshotSerializer, plan.snapshot)
		prefs[HomeMediaPreferences.syncPushVersion] = plan.pushVersion
		prefs[HomeMediaPreferences.syncPushVersions] = HomeMediaJson.encodeToString(versionsSerializer, versions + (userId to plan.pushVersion))
		prefs[HomeMediaPreferences.syncOwner] = userId
	}
}
