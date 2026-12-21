package org.homemedia.tv.look

import kotlinx.serialization.Serializable
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.theme.ThemeTokens
import org.homemedia.tv.theme.css.BackgroundLayer
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.context.GlobalContext
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Admin "Look" switches and defaults, inside GET /HomeMediaTv/Layout (plugin LookSettings). */
@Serializable
data class LookSettings(
	val mediaBar: Boolean = true,
	val mediaBarLayout: String = "FullBleed",
	val mediaBarSource: String = "Random",
	val newReleases: Boolean = true,
	val newMovieDays: Int = 14,
	val newPremiereDays: Int = 30,
	val newEpisodeDays: Int = 7,
	val trailerPreview: Boolean = false,
	val rowStyles: Boolean = true,
	val defaultRowStyle: String = "Classic",
	val posterLabels: Boolean = true,
	val detailStyles: Boolean = true,
	val defaultDetailStyle: String = "Classic",
	val seasonalRow: Boolean = true,
	val oledAvailable: Boolean = true,
	val oledDefault: Boolean = false,
	val setupWizard: Boolean = true,
)

enum class MediaBarLayout { FullBleed, Card, Minimal }
enum class MediaBarSource { Random, NewReleases, RecentlyAdded, Favourites }

/** The look this TV uses: admin switches combined with this TV's choices ("" = admin default). Pure; unit-tested. */
data class EffectiveLook(
	val mediaBar: Boolean,
	val layout: MediaBarLayout,
	val source: MediaBarSource,
	val newLabels: Boolean,
	val posterLabels: Boolean,
	val trailerPreview: Boolean,
	val seasonalRow: Boolean,
	val oled: Boolean,
	val settings: LookSettings,
) {
	companion object {
		fun of(s: LookSettings, layout: String, source: String, oled: String, trailer: String): EffectiveLook {
			val src = enumOr(source, enumOr(s.mediaBarSource, MediaBarSource.Random))
			return EffectiveLook(
				mediaBar = s.mediaBar,
				layout = enumOr(layout, enumOr(s.mediaBarLayout, MediaBarLayout.FullBleed)),
				source = if (src == MediaBarSource.NewReleases && !s.newReleases) MediaBarSource.Random else src,
				newLabels = s.newReleases,
				posterLabels = s.posterLabels,
				trailerPreview = s.trailerPreview && trailer != "off",
				seasonalRow = s.seasonalRow,
				oled = s.oledAvailable && (if (oled == "") s.oledDefault else oled == "on"),
				settings = s,
			)
		}

		fun current(): EffectiveLook = runCatching {
			val koin = GlobalContext.get()
			val prefs = koin.get<HomeMediaPreferences>()
			of(
				koin.get<LayoutRepository>().cached().look,
				prefs[HomeMediaPreferences.mediaBarLayout], prefs[HomeMediaPreferences.mediaBarSource],
				prefs[HomeMediaPreferences.oled], prefs[HomeMediaPreferences.trailerPreview],
			)
		}.getOrElse { of(LookSettings(), "", "", "", "") }

		private inline fun <reified E : Enum<E>> enumOr(name: String, fallback: E): E =
			enumValues<E>().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fallback
	}
}

/** NEW label rule. Pure; unit-tested. */
object NewLabel {
	fun isNew(item: BaseItemDto, s: LookSettings, now: LocalDateTime = LocalDateTime.now()): Boolean {
		if (!s.newReleases) return false
		val played = item.userData?.played == true
		fun within(t: LocalDateTime?, days: Int) = t != null && !t.isAfter(now) && ChronoUnit.DAYS.between(t, now) < days
		return when (item.type) {
			BaseItemKind.MOVIE -> within(item.dateCreated, s.newMovieDays) || (!played && within(item.premiereDate, s.newPremiereDays))
			BaseItemKind.EPISODE -> !played && within(item.dateCreated, s.newEpisodeDays)
			else -> false
		}
	}
}

/** OLED true black on top of the web-theme tokens: black page and surfaces, faint card fills; accent and text unchanged. */
object Oled {
	private val BLACK = 0xFF000000

	/** Upstream hook (LiveTvGuideFragment): the older guide screen's panels go true black too when OLED is on. */
	@JvmStatic
	fun guide(vararg panels: android.view.View?) {
		if (!EffectiveLook.current().oled) return
		for (panel in panels) panel?.setBackgroundColor(android.graphics.Color.BLACK)
	}

	fun apply(t: ThemeTokens): ThemeTokens {
		val colors = t.colors.toMutableMap()
		for (k in listOf("bg1", "bg2", "bg3")) colors[k] = BLACK
		for ((k, v) in t.colors) if (k.startsWith("card") && k.contains("Background", ignoreCase = true)) colors[k] = capAlpha(v, 0x0F)
		val solid = listOf<BackgroundLayer>(BackgroundLayer.Solid(org.homemedia.tv.theme.css.Argb(BLACK)))
		return t.copy(colors = colors, pageBackground = solid, pageOverlay = emptyList(), backgrounds = t.backgrounds + ("pageBackground" to solid))
	}

	/** Keep the colour but cap its alpha (0..255). */
	fun capAlpha(argb: Long, maxAlpha: Int): Long {
		val a = ((argb ushr 24) and 0xFF).coerceAtMost(maxAlpha.toLong())
		return (a shl 24) or (argb and 0xFFFFFF)
	}
}
