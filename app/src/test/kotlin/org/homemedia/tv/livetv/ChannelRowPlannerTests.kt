package org.homemedia.tv.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.core.EffectiveSettings
import org.homemedia.tv.plugin.HomeRowSetting
import org.homemedia.tv.plugin.TvLayout
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class ChannelRowPlannerTests : FunSpec({
	fun channel(n: Int, fav: Boolean = false) = LiveChannel(
		BaseItemDto(
			id = UUID(0, n.toLong()),
			type = BaseItemKind.TV_CHANNEL,
			name = "Ch $n",
			number = n.toString(),
			userData = UserItemDataDto(
				playbackPositionTicks = 0, playCount = 0, isFavorite = fav, played = false, key = "k", itemId = UUID(0, n.toLong()),
			),
		)
	)

	val channels = (listOf(1, 2, 101, 102, 5001) + (110..130)).map { channel(it, fav = it == 101 || it == 2) }
	fun ids(vararg n: Int) = n.map { UUID(0, it.toLong()).toString() }
	fun settings(layout: TvLayout = TvLayout(), countriesOnHome: Boolean = true) =
		EffectiveSettings.of(layout, "", -1, "", countriesOnHome, true)

	fun plan(mode: ChannelRowsMode, recent: List<String>, s: EffectiveSettings = settings()) =
		ChannelRowPlanner.plan(channels, recent, CountryResolver(), s, mode, "Recent", "Favourites")

	test("recent, favourites, then countries in layout order with flag and count") {
		val rows = plan(ChannelRowsMode.LiveTv, ids(101, 1))
		rows.map { it.key } shouldBe listOf("recent", "favourites", "country:New Zealand", "country:India", "country:World")
		rows[0].items.map { (it as ChannelRowItem.Channel).channel.number } shouldBe listOf("101", "1")
		rows[1].items.map { (it as ChannelRowItem.Channel).channel.number } shouldBe listOf("2", "101")
		rows.first { it.key == "country:India" }.title shouldBe "🇮🇳  India  ·  23"
	}

	test("recent shows 10 and a See all card; unknown recent ids are skipped") {
		val recent = ids(*(110..125).toList().toIntArray()) + "deleted-channel"
		val row = plan(ChannelRowsMode.LiveTv, recent).first()
		row.items.size shouldBe 11
		row.items.last() shouldBe ChannelRowItem.SeeAll("Recent", 16)
	}

	test("no recent or favourite rows when empty; nothing at all without channels") {
		ChannelRowPlanner.plan(emptyList(), ids(1), CountryResolver(), settings(), ChannelRowsMode.Home, "R", "F") shouldBe emptyList()
		val noFav = channels.map { LiveChannel(it.item.copy(userData = null)) }
		ChannelRowPlanner.plan(noFav, emptyList(), CountryResolver(), settings(), ChannelRowsMode.LiveTv, "R", "F")
			.map { it.key }.first() shouldBe "country:New Zealand"
	}

	test("home respects the layout's row switches and the country rows setting") {
		val layout = TvLayout(homeRows = TvLayout.DEFAULT_HOME_ROWS.map { if (it.id == TvLayout.ROW_RECENT) HomeRowSetting(it.id, enabled = false) else it })
		plan(ChannelRowsMode.Home, ids(1), settings(layout)).map { it.key }.first() shouldBe "favourites"
		plan(ChannelRowsMode.Home, ids(1), settings(countriesOnHome = false)).map { it.key } shouldBe listOf("recent", "favourites")
		// Live TV always shows every row
		plan(ChannelRowsMode.LiveTv, ids(1), settings(layout, countriesOnHome = false)).first().key shouldBe "recent"
	}

	test("country rows are capped by maxChannelsPerRow") {
		val rows = plan(ChannelRowsMode.LiveTv, emptyList(), settings(TvLayout(maxChannelsPerRow = 5)))
		rows.first { it.key == "country:India" }.items.size shouldBe 5
	}
})
