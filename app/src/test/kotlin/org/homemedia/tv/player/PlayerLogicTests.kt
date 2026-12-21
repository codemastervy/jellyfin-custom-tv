package org.homemedia.tv.player

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.HomeMediaJson
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentAction
import org.jellyfin.sdk.model.api.MediaSegmentType

class PlayerLogicTests : FunSpec({
	test("WebVTT times, with and without hours") {
		WebVtt.time("00:00:01.500") shouldBe 1500L
		WebVtt.time("01:02:03.004") shouldBe 3723004L
		WebVtt.time("02:03.5") shouldBe 123500L
		WebVtt.time("00:00:01,250") shouldBe 1250L
		WebVtt.time("nope") shouldBe null
	}

	test("WebVTT cues: header, notes, settings and tags are dropped") {
		val vtt = """
			WEBVTT

			NOTE made by hand

			1
			00:00:01.000 --> 00:00:03.000 line:10% align:center
			<i>Hello</i> &amp; welcome

			00:00:05.000 --> 00:00:07.000
			Two
			lines

			00:00:02.500 --> 00:00:04.000
			Overlap
		""".trimIndent()
		val cues = WebVtt.parse(vtt)
		cues.size shouldBe 3
		cues[0] shouldBe VttCue(1000, 3000, "Hello & welcome")
		cues[1].text shouldBe "Overlap"
		cues[2].text shouldBe "Two\nlines"
	}

	test("cue lookup: before, inside, overlap, gap and after") {
		val cues = WebVtt.parse("WEBVTT\n\n00:01.000 --> 00:03.000\nA\n\n00:02.500 --> 00:04.000\nB\n\n00:05.000 --> 00:06.000\nC\n")
		WebVtt.at(cues, 500) shouldBe ""
		WebVtt.at(cues, 1000) shouldBe "A"
		WebVtt.at(cues, 2700) shouldBe "A\nB"
		WebVtt.at(cues, 3500) shouldBe "B"
		WebVtt.at(cues, 4500) shouldBe ""
		WebVtt.at(cues, 5999) shouldBe "C"
		WebVtt.at(cues, 6000) shouldBe ""
		WebVtt.at(emptyList(), 10) shouldBe ""
	}

	test("Windows line endings and empty cues") {
		WebVtt.parse("WEBVTT\r\n\r\n00:01.000 --> 00:02.000\r\nHi\r\n\r\n00:03.000 --> 00:04.000\r\n\r\n").map { it.text } shouldBe listOf("Hi")
	}

	test("segment defaults from the dashboard, and the countdown without extras") {
		val defaults = mapOf("Intro" to "SKIP_AFTER_COUNTDOWN", "Outro" to "ASK_TO_SKIP", "Recap" to "BOGUS")
		HomeMediaSegments.adminDefault(MediaSegmentType.INTRO, defaults, extras = true) shouldBe MediaSegmentAction.SKIP_AFTER_COUNTDOWN
		HomeMediaSegments.adminDefault(MediaSegmentType.INTRO, defaults, extras = false) shouldBe MediaSegmentAction.ASK_TO_SKIP
		HomeMediaSegments.adminDefault(MediaSegmentType.OUTRO, defaults, extras = true) shouldBe MediaSegmentAction.ASK_TO_SKIP
		HomeMediaSegments.adminDefault(MediaSegmentType.RECAP, defaults, extras = true) shouldBe null
		HomeMediaSegments.adminDefault(MediaSegmentType.PREVIEW, defaults, extras = true) shouldBe null
	}

	test("skip button style: this TV first, then the dashboard, then the pill") {
		HomeMediaSegments.styleOf("Large", "Text") shouldBe SkipStyle.Large
		HomeMediaSegments.styleOf("", "Text") shouldBe SkipStyle.Text
		HomeMediaSegments.styleOf("", "nope") shouldBe SkipStyle.Pill
		HomeMediaSegments.styleOf("", null) shouldBe SkipStyle.Pill
	}

	test("skip button labels") {
		HomeMediaSegments.label(nextEpisode = false, countdownLeft = null) shouldBe "Skip"
		HomeMediaSegments.label(nextEpisode = true, countdownLeft = null) shouldBe "Next episode"
		HomeMediaSegments.label(nextEpisode = true, countdownLeft = 2) shouldBe "Next episode in 2"
		HomeMediaSegments.label(nextEpisode = false, countdownLeft = 3).startsWith("Skipping in 3") shouldBe true
	}

	test("Cinema Mode needs the dashboard switch and isn't switched off on this TV") {
		HomeMediaCinema.on(PlayerSettings(cinemaMode = true), "") shouldBe true
		HomeMediaCinema.on(PlayerSettings(cinemaMode = true), "off") shouldBe false
		HomeMediaCinema.on(PlayerSettings(cinemaMode = false), "") shouldBe false
	}

	test("second subtitle needs both switches") {
		HomeMediaDualSubs.on(PlayerSettings(dualSubtitles = true), true) shouldBe true
		HomeMediaDualSubs.on(PlayerSettings(dualSubtitles = true), false) shouldBe false
		HomeMediaDualSubs.on(PlayerSettings(dualSubtitles = false), true) shouldBe false
		HomeMediaDualSubs.on(null, true) shouldBe false
	}

	test("second subtitle look") {
		HomeMediaDualSubs.look("Large", "Yellow", "AboveFirst") shouldBe HomeMediaDualSubs.Look(28f, 0xFFFFEB3B.toInt(), top = false)
		HomeMediaDualSubs.look("nope", "nope", "Top").sizeSp shouldBe 22f
		HomeMediaDualSubs.look("Small", "White", "Top").top shouldBe true
	}

	test("player settings parse from the plugin's layout JSON, with defaults for missing keys") {
		val s = HomeMediaJson.decodeFromString(PlayerSettings.serializer(), """{"cinemaMode":true,"segmentDefaults":{"Intro":"SKIP"},"stallRecovery":true}""")
		s.cinemaMode shouldBe true
		s.dualSubtitles shouldBe true
		s.segmentDefaults shouldBe mapOf("Intro" to "SKIP")
		s.skipButtonStyle shouldBe "Pill"
	}

	test("cinema plan parses") {
		val plan = HomeMediaJson.decodeFromString(CinemaPlan.serializer(), """{"prerolls":[{"id":"abc","name":"Intro.mp4"}],"trailers":["0123"]}""")
		plan.prerolls shouldBe listOf(Preroll("abc", "Intro.mp4"))
		plan.trailers shouldBe listOf("0123")
		HomeMediaCinema.url("http://server:8096/", "abc") shouldBe "http://server:8096/HomeMediaTv/Cinema/File/abc"
	}
})
