package org.homemedia.tv.discovery

import kotlinx.serialization.Serializable

/** GET /HomeMediaTv/Features: what this TV may show (dashboard switches combined with what is set up). */
@Serializable
data class FeaturesInfo(
	val ratings: Boolean = false,
	val personalRatings: Boolean = false,
	val charts: List<String> = emptyList(),
	val arrAdd: Boolean = false,
	val radarr: Boolean = false,
	val sonarr: Boolean = false,
	val calendar: Boolean = false,
	val smartSearch: Boolean = false,
	val seerr: Boolean = false,
)

/** GET /HomeMediaTv/Ratings/{itemId} */
@Serializable
data class RatingsInfo(val chips: List<String> = emptyList())

/** GET/PUT /HomeMediaTv/MyRatings/{itemId} */
@Serializable
data class MyRating(val kind: String = "stars5", val value: Double = 0.0, val normalized: Int = 0, val at: Long = 0)

@Serializable
data class MyRatingBody(val kind: String, val value: Double)

/** A title that isn't in the library. Image URLs are relative to the server ("HomeMediaTv/Image/…"). */
@Serializable
data class GhostTitle(
	val kind: String = "movie",
	val tmdbId: String? = null,
	val title: String = "",
	val year: Int? = null,
	val overview: String? = null,
	val posterUrl: String? = null,
	val backdropUrl: String? = null,
)

@Serializable
data class ChartEntry(val itemId: String? = null, val ghost: GhostTitle? = null)

/** GET /HomeMediaTv/Charts/{chart} and /Seerr/Discover/{kind} */
@Serializable
data class ChartRow(val id: String = "", val title: String = "", val entries: List<ChartEntry> = emptyList())

@Serializable
data class SeerrStatus(val status: String = "unknown", val canRequest: Boolean = false)

/** GET /HomeMediaTv/Title/{kind}/{tmdbId} */
@Serializable
data class GhostDetails(
	val title: GhostTitle = GhostTitle(),
	val chips: List<String> = emptyList(),
	val canAdd: Boolean = false,
	val seerr: SeerrStatus? = null,
)

@Serializable
data class TitleBody(val kind: String, val tmdbId: String)

/** POST /HomeMediaTv/Arr/Add and /Seerr/Request */
@Serializable
data class AddResult(val ok: Boolean = false, val alreadyThere: Boolean = false, val message: String = "")

/** GET /HomeMediaTv/Calendar */
@Serializable
data class CalendarEntry(
	val kind: String = "movie",
	val title: String = "",
	val subtitle: String = "",
	val at: String = "",
	val allDay: Boolean = false,
	val tmdbId: String? = null,
	val tvdbId: String? = null,
	val itemId: String? = null,
	val hasFile: Boolean = false,
)

/** GET /HomeMediaTv/SmartSearch */
@Serializable
data class SmartSearchResult(val understood: List<String> = emptyList(), val itemIds: List<String> = emptyList())

/** GET /HomeMediaTv/Library/{parentId}/Ids */
@Serializable
data class RatedIds(val ids: List<String> = emptyList())
