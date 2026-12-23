package org.homemedia.tv.faststart

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.FastStartInfo

class FastStartLogicTests : FunSpec({
	val now = 10_000_000L
	fun info(
		url: String = "https://cdn.example.com/live/ch1/index.m3u8",
		v: String? = "avc1.64001f",
		a: String? = "mp4a.40.2",
		failedAt: Long? = null,
		container: String? = null,
	) = FastStartInfo("ch1", url, videoCodec = v, audioCodec = a, lastFailureAt = failedAt, container = container)

	test("direct play for H.264/HEVC + AAC/AC3 in HLS or TS") {
		DirectPlayDecider.decide(info(), true, now).direct shouldBe true
		DirectPlayDecider.decide(info(v = "hvc1.2.4.L120", a = "ac-3"), true, now).direct shouldBe true
		DirectPlayDecider.decide(info(url = "http://x/stream.ts", a = "ec-3"), true, now).direct shouldBe true
		DirectPlayDecider.decide(info(url = "http://x/live", container = "hls"), true, now).direct shouldBe true
		DirectPlayDecider.decide(info(a = null), true, now).direct shouldBe true // audio unknown is ok
	}

	test("no direct play when off, unknown, unsupported or recently failed") {
		DirectPlayDecider.decide(info(), false, now).direct shouldBe false
		DirectPlayDecider.decide(null, true, now).direct shouldBe false
		DirectPlayDecider.decide(info(v = "mpeg2video"), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(v = null), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(a = "opus"), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(url = "rtsp://x/ch.m3u8"), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(url = "https://x/movie.mpd"), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(failedAt = now - 60_000), true, now).direct shouldBe false
		DirectPlayDecider.decide(info(failedAt = now - 31 * 60_000), true, now).direct shouldBe true
	}

	test("HLS CODECS attribute is split into video and audio") {
		DirectPlayDecider.splitCodecs("avc1.64001f,mp4a.40.2") shouldBe ("avc1.64001f" to "mp4a.40.2")
		DirectPlayDecider.splitCodecs("mp4a.40.2, hvc1.1.6.L93") shouldBe ("hvc1.1.6.l93" to "mp4a.40.2")
		DirectPlayDecider.splitCodecs(null) shouldBe (null to null)
	}

	test("direct play attempt falls back on error or after 8 s without a frame, only once") {
		val a = DirectPlayAttempt("ch1", startedAt = 0)
		a.onTick(7_999) shouldBe false
		a.onTick(8_000) shouldBe true
		a.state shouldBe DirectPlayAttempt.State.FellBack
		a.onError() shouldBe false
		val b = DirectPlayAttempt("ch1", startedAt = 0)
		b.onError() shouldBe true
		val c = DirectPlayAttempt("ch1", startedAt = 0)
		c.onFirstFrame(2_400) shouldBe 2_400L
		c.onError() shouldBe false // errors after playback started are handled by the normal player
		c.onTick(9_000) shouldBe false
	}

	test("headers only go to the stream host and its redirect targets") {
		val scope = HeaderScope("https://cdn.example.com/live/a.m3u8", mapOf("Referer" to "https://site.example/"))
		scope.headersFor("https://cdn.example.com/live/seg1.ts") shouldBe mapOf("Referer" to "https://site.example/")
		scope.headersFor("http://your-server:8096/Videos/x") shouldBe emptyMap()
		scope.headersFor("https://logos.example.org/a.png") shouldBe emptyMap()
		scope.onRedirect("https://cdn.example.com/live/a.m3u8", "https://edge7.cdn2.example.net/a.m3u8")
		scope.headersFor("https://edge7.cdn2.example.net/seg.ts")["Referer"] shouldBe "https://site.example/"
		// a redirect from an unrelated host does not widen the scope
		scope.onRedirect("https://other.example/x", "https://evil.example/y")
		scope.headersFor("https://evil.example/y") shouldBe emptyMap()
		scope.headersFor("not a url") shouldBe emptyMap()
	}

	test("warm candidates: recent first, then favourites, direct-playable only, never more than N (max 5)") {
		val recent = listOf("r1", "r2", "r3")
		val favs = listOf("f1", "r2", "f2", "f3", "f4", "f5")
		WarmPlanner.candidates(recent, favs, 2, null) { true } shouldBe listOf("r1", "r2")
		WarmPlanner.candidates(listOf("r1"), favs, 3, null) { true } shouldBe listOf("r1", "f1", "r2")
		WarmPlanner.candidates(recent, favs, 9, null) { true }.size shouldBe 5
		WarmPlanner.candidates(recent, favs, 2, "r1") { true } shouldBe listOf("r2", "r3")
		WarmPlanner.candidates(recent, favs, 2, null) { it != "r1" } shouldBe listOf("r2", "r3")
		WarmPlanner.candidates(recent, favs, 0, null) { true } shouldBe emptyList()
	}

	test("idle gate: no warming in background, screensaver, or after 10 min without input") {
		val gate = IdleGate()
		gate.canWarm(0) shouldBe false
		gate.foreground = true
		gate.onInput(1_000)
		gate.canWarm(2_000) shouldBe true
		gate.canWarm(1_000 + 10 * 60_000) shouldBe false
		gate.onInput(700_000)
		gate.screensaver = true
		gate.canWarm(700_001) shouldBe false
	}

	test("live edge: only fresh playlists are used; per-channel budget about 10 s / 20 MB") {
		PreloadPolicy.isFresh(lastPlaylistRefreshAt = 1_000, now = 12_000, targetDurationMs = 6_000) shouldBe true
		PreloadPolicy.isFresh(1_000, 14_000, 6_000) shouldBe false
		PreloadPolicy.isFresh(0, 1, 6_000) shouldBe false
		PreloadPolicy.withinBudget(9_000, 10_000_000) shouldBe true
		PreloadPolicy.withinBudget(10_000, 1) shouldBe false
		PreloadPolicy.withinBudget(1, 21L * 1024 * 1024) shouldBe false
	}

	test("focus prefetch starts after 1 s of focus and is cancelled when focus moves") {
		class ManualScheduler : DelayScheduler {
			val tasks = mutableListOf<Pair<() -> Unit, BooleanArray>>()
			override fun schedule(delayMs: Long, block: () -> Unit): Cancellable {
				val cancelled = booleanArrayOf(false)
				tasks += block to cancelled
				return Cancellable { cancelled[0] = true }
			}
			fun runAll() = tasks.filter { !it.second[0] }.forEach { it.first() }.also { tasks.clear() }
		}

		val scheduler = ManualScheduler()
		val started = mutableListOf<String>()
		val cancelled = mutableListOf<String>()
		val p = FocusPrefetcher(scheduler) { id -> started += id; Cancellable { cancelled += id } }

		p.onFocus("a")
		p.onFocus("b") // moved before 1 s: "a" never prefetched
		scheduler.runAll()
		started shouldBe listOf("b")
		p.onFocus("c") // moving away cancels the running "b" prefetch
		cancelled shouldBe listOf("b")
		p.onFocusLost()
		scheduler.runAll()
		started shouldBe listOf("b")
	}

	test("a redirected stream address is only used while it is fresh") {
		val info = org.homemedia.tv.plugin.FastStartInfo(channelId = "a", url = "https://tv.example/a.m3u8", finalUrl = "https://cdn.example/a.m3u8?token=1", checkedAt = 1_000)
		StreamAddress.of(info, 2_000) shouldBe info.finalUrl
		StreamAddress.of(info, 1_001 + StreamAddress.REDIRECT_LIFE_MS) shouldBe info.url
		StreamAddress.of(info, 0) shouldBe info.url // the clock was set back
		StreamAddress.of(info.copy(finalUrl = null), 2_000) shouldBe info.url
	}
})
