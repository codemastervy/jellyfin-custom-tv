package org.homemedia.tv.discovery

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.toolbar.topBarPills
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class DiscoveryLogicTests : FunSpec({
	val nz = ZoneId.of("Pacific/Auckland")

	test("ids in N format become UUIDs") {
		val id = UUID.randomUUID()
		DiscoveryLogic.uuid(id.toString().replace("-", "")) shouldBe id
		DiscoveryLogic.uuid(id.toString()) shouldBe id
		DiscoveryLogic.uuid("nope") shouldBe null
		DiscoveryLogic.uuid(null) shouldBe null
	}

	test("this TV's switches only take features away") {
		val server = FeaturesInfo(ratings = true, personalRatings = true, charts = listOf("trending-movies"), smartSearch = true, calendar = true)
		DiscoveryLogic.effective(server, ratingsOnTv = false, chartsOnTv = false, smartOnTv = false) shouldBe
			server.copy(ratings = false, charts = emptyList(), smartSearch = false)
		DiscoveryLogic.effective(FeaturesInfo(), ratingsOnTv = true, chartsOnTv = true, smartOnTv = true) shouldBe FeaturesInfo()
	}

	test("rating scales offer the right values and labels") {
		RatingScale.Like.choices shouldBe listOf(1.0, 0.0)
		RatingScale.Stars5.choices.first() shouldBe 5.0
		RatingScale.Stars5.choices.last() shouldBe 0.5
		RatingScale.Stars5.choices.size shouldBe 10
		RatingScale.Ten.choices shouldBe (10 downTo 1).map { it.toDouble() }
		RatingScale.Stars5.label(3.5) shouldBe "★★★½  3.5"
		RatingScale.Stars5.label(4.0) shouldBe "★★★★  4"
		RatingScale.Ten.label(7.0) shouldBe "7 / 10"
		RatingScale.of("bogus") shouldBe RatingScale.Stars5
		DiscoveryLogic.myRatingLabel(null) shouldBe "☆ Rate"
		DiscoveryLogic.myRatingLabel(MyRating("like", 0.0, 0)) shouldBe "👎 Dislike"
	}

	test("calendar groups by day in the TV's time zone; release days keep their date") {
		val today = LocalDate.of(2026, 12, 21)
		val entries = listOf(
			// 20:30 UTC on the 21st is 09:30 on the 22nd in Auckland
			CalendarEntry(kind = "episode", title = "Late show", at = "2026-12-21T20:30:00Z"),
			CalendarEntry(kind = "movie", title = "Film", subtitle = "Digital release", at = "2026-12-22T00:00:00Z", allDay = true),
			CalendarEntry(kind = "episode", title = "Tonight", at = "2026-12-21T07:00:00Z"),
			CalendarEntry(kind = "movie", title = "Old", at = "2026-12-19T00:00:00Z", allDay = true),
			CalendarEntry(kind = "movie", title = "Later", at = "2026-12-24T00:00:00Z", allDay = true),
			CalendarEntry(kind = "movie", title = "Broken", at = "not a date"),
		)
		val days = DiscoveryLogic.groupByDay(entries, nz, today)
		days.map { it.label } shouldBe listOf("Today", "Tomorrow", "Thu 24 Dec")
		days[0].entries.map { it.title } shouldBe listOf("Tonight")
		days[1].entries.map { it.title } shouldBe listOf("Film", "Late show")
		DiscoveryLogic.timeLabel(entries[0], nz, use24h = false) shouldBe "9:30 AM"
		DiscoveryLogic.timeLabel(entries[0], nz, use24h = true) shouldBe "09:30"
		DiscoveryLogic.timeLabel(entries[1], nz, use24h = true) shouldBe null
	}

	test("rated-grid sorts follow the features") {
		DiscoveryLogic.sorts(FeaturesInfo()) shouldBe emptyList()
		DiscoveryLogic.sorts(FeaturesInfo(personalRatings = true)).map { it.first } shouldBe listOf("my")
		DiscoveryLogic.sorts(FeaturesInfo(ratings = true, personalRatings = true)).map { it.first } shouldBe listOf("imdb", "rt", "tmdb", "my")
	}

	test("plugin image paths become absolute URLs") {
		DiscoveryLogic.imageUrl("http://jf:8096/", "HomeMediaTv/Image/w342/a.jpg") shouldBe "http://jf:8096/HomeMediaTv/Image/w342/a.jpg"
		DiscoveryLogic.imageUrl(null, "x") shouldBe null
		DiscoveryLogic.imageUrl("http://jf", null) shouldBe null
	}

	test("plugin replies decode, unknown fields ignored") {
		val features = HomeMediaJson.decodeFromString(FeaturesInfo.serializer(), """{"ratings":true,"personalRatings":true,"charts":["imdb-top"],"arrAdd":false,"radarr":true,"sonarr":false,"calendar":true,"smartSearch":false,"seerr":false,"future":1}""")
		features.charts shouldBe listOf("imdb-top")
		features.calendar shouldBe true
		val row = HomeMediaJson.decodeFromString(ChartRow.serializer(), """{"id":"trending-movies","title":"Trending movies","entries":[{"itemId":"0123456789abcdef0123456789abcdef","ghost":null},{"itemId":null,"ghost":{"kind":"movie","tmdbId":"1","title":"X","year":2024,"overview":null,"posterUrl":"HomeMediaTv/Image/w342/a.jpg","backdropUrl":null}}]}""")
		row.entries.size shouldBe 2
		row.entries[1].ghost?.title shouldBe "X"
		val search = HomeMediaJson.decodeFromString(SmartSearchResult.serializer(), """{"understood":["Comedy","1990–1999"],"itemIds":["a"]}""")
		SmartSearchRow.header(search.understood) shouldBe "Smart results · Comedy · 1990–1999"
	}

	test("top bar shows Top rated and Calendar only when they're on") {
		topBarPills(emptyList(), "Favorites", "Live TV").map { it.key } shouldBe listOf("favorites")
		topBarPills(emptyList(), "Favorites", "Live TV", FeaturesInfo(ratings = true, calendar = true)).map { it.key } shouldBe
			listOf("favorites", RatedGridFragment.SECTION, CalendarFragment.SECTION)
	}
})
