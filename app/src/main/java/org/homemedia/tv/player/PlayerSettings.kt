package org.homemedia.tv.player

import kotlinx.serialization.Serializable

/** The Player and Live TV switches from the dashboard (inside GET /HomeMediaTv/Layout). Defaults match the plugin. */
@Serializable
data class PlayerSettings(
	val dualSubtitles: Boolean = true,
	val segmentExtras: Boolean = true,
	val skipButtonStyle: String = "Pill",
	/** Segment type ("Intro") → action name ("SKIP"); used on a TV that hasn't chosen. */
	val segmentDefaults: Map<String, String> = emptyMap(),
	val cinemaMode: Boolean = false,
	val cinemaPrerolls: Int = 1,
	val cinemaTrailers: Int = 1,
	val recordingsManager: Boolean = true,
	val timeshift: Boolean = false,
	val timeshiftMinutes: Int = 30,
	val timeshiftCacheMb: Int = 1024,
	val stallRecovery: Boolean = false,
)
