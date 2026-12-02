package org.homemedia.tv.livetv

import kotlinx.serialization.Serializable
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.plugin.CountriesResponse
import org.homemedia.tv.plugin.CountrySetting
import kotlin.math.floor

/** A channel as the HomeMedia rows need it (decoupled from the SDK DTO so the logic is testable). */
data class ChannelSummary(
	val id: String,
	val number: String?,
	val name: String,
	val isFavorite: Boolean = false,
)

/** Countries JSON served from a URL (fallback when the plugin is not installed). */
@Serializable
data class CountriesJson(
	val blocks: Map<String, String> = emptyMap(),
	val order: List<String> = emptyList(),
	val flags: Map<String, String> = emptyMap(),
)

/** Where a mapping came from, for diagnostics and tests. */
enum class CountrySource { Plugin, Json, BuiltIn }

/**
 * Maps channels to countries. Priority: plugin per-channel data, then the countries JSON
 * (country = floor(number / 100) looked up in "blocks"), then the built-in table
 * (0 = New Zealand, 1-49 = India, 50+ = World).
 */
class CountryResolver(
	private val plugin: CountriesResponse? = null,
	private val json: CountriesJson? = null,
) {
	val source: CountrySource = when {
		plugin != null && plugin.channels.isNotEmpty() -> CountrySource.Plugin
		json != null && json.blocks.isNotEmpty() -> CountrySource.Json
		else -> CountrySource.BuiltIn
	}

	private val pluginById = plugin?.channels?.associateBy { it.channelId.replace("-", "").lowercase() }.orEmpty()

	fun countryOf(channel: ChannelSummary): String {
		if (source == CountrySource.Plugin) {
			pluginById[channel.id.replace("-", "").lowercase()]?.let { return it.country }
		}
		val block = blockOf(channel.number) ?: return OTHER
		if (source == CountrySource.Json || (source == CountrySource.Plugin && json != null)) {
			json?.blocks?.get(block.toString())?.let { return it }
		}
		return builtIn(block)
	}

	/** Country order hints from the data source (plugin or JSON), used after the layout order. */
	val orderHint: List<String> = plugin?.order?.takeIf { it.isNotEmpty() } ?: json?.order.orEmpty()

	val flags: Map<String, String> = BUILT_IN_FLAGS + json?.flags.orEmpty() + plugin?.flags.orEmpty()

	companion object {
		const val OTHER = "Other"
		const val WORLD = "World"

		val BUILT_IN_FLAGS = mapOf(
			"New Zealand" to "🇳🇿", "India" to "🇮🇳", "Australia" to "🇦🇺", "United Kingdom" to "🇬🇧",
			"Canada" to "🇨🇦", "Pakistan" to "🇵🇰", "United States" to "🇺🇸", WORLD to "🌐",
		)

		fun blockOf(number: String?): Int? {
			val n = number?.trim()?.toDoubleOrNull() ?: return null
			if (n < 0) return null
			return floor(n / 100).toInt()
		}

		fun builtIn(block: Int): String = when (block) {
			0 -> "New Zealand"
			in 1..49 -> "India"
			else -> WORLD
		}

		fun parseJson(text: String): CountriesJson? = try {
			HomeMediaJson.decodeFromString(CountriesJson.serializer(), text)
		} catch (_: Exception) {
			null
		}
	}
}

/** One country row on the Live TV screen / Home. */
data class CountryRow(
	val country: String,
	val title: String,
	val flag: String?,
	val channels: List<ChannelSummary>,
	val totalCount: Int,
)

object ChannelGrouper {
	/** Numeric sort by channel number ("5.1" < "10"), channels without a number last by name. */
	val byNumber: Comparator<ChannelSummary> = compareBy<ChannelSummary>(
		{ it.number?.trim()?.toDoubleOrNull() == null },
		{ it.number?.trim()?.toDoubleOrNull() ?: 0.0 },
		{ it.name.lowercase() },
	)

	/**
	 * Group channels into country rows. Order: the layout's country list, then the data source's
	 * order hint, then remaining countries alphabetically, "Other" last. Hidden countries and empty
	 * rows are dropped; each row is sorted by number and capped at [maxPerRow].
	 */
	fun group(
		channels: List<ChannelSummary>,
		resolver: CountryResolver,
		settings: List<CountrySetting>,
		maxPerRow: Int,
		hidden: Collection<String> = emptyList(),
	): List<CountryRow> {
		val byCountry = channels.groupBy(resolver::countryOf)
		val settingByName = settings.associateBy { it.name }
		val hiddenSet = hidden.toSet() + settings.filter { !it.visible }.map { it.name }
		val order = (settings.map { it.name } + resolver.orderHint + byCountry.keys.filter { it != CountryResolver.OTHER }.sorted() + CountryResolver.OTHER)
			.distinct()
		val cap = maxPerRow.coerceIn(1, 500)
		return order.mapNotNull { country ->
			if (country in hiddenSet) return@mapNotNull null
			val list = byCountry[country]?.sortedWith(byNumber) ?: return@mapNotNull null
			val setting = settingByName[country]
			CountryRow(
				country = country,
				title = setting?.displayName?.takeIf { it.isNotBlank() } ?: country,
				flag = setting?.flag ?: resolver.flags[country],
				channels = list.take(cap),
				totalCount = list.size,
			)
		}
	}
}
