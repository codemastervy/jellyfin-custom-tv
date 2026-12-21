package org.homemedia.tv.discovery

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** The scales a user can rate on (chosen in settings). */
enum class RatingScale(val key: String, val label: String) {
	Like("like", "Like / dislike"),
	Stars5("stars5", "5 stars (halves)"),
	Ten("ten", "Out of 10");

	/** The values offered in the rating dialog, best first. */
	val choices: List<Double>
		get() = when (this) {
			Like -> listOf(1.0, 0.0)
			Stars5 -> (10 downTo 1).map { it / 2.0 }
			Ten -> (10 downTo 1).map { it.toDouble() }
		}

	fun label(value: Double): String = when (this) {
		Like -> if (value >= 1.0) "👍 Like" else "👎 Dislike"
		Stars5 -> stars(value)
		Ten -> "${value.toInt()} / 10"
	}

	companion object {
		fun of(key: String) = entries.firstOrNull { it.key == key } ?: Stars5

		fun stars(value: Double): String {
			val full = value.toInt()
			val half = value - full >= 0.5
			return "★".repeat(full) + (if (half) "½" else "") + "  " + (if (half) "%.1f".format(Locale.US, value) else full.toString())
		}
	}
}

/** Pure helpers for the Discovery screens. Unit-tested. */
object DiscoveryLogic {
	/** "0123…" (32 hex) or a dashed UUID → UUID. */
	fun uuid(id: String?): UUID? {
		if (id == null) return null
		val dashed = if (id.length == 32 && !id.contains('-')) "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}" else id
		return runCatching { UUID.fromString(dashed) }.getOrNull()
	}

	/** What the TV shows: the server's features, minus what this TV switched off. */
	fun effective(server: FeaturesInfo, ratingsOnTv: Boolean, chartsOnTv: Boolean, smartOnTv: Boolean) = server.copy(
		ratings = server.ratings && ratingsOnTv,
		charts = if (chartsOnTv) server.charts else emptyList(),
		smartSearch = server.smartSearch && smartOnTv,
	)

	/** How a user's rating reads on the button: their value on the scale it was given in. */
	fun myRatingLabel(r: MyRating?): String = if (r == null) "☆ Rate" else RatingScale.of(r.kind).label(r.value)

	data class Day(val date: LocalDate, val label: String, val entries: List<CalendarEntry>)

	/** Group calendar entries by local day: Today, Tomorrow, then "Wed 24 Dec". Release days (all-day) keep their date. */
	fun groupByDay(entries: List<CalendarEntry>, zone: ZoneId, today: LocalDate): List<Day> {
		val fmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
		return entries.mapNotNull { e ->
			val instant = runCatching { Instant.parse(e.at) }.getOrNull() ?: return@mapNotNull null
			val date = if (e.allDay) instant.atZone(ZoneOffset.UTC).toLocalDate() else instant.atZone(zone).toLocalDate()
			date to e
		}
			.filter { (d, _) -> !d.isBefore(today) }
			.sortedWith(compareBy({ it.first }, { if (it.second.allDay) 0 else 1 }, { it.second.at }))
			.groupBy({ it.first }, { it.second })
			.map { (date, list) ->
				val label = when (date) {
					today -> "Today"
					today.plusDays(1) -> "Tomorrow"
					else -> date.format(fmt)
				}
				Day(date, label, list)
			}
	}

	/** Time of an episode in the TV's zone ("8:30 PM"), or null for whole-day releases. */
	fun timeLabel(e: CalendarEntry, zone: ZoneId, use24h: Boolean): String? {
		if (e.allDay) return null
		val instant = runCatching { Instant.parse(e.at) }.getOrNull() ?: return null
		val pattern = if (use24h) "HH:mm" else "h:mm a"
		return instant.atZone(zone).format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
	}

	/** The rated-grid sorts the TV offers, given what is switched on. */
	fun sorts(features: FeaturesInfo): List<Pair<String, String>> = buildList {
		if (features.ratings) {
			add("imdb" to "IMDb")
			add("rt" to "Rotten Tomatoes")
			add("tmdb" to "TMDB")
		}
		if (features.personalRatings) add("my" to "My rating")
	}

	/** Minimum-score choices for the rated grid (0–100 scale). */
	val minScores = listOf(0 to "Any", 60 to "6+", 70 to "7+", 80 to "8+")

	/** Absolute URL for a plugin image path. */
	fun imageUrl(base: String?, path: String?): String? =
		if (base == null || path.isNullOrBlank()) null else base.trimEnd('/') + "/" + path.trimStart('/')
}
