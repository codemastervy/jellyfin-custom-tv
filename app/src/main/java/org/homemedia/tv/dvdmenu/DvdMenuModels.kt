package org.homemedia.tv.dvdmenu

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** DTOs of the "DVD Menus" server plugin (/DvdMenus/...); field names as the plugin sends them. */
@Serializable
data class DvdItemInfo(
	@SerialName("HasMenu") val hasMenu: Boolean = false,
	@SerialName("DefaultToMenu") val defaultToMenu: Boolean = false,
	@SerialName("SkipWarnings") val skipWarnings: Boolean = false,
)

@Serializable
data class DvdButton(
	@SerialName("N") val n: Int,
	@SerialName("X0") val x0: Int,
	@SerialName("Y0") val y0: Int,
	@SerialName("X1") val x1: Int,
	@SerialName("Y1") val y1: Int,
	@SerialName("Up") val up: Int = 0,
	@SerialName("Down") val down: Int = 0,
	@SerialName("Left") val left: Int = 0,
	@SerialName("Right") val right: Int = 0,
	@SerialName("Auto") val auto: Boolean = false,
	@SerialName("Select") val select: String? = null,
	@SerialName("Action") val action: String? = null,
)

@Serializable
data class DvdMenu(
	@SerialName("ClipId") val clipId: String? = null,
	@SerialName("H264") val h264: String? = null,
	@SerialName("Mpeg2") val mpeg2: String? = null,
	@SerialName("Aspect") val aspect: String = "4:3",
	@SerialName("Loop") val loop: Boolean = false,
	@SerialName("ClipDuration") val clipDuration: Long = 0,
	@SerialName("Cell") val cell: Int = 0,
	@SerialName("CellStart") val cellStart: Long = 0,
	@SerialName("CellEnd") val cellEnd: Long = 0,
	@SerialName("Time") val time: Long = 0,
	@SerialName("Still") val still: Int = -1,
	@SerialName("NextSync") val nextSync: Long? = null,
	@SerialName("Buttons") val buttons: List<DvdButton> = emptyList(),
	@SerialName("Highlighted") val highlighted: Int = 0,
	@SerialName("Base") val base: String? = null,
	@SerialName("FrameWidth") val frameWidth: Int = 720,
	@SerialName("FrameHeight") val frameHeight: Int = 480,
	@SerialName("Restart") val restart: Boolean = false,
)

@Serializable
data class DvdPlay(
	@SerialName("ItemId") val itemId: String,
	@SerialName("StartTicks") val startTicks: Long = 0,
	@SerialName("EndTicks") val endTicks: Long = 0,
	@SerialName("AudioStreamIndex") val audioStreamIndex: Int? = null,
	@SerialName("SubtitleStreamIndex") val subtitleStreamIndex: Int? = null,
	@SerialName("Ttn") val ttn: Int = 0,
	@SerialName("SyncTicks") val syncTicks: List<Long> = emptyList(),
)

@Serializable
data class DvdState(
	@SerialName("SessionId") val sessionId: String,
	@SerialName("Version") val version: Long,
	@SerialName("Mode") val mode: String,
	@SerialName("Menu") val menu: DvdMenu? = null,
	@SerialName("Play") val play: DvdPlay? = null,
	@SerialName("Error") val error: String? = null,
)

@Serializable
data class DvdCreate(
	@SerialName("ItemId") val itemId: String,
	@SerialName("Client") val client: String = "tv",
	@SerialName("MenuLang") val menuLang: String? = null,
	@SerialName("AudioLang") val audioLang: String? = null,
	@SerialName("SubLang") val subLang: String? = null,
)

@Serializable
data class DvdInput(
	@SerialName("Key") val key: String? = null,
	@SerialName("Button") val button: Int? = null,
	@SerialName("Activate") val activate: Boolean = true,
	@SerialName("Menu") val menu: String? = null,
	@SerialName("StillDone") val stillDone: Boolean = false,
	@SerialName("ClipTime") val clipTime: Long? = null,
)

@Serializable
data class DvdSync(
	@SerialName("Event") val event: String,
	@SerialName("ClipTime") val clipTime: Long? = null,
	@SerialName("ItemId") val itemId: String? = null,
	@SerialName("PositionTicks") val positionTicks: Long? = null,
	@SerialName("Paused") val paused: Boolean = false,
)
