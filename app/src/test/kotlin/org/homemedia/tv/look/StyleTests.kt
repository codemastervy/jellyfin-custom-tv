package org.homemedia.tv.look

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.details.DetailStyle
import org.homemedia.tv.details.DetailStyles
import org.homemedia.tv.setup.SetupSteps
import org.jellyfin.sdk.model.api.BaseItemKind

class StyleTests : FunSpec({
	val s = LookSettings()

	test("row style: the row's own choice, then all rows, then the dashboard default") {
		HomeRowStyles.styleFor("Latest Movies", mapOf("Latest Movies" to "Modern", "*" to "Carousel"), s) shouldBe RowStyle.Modern
		HomeRowStyles.styleFor("Next up", mapOf("*" to "Carousel"), s) shouldBe RowStyle.Carousel
		HomeRowStyles.styleFor("Next up", emptyMap(), s.copy(defaultRowStyle = "Modern")) shouldBe RowStyle.Modern
		HomeRowStyles.styleFor("Next up", mapOf("Next up" to "junk"), s) shouldBe RowStyle.Classic
	}

	test("row styles switched off on the dashboard means Classic everywhere") {
		HomeRowStyles.styleFor("Next up", mapOf("Next up" to "Modern"), s.copy(rowStyles = false)) shouldBe RowStyle.Classic
	}

	test("row style map survives a round trip and bad JSON is empty") {
		HomeRowStyles.decode(HomeRowStyles.encode(mapOf("a" to "Modern"))) shouldBe mapOf("a" to "Modern")
		HomeRowStyles.decode("{not json") shouldBe emptyMap()
	}

	test("detail style routing") {
		DetailStyles.styleOf("", s) shouldBe DetailStyle.Classic
		DetailStyles.styleOf("", s.copy(defaultDetailStyle = "Spotlight")) shouldBe DetailStyle.Spotlight
		DetailStyles.styleOf("QuickLook", s) shouldBe DetailStyle.QuickLook
		DetailStyles.styleOf("Spotlight", s.copy(detailStyles = false)) shouldBe DetailStyle.Classic
		DetailStyles.supports(BaseItemKind.MOVIE) shouldBe true
		DetailStyles.supports(BaseItemKind.SEASON) shouldBe false
		DetailStyles.supports(BaseItemKind.TV_CHANNEL) shouldBe false
	}

	test("wizard steps follow the dashboard switches") {
		SetupSteps.steps(s).size shouldBe 7
		SetupSteps.steps(s.copy(mediaBar = false, oledAvailable = false)) shouldBe
			listOf(SetupSteps.Step.Welcome, SetupSteps.Step.Rows, SetupSteps.Step.Details, SetupSteps.Step.Done)
	}

	test("wizard runs once per user") {
		SetupSteps.isDone("", "u1") shouldBe false
		val after = SetupSteps.markDone("", "u1")
		SetupSteps.isDone(after, "u1") shouldBe true
		SetupSteps.isDone(after, "u2") shouldBe false
		SetupSteps.markDone(after, "u1") shouldBe "u1"
	}

	test("trailer preview needs the switch, focus, a local trailer and enough memory") {
		TrailerPreviewRule.shouldPlay(true, true, 1, false) shouldBe true
		TrailerPreviewRule.shouldPlay(false, true, 1, false) shouldBe false
		TrailerPreviewRule.shouldPlay(true, false, 1, false) shouldBe false
		TrailerPreviewRule.shouldPlay(true, true, 0, false) shouldBe false
		TrailerPreviewRule.shouldPlay(true, true, 1, true) shouldBe false
	}
})
