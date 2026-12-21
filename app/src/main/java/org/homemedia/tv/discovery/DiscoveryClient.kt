package org.homemedia.tv.discovery

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.plugin.PluginState
import java.net.URLEncoder
import java.util.UUID

/**
 * Phase 2 "Ratings and discovery". Everything goes through the companion plugin: the TV never calls MDBList, TMDB,
 * Radarr, Sonarr or Seerr itself and never holds their keys.
 */
class DiscoveryClient(
	private val plugin: PluginClient,
	private val prefs: HomeMediaPreferences,
) {
	private val _features = MutableStateFlow(FeaturesInfo())

	/** What this TV shows (server features combined with this TV's own switches). */
	val features: StateFlow<FeaturesInfo> = _features.asStateFlow()
	private var fetchedAt = 0L
	private var server = FeaturesInfo()

	/** Fetch the features (cached for 10 minutes). */
	suspend fun refresh(force: Boolean = false): FeaturesInfo {
		if (plugin.state.value == PluginState.Unknown) plugin.detect()
		if (!plugin.isPresent) {
			server = FeaturesInfo()
		} else if (force || System.currentTimeMillis() - fetchedAt > 10 * 60_000) {
			plugin.get("Features", FeaturesInfo.serializer())?.let {
				server = it
				fetchedAt = System.currentTimeMillis()
			}
		}
		_features.value = applyLocal()
		return _features.value
	}

	/** Re-apply this TV's switches after a settings change. */
	fun applyLocal(): FeaturesInfo = DiscoveryLogic.effective(
		server,
		ratingsOnTv = prefs[HomeMediaPreferences.ratingsOnTv],
		chartsOnTv = prefs[HomeMediaPreferences.chartRowsOnTv],
		smartOnTv = prefs[HomeMediaPreferences.smartSearchOnTv],
	).also { _features.value = it }

	val scale: RatingScale get() = RatingScale.of(prefs[HomeMediaPreferences.ratingScale])

	private fun n(id: UUID) = id.toString().replace("-", "")

	suspend fun ratings(itemId: UUID): List<String> =
		if (!features.value.ratings) emptyList() else plugin.get("Ratings/${n(itemId)}", RatingsInfo.serializer())?.chips.orEmpty()

	suspend fun myRating(itemId: UUID): MyRating? =
		if (!features.value.personalRatings) null else plugin.get("MyRatings/${n(itemId)}", MyRating.serializer())

	suspend fun myRatings(): Map<String, MyRating> =
		plugin.get("MyRatings", MapSerializer(String.serializer(), MyRating.serializer())).orEmpty()

	suspend fun setMyRating(itemId: UUID, value: Double): MyRating? =
		plugin.postFor("MyRatings/${n(itemId)}", MyRatingBody.serializer(), MyRatingBody(scale.key, value), MyRating.serializer())

	suspend fun clearMyRating(itemId: UUID): Boolean =
		plugin.post("MyRatings/${n(itemId)}/Delete", MyRatingBody.serializer(), MyRatingBody(scale.key, 0.0))

	suspend fun chart(id: String): ChartRow? = plugin.get("Charts/$id", ChartRow.serializer())

	suspend fun seerrRow(kind: String): ChartRow? = if (!features.value.seerr) null else plugin.get("Seerr/Discover/$kind", ChartRow.serializer())

	suspend fun title(kind: String, tmdbId: String): GhostDetails? = plugin.get("Title/$kind/$tmdbId", GhostDetails.serializer())

	suspend fun addToArr(kind: String, tmdbId: String): AddResult =
		plugin.postFor("Arr/Add", TitleBody.serializer(), TitleBody(kind, tmdbId), AddResult.serializer())
			?: AddResult(false, false, "Couldn't reach the server.")

	suspend fun requestInSeerr(kind: String, tmdbId: String): AddResult =
		plugin.postFor("Seerr/Request", TitleBody.serializer(), TitleBody(kind, tmdbId), AddResult.serializer())
			?: AddResult(false, false, "Couldn't reach the server.")

	suspend fun calendar(): List<CalendarEntry> =
		plugin.get("Calendar", kotlinx.serialization.builtins.ListSerializer(CalendarEntry.serializer())).orEmpty()

	suspend fun smartSearch(query: String): SmartSearchResult? =
		if (!features.value.smartSearch || query.isBlank()) null
		else plugin.get("SmartSearch?q=" + URLEncoder.encode(query.trim(), "UTF-8"), SmartSearchResult.serializer())

	suspend fun ratedIds(sort: String, minRating: Int, type: String?): List<String> =
		plugin.get("Library/00000000000000000000000000000000/Ids?sort=$sort&minRating=$minRating" + (type?.let { "&type=$it" } ?: ""), RatedIds.serializer())?.ids.orEmpty()
}
