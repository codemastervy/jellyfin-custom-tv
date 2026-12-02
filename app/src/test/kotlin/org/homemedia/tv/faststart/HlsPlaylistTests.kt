package org.homemedia.tv.faststart

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class HlsPlaylistTests : FunSpec({
	test("master playlist: variants with codecs, resolution, bandwidth and resolved urls") {
		val text = """
			#EXTM3U
			#EXT-X-VERSION:3
			#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2",FRAME-RATE=25
			720/index.m3u8
			#EXT-X-STREAM-INF:BANDWIDTH=5000000,AVERAGE-BANDWIDTH=4500000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
			https://cdn2.example.com/1080/index.m3u8
			#EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
			audio.m3u8
		""".trimIndent()
		val p = HlsPlaylist.parse(text, "https://cdn.example.com/live/master.m3u8")
		p.isMaster shouldBe true
		p.variants.size shouldBe 3
		val best = p.bestVideoVariant()!!
		best.uri shouldBe "https://cdn2.example.com/1080/index.m3u8"
		best.width shouldBe 1920
		best.height shouldBe 1080
		best.bandwidth shouldBe 5_000_000
		best.codecs shouldBe "avc1.640028,mp4a.40.2"
		p.variants[0].uri shouldBe "https://cdn.example.com/live/720/index.m3u8"
	}

	test("media playlist: target duration and segments, not a master") {
		val text = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-MEDIA-SEQUENCE:100\n#EXTINF:6.0,\nseg100.ts\n#EXTINF:6.0,\nseg101.ts\n"
		val p = HlsPlaylist.parse(text, "http://x/a/b.m3u8")
		p.isMaster shouldBe false
		p.targetDurationSeconds shouldBe 6
		p.segments shouldBe listOf("http://x/a/seg100.ts", "http://x/a/seg101.ts")
		p.bestVideoVariant() shouldBe null
	}

	test("not a playlist") {
		HlsPlaylist.parse("<html>", "http://x/").isValid shouldBe false
	}

	test("quoted attributes containing commas are kept together") {
		HlsPlaylist.attributes("BANDWIDTH=1,CODECS=\"a,b\",NAME=x") shouldBe mapOf("BANDWIDTH" to "1", "CODECS" to "a,b", "NAME" to "x")
	}
})
