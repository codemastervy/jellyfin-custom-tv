package org.homemedia.tv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.core.context.GlobalContext

/** Skip button looks. */
enum class SkipStyle(val label: String) { Pill("Small pill"), Large("Large, centred"), Text("Text only") }

/** Phase 3 media segment extras: admin defaults, the 3-second countdown, button styles and "Next episode" on credits. */
object HomeMediaSegments {
	const val COUNTDOWN_SECONDS = 3

	private fun player(): PlayerSettings? =
		GlobalContext.getOrNull()?.getOrNull<LayoutRepository>()?.cached()?.player

	/** Whether the extras are switched on by the dashboard (on when there is no plugin). */
	@JvmStatic
	fun extrasOn(): Boolean = player()?.segmentExtras ?: true

	/** The dashboard's default action for a type on a TV that has none of its own. Pure version for tests. */
	fun adminDefault(type: MediaSegmentType, defaults: Map<String, String>, extras: Boolean): MediaSegmentAction? {
		val name = defaults[type.serialName] ?: return null
		val action = MediaSegmentAction.entries.firstOrNull { it.name == name } ?: return null
		return if (action == MediaSegmentAction.SKIP_AFTER_COUNTDOWN && !extras) MediaSegmentAction.ASK_TO_SKIP else action
	}

	@JvmStatic
	fun adminDefault(type: MediaSegmentType): MediaSegmentAction? {
		val p = player() ?: return null
		return adminDefault(type, p.segmentDefaults, p.segmentExtras)
	}

	/** With the extras off, the countdown behaves like "Ask to skip". */
	@JvmStatic
	fun effective(action: MediaSegmentAction): MediaSegmentAction =
		if (action == MediaSegmentAction.SKIP_AFTER_COUNTDOWN && !extrasOn()) MediaSegmentAction.ASK_TO_SKIP else action

	/** The skip button style: this TV's choice, else the dashboard's. */
	@JvmStatic
	fun style(): SkipStyle {
		val local = GlobalContext.getOrNull()?.getOrNull<HomeMediaPreferences>()?.get(HomeMediaPreferences.skipButtonStyle).orEmpty()
		return styleOf(local, player()?.skipButtonStyle)
	}

	fun styleOf(local: String, server: String?): SkipStyle =
		SkipStyle.entries.firstOrNull { it.name == local } ?: SkipStyle.entries.firstOrNull { it.name == server } ?: SkipStyle.Pill

	/** Button text. */
	fun label(nextEpisode: Boolean, countdownLeft: Int?): String = when {
		nextEpisode && countdownLeft != null -> "Next episode in $countdownLeft"
		nextEpisode -> "Next episode"
		countdownLeft != null -> "Skipping in $countdownLeft · Back to stay"
		else -> "Skip"
	}
}

/** The skip button in the chosen style. */
@Composable
fun HomeMediaSkipButton(visible: Boolean, style: SkipStyle, label: String) {
	val alignment = if (style == SkipStyle.Large) Alignment.Center else Alignment.BottomEnd
	Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = alignment) {
		AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
			when (style) {
				SkipStyle.Text -> Text("⏭  $label   (OK)", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
				SkipStyle.Large -> Box(
					Modifier.clip(RoundedCornerShape(50)).background(Color(0xE6FFFFFF)).padding(horizontal = 40.dp, vertical = 18.dp),
				) { Text("⏭  $label", color = Color.Black, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
				SkipStyle.Pill -> Row(
					Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 18.dp, vertical = 10.dp),
					horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
				) { Text("⏭  $label", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
			}
		}
	}
}
