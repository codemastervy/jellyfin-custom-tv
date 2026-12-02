package org.homemedia.tv.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class ScreensaverRuleTests : FunSpec({
	val five = 5 * 60_000L
	val ten = 10 * 60_000L

	test("the server delay is applied the first time") {
		ScreensaverRule.timeoutToApply(10, current = five, lastApplied = 0, allowOverrides = false) shouldBe ten
		ScreensaverRule.timeoutToApply(10, current = five, lastApplied = 0, allowOverrides = true) shouldBe ten
	}

	test("nothing to do when already equal") {
		ScreensaverRule.timeoutToApply(10, current = ten, lastApplied = 0, allowOverrides = false) shouldBe null
	}

	test("a change on the server is applied again") {
		ScreensaverRule.timeoutToApply(5, current = ten, lastApplied = ten, allowOverrides = true) shouldBe five
	}

	test("the TV's own choice stays when overrides are allowed") {
		ScreensaverRule.timeoutToApply(10, current = 30 * 60_000L, lastApplied = ten, allowOverrides = true) shouldBe null
	}

	test("the TV's own choice is replaced when overrides are not allowed") {
		ScreensaverRule.timeoutToApply(10, current = 30 * 60_000L, lastApplied = ten, allowOverrides = false) shouldBe ten
	}

	test("minutes are clamped") {
		ScreensaverRule.timeoutToApply(0, current = five, lastApplied = 0, allowOverrides = false) shouldBe 60_000L
		ScreensaverRule.timeoutToApply(999, current = five, lastApplied = 0, allowOverrides = false) shouldBe 120 * 60_000L
	}
})
