package org.homemedia.tv.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.ChannelCountry
import org.homemedia.tv.plugin.CountriesResponse
import org.homemedia.tv.plugin.CountrySetting
import org.homemedia.tv.plugin.TvLayout

class CountryMappingTests : FunSpec({
	fun ch(id: String, number: String?, name: String = "Ch $id") = ChannelSummary(id, number, name)

	val channels = listOf(
		ch("a", "1"), ch("b", "12"), ch("c", "105"), ch("d", "4999"), ch("e", "5000"), ch("f", "5100"),
		ch("g", "5205"), ch("h", null, "No number"), ch("i", "2.5"),
	)

	test("built-in table: 0 = New Zealand, 1-49 = India, 50+ = World, no number = Other") {
		val r = CountryResolver()
		r.source shouldBe CountrySource.BuiltIn
		channels.map(r::countryOf) shouldBe listOf(
			"New Zealand", "New Zealand", "India", "India", "World", "World", "World", "Other", "New Zealand",
		)
	}

	test("countries JSON: floor(number / 100) looked up in blocks, built-in for missing blocks") {
		val json = CountryResolver.parseJson(
			"""{"blocks":{"0":"New Zealand","1":"India","50":"Australia","51":"United Kingdom"},
			   "order":["New Zealand","India","Australia","United Kingdom"],"flags":{"Australia":"🇦🇺"}}"""
		)!!
		val r = CountryResolver(json = json)
		r.source shouldBe CountrySource.Json
		r.countryOf(ch("x", "5000")) shouldBe "Australia"
		r.countryOf(ch("x", "5150")) shouldBe "United Kingdom"
		r.countryOf(ch("x", "4999")) shouldBe "India" // block 49 missing in JSON -> built-in table
		r.countryOf(ch("x", "9000")) shouldBe "World"
		r.countryOf(ch("x", "120")) shouldBe "India"
	}

	test("malformed countries JSON is rejected") {
		CountryResolver.parseJson("not json") shouldBe null
		CountryResolver.parseJson("""{"blocks": 5}""") shouldBe null
	}

	test("plugin data wins per channel, ids compared without dashes") {
		val plugin = CountriesResponse(
			channels = listOf(ChannelCountry("0000-AAAA", "5000", "World - Australia", "Australia", "🇦🇺")),
		)
		val r = CountryResolver(plugin = plugin)
		r.source shouldBe CountrySource.Plugin
		r.countryOf(ch("0000aaaa", "5000")) shouldBe "Australia"
		r.countryOf(ch("zzz", "101")) shouldBe "India" // not in plugin data -> fallback table
	}

	test("grouping: layout order, sorted by number, capped, counts, hidden and empty rows dropped") {
		val json = CountryResolver.parseJson("""{"blocks":{"0":"New Zealand","1":"India","50":"Australia","51":"United Kingdom","52":"Canada"}}""")!!
		val settings = TvLayout.DEFAULT_COUNTRIES.map { if (it.name == "Canada") it.copy(visible = false) else it }
		val many = (1..20).map { ch("in$it", (120 - it).toString()) }
		val rows = ChannelGrouper.group(channels + many, CountryResolver(json = json), settings, maxPerRow = 5)
		// 5205 is Canada (hidden), so no Canada row; channels without a number go to "Other"
		rows.map { it.country } shouldBe listOf("New Zealand", "India", "Australia", "United Kingdom", "Other")
		val india = rows.first { it.country == "India" }
		india.totalCount shouldBe 22
		india.channels.map { it.number } shouldBe listOf("100", "101", "102", "103", "104")
		rows.first { it.country == "New Zealand" }.channels.map { it.number } shouldBe listOf("1", "2.5", "12")
		rows.first { it.country == "New Zealand" }.flag shouldBe "🇳🇿"
	}

	test("extra countries follow the configured ones; display names are used as titles") {
		val plugin = CountriesResponse(
			channels = listOf(ChannelCountry("x1", "9000", null, "Fiji"), ChannelCountry("x2", "1", "NZ", "New Zealand")),
		)
		val rows = ChannelGrouper.group(
			listOf(ch("x1", "9000"), ch("x2", "1")),
			CountryResolver(plugin = plugin),
			listOf(CountrySetting("New Zealand", displayName = "Aotearoa", flag = "🇳🇿")),
			maxPerRow = 80,
		)
		rows.map { it.title } shouldBe listOf("Aotearoa", "Fiji")
	}
})
