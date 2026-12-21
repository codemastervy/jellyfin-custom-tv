package org.homemedia.tv.livetv.timeshift

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain

class TimeshiftTests : FunSpec({
	fun live(first: Long, count: Int = 3, extra: String = "") = buildString {
		append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:$first\n$extra")
		for (i in 0 until count) append("#EXTINF:2.0,\nseg${first + i}.ts\n")
	}

	fun uris(text: String) = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }

	test("older segments stay in the playlist as the channel's window slides") {
		val t = TimeshiftPlaylist(maxSeconds = 60.0)
		uris(t.update(live(10))) shouldBe listOf("seg10.ts", "seg11.ts", "seg12.ts")
		val out = t.update(live(12))
		uris(out) shouldBe listOf("seg10.ts", "seg11.ts", "seg12.ts", "seg13.ts", "seg14.ts")
		out shouldContain "#EXT-X-MEDIA-SEQUENCE:10\n"
		out shouldContain "#EXT-X-TARGETDURATION:2"
		t.seconds shouldBe 10.0
	}

	test("the buffer keeps at most maxSeconds but never less than the channel's own window") {
		val t = TimeshiftPlaylist(maxSeconds = 6.0)
		for (first in 0L..10L) t.update(live(first))
		uris(t.update(live(11))) shouldBe listOf("seg11.ts", "seg12.ts", "seg13.ts")
		val small = TimeshiftPlaylist(maxSeconds = 1.0)
		uris(small.update(live(0))) shouldBe listOf("seg0.ts", "seg1.ts", "seg2.ts")
	}

	test("a channel that restarts its numbering starts the buffer again") {
		val t = TimeshiftPlaylist(maxSeconds = 600.0)
		t.update(live(100))
		t.update(live(101))
		uris(t.update(live(0))) shouldBe listOf("seg0.ts", "seg1.ts", "seg2.ts")
		uris(t.update(live(50))) shouldBe listOf("seg50.ts", "seg51.ts", "seg52.ts")
	}

	test("master, VOD, event and finished playlists pass through untouched") {
		val t = TimeshiftPlaylist(60.0)
		val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmedia.m3u8\n"
		t.update(master) shouldBe master
		val vod = live(0) + "#EXT-X-ENDLIST\n"
		t.update(vod) shouldBe vod
		t.update("not a playlist") shouldBe "not a playlist"
		val event = live(0, extra = "#EXT-X-PLAYLIST-TYPE:EVENT\n")
		t.update(event) shouldBe event
	}

	test("keys and discontinuities are kept with their segments") {
		val t = TimeshiftPlaylist(600.0)
		t.update("#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXT-X-KEY:METHOD=AES-128,URI=\"k1\"\n#EXTINF:2,\na.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2,\nb.ts\n")
		val out = t.update("#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:2\n#EXT-X-DISCONTINUITY-SEQUENCE:1\n#EXT-X-KEY:METHOD=AES-128,URI=\"k2\"\n#EXTINF:2,\nc.ts\n")
		uris(out) shouldBe listOf("a.ts", "b.ts", "c.ts")
		out shouldContain "URI=\"k1\"\n#EXTINF:2,\na.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2,\nb.ts\n#EXT-X-KEY:METHOD=AES-128,URI=\"k2\"\n#EXTINF:2,\nc.ts"
		// one discontinuity is now inside our playlist, so the count before our first segment is 0
		out shouldNotContain "#EXT-X-DISCONTINUITY-SEQUENCE"
	}

	test("stall watchdog: re-prepare after 8 s stuck, fall back after 10 s more") {
		val w = StallWatchdog()
		w.tick(0, 0, wantsToPlay = true, buffering = true, playing = false) shouldBe StallWatchdog.Action.NONE
		w.tick(1000, 500, true, false, true) shouldBe StallWatchdog.Action.NONE // started
		w.tick(2000, 1500, true, false, true) shouldBe StallWatchdog.Action.NONE
		w.tick(3000, 1500, true, true, false) shouldBe StallWatchdog.Action.NONE // stuck from here
		w.tick(10_000, 1500, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.tick(11_000, 1500, true, true, false) shouldBe StallWatchdog.Action.REPREPARE
		w.tick(20_000, 1500, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.tick(21_000, 1500, true, true, false) shouldBe StallWatchdog.Action.FALLBACK
		w.recoveryCount shouldBe 2
	}

	test("stall watchdog: pause is never a stall, and moving again clears it") {
		val w = StallWatchdog()
		w.tick(0, 100, true, false, true)
		for (t in 1..30) w.tick(t * 1000L, 100, wantsToPlay = false, buffering = false, playing = false) shouldBe StallWatchdog.Action.NONE
		w.tick(31_000, 100, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.tick(35_000, 2000, true, false, true) shouldBe StallWatchdog.Action.NONE
		w.tick(44_000, 2000, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.recoveryCount shouldBe 0
	}

	test("stall watchdog: nothing before the first picture, and it gives up after 3 recoveries in 10 minutes") {
		val w = StallWatchdog(stallMs = 1000, retryMs = 1000, maxRecoveries = 3)
		w.tick(0, 0, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.tick(60_000, 0, true, true, false) shouldBe StallWatchdog.Action.NONE
		w.tick(61_000, 10, true, false, true)
		val actions = (62L..80L).map { w.tick(it * 1000, 10, true, true, false) }.filter { it != StallWatchdog.Action.NONE }
		actions shouldBe listOf(StallWatchdog.Action.REPREPARE, StallWatchdog.Action.FALLBACK, StallWatchdog.Action.REPREPARE, StallWatchdog.Action.GIVE_UP)
	}

	test("rewind and fast-forward stay inside the buffer; behind-live text") {
		LiveTvExtras.seekTarget(5_000, 60_000, -10_000) shouldBe 0
		LiveTvExtras.seekTarget(30_000, 60_000, -10_000) shouldBe 20_000
		LiveTvExtras.seekTarget(55_000, 60_000, 10_000) shouldBe 60_000
		LiveTvExtras.behindText(2_000) shouldBe "Live"
		LiveTvExtras.behindText(65_000) shouldBe "1:05 behind live"
		LiveTvExtras.on(true, true) shouldBe true
		LiveTvExtras.on(null, true) shouldBe false
		LiveTvExtras.on(true, false) shouldBe false
	}
})
