package org.homemedia.tv.details

import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.look.LookSettings
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.context.GlobalContext
import java.util.UUID

enum class DetailStyle(val label: String) { Classic("Classic"), Spotlight("Spotlight"), QuickLook("Quick Look") }

/** Which details screen opens. Pure parts unit-tested. */
object DetailStyles {
	fun supports(type: BaseItemKind?) = type == BaseItemKind.MOVIE || type == BaseItemKind.SERIES || type == BaseItemKind.EPISODE

	fun styleOf(choice: String, s: LookSettings): DetailStyle {
		if (!s.detailStyles) return DetailStyle.Classic
		val name = choice.ifEmpty { s.defaultDetailStyle }
		return DetailStyle.entries.firstOrNull { it.name.equals(name, true) } ?: DetailStyle.Classic
	}

	/** Hook for upstream Destinations.itemDetails: null = upstream Classic details. */
	@JvmStatic
	fun destinationOrNull(itemId: UUID): Destination.Fragment? = runCatching {
		val koin = GlobalContext.get()
		when (styleOf(koin.get<HomeMediaPreferences>()[HomeMediaPreferences.detailStyle], koin.get<LayoutRepository>().cached().look)) {
			DetailStyle.Classic -> null
			DetailStyle.Spotlight -> SpotlightFragment.destination(itemId, compact = false)
			DetailStyle.QuickLook -> SpotlightFragment.destination(itemId, compact = true)
		}
	}.getOrNull()

	fun metaLine(item: BaseItemDto): String = listOfNotNull(
		if (item.type == BaseItemKind.EPISODE) listOfNotNull(item.parentIndexNumber?.let { "S$it" }, item.indexNumber?.let { "E$it" }).joinToString("").ifEmpty { null } else null,
		item.productionYear?.toString(),
		item.officialRating,
		item.runTimeTicks?.let { ticks -> val m = ticks / 600_000_000; if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" },
		item.communityRating?.let { "★ %.1f".format(it) },
		item.genres?.take(3)?.joinToString(", ")?.ifEmpty { null },
	).joinToString("  ·  ")
}
