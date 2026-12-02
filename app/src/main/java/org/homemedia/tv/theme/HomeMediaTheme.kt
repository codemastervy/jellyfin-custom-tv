package org.homemedia.tv.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.ColorScheme
import org.jellyfin.androidtv.ui.base.Shapes
import org.jellyfin.androidtv.ui.base.Typography

/**
 * Process-wide theme state. [tokens] are loaded at startup (cache or built-in default), replaced when a newer
 * server theme is fetched, and
 * [enabled] reflects the "HomeMedia" app theme choice; upstream themes keep upstream Compose colours.
 */
object HomeMediaTheme {
	/** Snapshot state, so Compose screens redraw when a newer server theme arrives. */
	var tokens: ThemeTokens? by mutableStateOf(null)

	@Volatile
	var enabled: Boolean = true

	val active: ThemeTokens? get() = if (enabled) tokens else null

	private val fallback by lazy { ThemeTokens.parse("{}") }

	/** Tokens for HomeMedia-only screens (always styled, even if another app theme is chosen). */
	val current: ThemeTokens get() = tokens ?: fallback

	val InterFamily = FontFamily(
		Font(R.font.inter_regular, FontWeight.Normal),
		Font(R.font.inter_medium, FontWeight.Medium),
		Font(R.font.inter_semibold, FontWeight.SemiBold),
		Font(R.font.inter_bold, FontWeight.Bold),
		Font(R.font.inter_extrabold, FontWeight.ExtraBold),
	)

	fun c(argb: Long) = Color(argb.toInt())

	/** Upstream hook (ui/base/colorScheme.kt). */
	fun colorSchemeOr(upstream: ColorScheme): ColorScheme {
		val t = active ?: return upstream
		return upstream.copy(
			background = c(t.bg1),
			onBackground = c(t.text),
			button = c(t.color("buttonBackground")),
			onButton = c(t.text),
			buttonFocused = c(t.color("pillFocusedBackground")),
			onButtonFocused = c(t.color("pillFocusedText")),
			buttonDisabled = Color(0x0DFFFFFF),
			onButtonDisabled = c(t.text3),
			buttonActive = c(t.color("pillSelectedBackground")),
			onButtonActive = c(t.text),
			input = Color(0x14FFFFFF),
			onInput = c(t.text),
			inputFocused = Color(0x33FFFFFF),
			onInputFocused = c(t.title),
			rangeControlBackground = c(t.color("progressTrack")),
			rangeControlFill = c(t.color("progress")),
			rangeControlKnob = c(t.accent),
			seekbarBuffer = Color(0x66FFFFFF),
			badge = c(t.color("badgeBackground")),
			onBadge = c(t.color("badgeText")),
			listHeader = c(t.title),
			listOverline = c(t.text3),
			listHeadline = c(t.text),
			listCaption = c(t.text2),
			listButton = Color.Transparent,
			listButtonFocused = Color(0x33FFFFFF),
			surface = c((t.bg2 and 0x00FFFFFF) or 0xF2000000),
		)
	}

	/** Upstream hook (ui/base/shapes.kt). */
	fun shapesOr(upstream: Shapes): Shapes {
		val t = active ?: return upstream
		val r = t.radius.toFloat()
		return Shapes(
			extraSmall = RoundedCornerShape((r * 0.4f).dp),
			small = RoundedCornerShape((r * 0.75f).dp),
			medium = RoundedCornerShape(r.dp),
			large = RoundedCornerShape(t.cardRadius.toFloat().dp),
			extraLarge = RoundedCornerShape(50),
		)
	}

	/** Upstream hook (ui/base/typography.kt). */
	fun typographyOr(upstream: Typography): Typography {
		val t = active ?: return upstream
		if (!t.usesInter) return upstream
		return Typography(
			default = upstream.default.copy(fontFamily = InterFamily),
			listHeader = upstream.listHeader.copy(fontFamily = InterFamily, fontWeight = FontWeight.ExtraBold),
			listOverline = upstream.listOverline.copy(fontFamily = InterFamily),
			listHeadline = upstream.listHeadline.copy(fontFamily = InterFamily),
			listCaption = upstream.listCaption.copy(fontFamily = InterFamily),
			badge = upstream.badge.copy(fontFamily = InterFamily),
		)
	}
}
