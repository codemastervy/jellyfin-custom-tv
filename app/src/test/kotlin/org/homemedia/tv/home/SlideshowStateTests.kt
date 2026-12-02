package org.homemedia.tv.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SlideshowStateTests : FunSpec({
	test("hidden when there are no items or it is disabled") {
		SlideshowState.visible(itemCount = 0, enabled = true) shouldBe false
		SlideshowState.visible(itemCount = 3, enabled = false) shouldBe false
		SlideshowState.visible(itemCount = 1, enabled = true) shouldBe true
	}

	test("advances and wraps, pauses while focused") {
		SlideshowState.next(index = 0, count = 3, focused = false) shouldBe 1
		SlideshowState.next(index = 2, count = 3, focused = false) shouldBe 0
		SlideshowState.next(index = 1, count = 3, focused = true) shouldBe 1
		SlideshowState.next(index = 0, count = 1, focused = false) shouldBe 0
	}
})
