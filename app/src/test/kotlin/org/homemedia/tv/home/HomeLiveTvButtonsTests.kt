package org.homemedia.tv.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.LiveTvOption

class HomeLiveTvButtonsTests : FunSpec({
	test("same six buttons and order as the web's Live TV section on Home, for every user") {
		HomeLiveTvButtons.ids() shouldBe listOf(
			HomeLiveTvButtons.PROGRAMS,
			LiveTvOption.LIVE_TV_GUIDE_OPTION_ID,
			HomeLiveTvButtons.CHANNELS,
			LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID,
			LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID,
			LiveTvOption.LIVE_TV_SERIES_OPTION_ID,
		)
	}

	test("Manage sits after Recordings when the recordings manager is on") {
		HomeLiveTvButtons.ids(manage = true) shouldBe listOf(
			HomeLiveTvButtons.PROGRAMS,
			LiveTvOption.LIVE_TV_GUIDE_OPTION_ID,
			HomeLiveTvButtons.CHANNELS,
			LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID,
			HomeLiveTvButtons.MANAGE,
			LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID,
			LiveTvOption.LIVE_TV_SERIES_OPTION_ID,
		)
	}

	test("our extra button ids never clash with upstream's") {
		val upstream = setOf(
			LiveTvOption.LIVE_TV_GUIDE_OPTION_ID, LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID,
			LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID, LiveTvOption.LIVE_TV_SERIES_OPTION_ID,
		)
		(HomeLiveTvButtons.PROGRAMS in upstream) shouldBe false
		(HomeLiveTvButtons.CHANNELS in upstream) shouldBe false
		(HomeLiveTvButtons.MANAGE in upstream) shouldBe false
	}
})
