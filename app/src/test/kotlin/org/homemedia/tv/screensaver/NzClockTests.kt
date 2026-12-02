package org.homemedia.tv.screensaver

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class NzClockTests : FunSpec({
	test("formats in Pacific/Auckland, standard time (NZST, UTC+12)") {
		val t = Instant.parse("2026-07-01T00:30:00Z")
		NzClock.time(t) shouldBe "12:30 pm"
		NzClock.date(t) shouldBe "Wednesday 1 July"
	}

	test("daylight saving (NZDT, UTC+13) and the day change") {
		val t = Instant.parse("2026-12-02T11:05:00Z")
		NzClock.time(t) shouldBe "12:05 am"
		NzClock.date(t) shouldBe "Thursday 3 December"
	}
})
