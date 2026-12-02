package org.homemedia.tv.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.StartScreen

class StartRouteTests : FunSpec({
	test("home stays home") {
		StartRoute.plan(StartScreen.Home, hasLiveTv = true, lastChannel = "a") shouldBe StartRoute.Home
	}
	test("live tv needs the live tv view") {
		StartRoute.plan(StartScreen.LiveTv, hasLiveTv = true, lastChannel = null) shouldBe StartRoute.LiveTv
		StartRoute.plan(StartScreen.LiveTv, hasLiveTv = false, lastChannel = null) shouldBe StartRoute.Home
	}
	test("last channel plays over the live tv screen, else falls back") {
		StartRoute.plan(StartScreen.LastChannel, hasLiveTv = true, lastChannel = "c1") shouldBe StartRoute.Channel("c1")
		StartRoute.plan(StartScreen.LastChannel, hasLiveTv = true, lastChannel = null) shouldBe StartRoute.LiveTv
		StartRoute.plan(StartScreen.LastChannel, hasLiveTv = false, lastChannel = "c1") shouldBe StartRoute.Home
	}
})
