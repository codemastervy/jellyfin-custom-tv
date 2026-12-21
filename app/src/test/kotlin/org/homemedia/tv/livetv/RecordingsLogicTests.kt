package org.homemedia.tv.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RecordingsLogicTests : FunSpec({
	test("groups by series, A to Z, newest first inside a group") {
		val rows = listOf(
			RecordingRow("1", "The News", "Monday", 1000, 100),
			RecordingRow("2", "a film", "a film", 500, null),
			RecordingRow("3", "the news ", "Tuesday", 2000, 200),
			RecordingRow("4", "The News", "Undated", null, 50),
		)
		val groups = RecordingsLogic.group(rows)
		groups.map { it.name } shouldBe listOf("a film", "The News")
		groups[1].rows.map { it.id } shouldBe listOf("3", "1", "4")
		groups[1].sizeBytes shouldBe 350L
	}

	test("sizes") {
		RecordingsLogic.size(null) shouldBe ""
		RecordingsLogic.size(0) shouldBe ""
		RecordingsLogic.size(820L * 1024 * 1024) shouldBe "820 MB"
		RecordingsLogic.size(1536L * 1024 * 1024) shouldBe "1.5 GB"
	}

	test("series recording padding text") {
		RecordingsLogic.minutes(null) shouldBe "off"
		RecordingsLogic.minutes(0) shouldBe "off"
		RecordingsLogic.minutes(300) shouldBe "5 min"
		RecordingsLogic.minutes(90) shouldBe "2 min"
		RecordingsLogic.padding(120, 600) shouldBe "starts 2 min early, ends 10 min late"
		RecordingsLogic.padding(0, null) shouldBe null
	}

	test("selection toggles") {
		RecordingsLogic.toggle(emptySet(), "a") shouldBe setOf("a")
		RecordingsLogic.toggle(setOf("a", "b"), "a") shouldBe setOf("b")
	}

	test("the manager needs both switches") {
		RecordingsManagerFragment.on(true, true) shouldBe true
		RecordingsManagerFragment.on(true, false) shouldBe false
		RecordingsManagerFragment.on(false, true) shouldBe false
		RecordingsManagerFragment.on(null, true) shouldBe false
	}
})
