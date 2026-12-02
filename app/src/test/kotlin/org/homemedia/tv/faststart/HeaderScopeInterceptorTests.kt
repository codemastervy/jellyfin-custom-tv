package org.homemedia.tv.faststart

import com.sun.net.httpserver.HttpServer
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class HeaderScopeInterceptorTests : FunSpec({
	data class Seen(val server: String, val path: String, val referer: String?, val agent: String?)

	val seen = CopyOnWriteArrayList<Seen>()
	fun server(name: String, handler: (path: String) -> Pair<Int, Map<String, String>>): HttpServer =
		HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
			createContext("/") { ex ->
				seen += Seen(name, ex.requestURI.path, ex.requestHeaders.getFirst("Referer"), ex.requestHeaders.getFirst("User-Agent"))
				val (code, headers) = handler(ex.requestURI.path)
				headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
				val body = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\nseg.ts\n".toByteArray()
				ex.sendResponseHeaders(code, if (code == 200) body.size.toLong() else -1)
				if (code == 200) ex.responseBody.write(body)
				ex.close()
			}
			start()
		}

	// "edge" is reached as http://localhost:port (different host string), "origin" as http://127.0.0.1:port
	val edge = server("edge") { 200 to emptyMap() }
	val edgeUrl = "http://localhost:${edge.address.port}"
	val origin = server("origin") { path ->
		if (path == "/live.m3u8") 302 to mapOf("Location" to "$edgeUrl/live.m3u8") else 200 to emptyMap()
	}
	val originUrl = "http://127.0.0.1:${origin.address.port}"
	afterSpec {
		edge.stop(0)
		origin.stop(0)
	}

	test("headers go to the stream host and its redirect target only") {
		seen.clear()
		val headers = mapOf("Referer" to "https://site.example/", "User-Agent" to "ChannelAgent/1.0")
		val scope = HeaderScope("$originUrl/live.m3u8", headers)

		// Before the redirect has happened the edge host is not allowed
		ScopedHttp.get(scope, "$edgeUrl/other.m3u8")
		seen.last().referer shouldBe null

		val fetched = ScopedHttp.get(scope, "$originUrl/live.m3u8")!!
		fetched.finalUrl shouldBe "$edgeUrl/live.m3u8"
		val origReq = seen.first { it.server == "origin" }
		origReq.referer shouldBe "https://site.example/"
		origReq.agent shouldBe "ChannelAgent/1.0"
		val edgeReq = seen.last { it.server == "edge" && it.path == "/live.m3u8" }
		edgeReq.referer shouldBe "https://site.example/"
		edgeReq.agent shouldBe "ChannelAgent/1.0"
	}

	test("another channel's scope never sends this channel's headers") {
		seen.clear()
		val other = HeaderScope("https://cdn.elsewhere.example/a.m3u8", mapOf("Referer" to "https://secret.example/"))
		ScopedHttp.get(other, "$originUrl/seg.ts")
		seen.single().referer shouldBe null
	}

	test("probe follows redirects and records the final url and codecs") {
		val repo = HlsPlaylist.parse("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,CODECS=\"avc1.4d401f,mp4a.40.2\"\nv.m3u8\n", "$edgeUrl/live.m3u8")
		repo.bestVideoVariant()!!.uri shouldBe "$edgeUrl/v.m3u8"
	}
})
