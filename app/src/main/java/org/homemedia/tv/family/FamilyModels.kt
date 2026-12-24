package org.homemedia.tv.family

import kotlinx.serialization.Serializable

/** The Family and sync switches from the dashboard (inside GET /HomeMediaTv/Layout). Defaults match the plugin. */
@Serializable
data class FamilySettings(
	val settingsSync: Boolean = false,
	val kidsMode: Boolean = false,
	val kidsLibraries: List<String> = emptyList(),
	val kidsMaxRating: String = "PG",
	val kidsBlockUnrated: Boolean = true,
	val kidsHideLiveTv: Boolean = true,
	val kidsHideSearch: Boolean = true,
	val profilePins: Boolean = true,
	val serverMessages: Boolean = true,
)

/** GET Pin/Status */
@Serializable
data class PinStatus(val enabled: Boolean = false, val hasPin: Boolean = false, val lockedForSeconds: Int = 0)

/** GET Kids/Time: whether Kids Mode may start something now. */
@Serializable
data class KidsTime(val open: Boolean = true, val opensAt: String = "")

/** POST Pin/Verify reply. */
@Serializable
data class PinCheck(val ok: Boolean = false, val lockedForSeconds: Int = 0)

@Serializable
data class PinBody(val pin: String? = null, val current: String? = null)

/** GET Messages */
@Serializable
data class TvMessage(val id: String = "", val title: String = "", val text: String = "", val severity: String = "info", val at: Long = 0)

/** GET Kids/Rows */
@Serializable
data class KidsRowInfo(val key: String = "", val title: String = "", val itemIds: List<String> = emptyList())

@Serializable
data class IdsBody(val ids: List<String> = emptyList())

@Serializable
data class SyncedValue(val v: String = "", val t: Long = 0)

@Serializable
data class SettingsPush(val version: Int = 0, val values: Map<String, String> = emptyMap(), val users: List<String> = emptyList(), val at: Long = 0)

/** GET Settings */
@Serializable
data class SettingsReply(
	val profiles: Map<String, Map<String, SyncedValue>> = emptyMap(),
	val defaults: Map<String, String> = emptyMap(),
	val pushes: List<SettingsPush> = emptyList(),
)

@Serializable
data class SettingsBody(val profile: String = "all", val values: Map<String, SyncedValue> = emptyMap())
