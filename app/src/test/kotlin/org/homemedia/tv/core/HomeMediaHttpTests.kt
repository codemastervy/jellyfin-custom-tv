package org.homemedia.tv.core

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer

class HomeMediaHttpTests : FunSpec({
	/** Answers every call with [size] letters, without saying the size up front unless [declared] is given. */
	class Letters(val size: Long, val declared: Long = -1) {
		var sent = 0L
		private val source = object : Source {
			override fun read(sink: Buffer, byteCount: Long): Long {
				val n = minOf(byteCount, size - sent)
				if (n <= 0) return -1
				sink.write(ByteArray(n.toInt()) { 'a'.code.toByte() })
				sent += n
				return n
			}

			override fun timeout() = Timeout.NONE
			override fun close() = Unit
		}
		val http = HomeMediaHttp(
			OkHttpClient.Builder().addInterceptor { chain ->
				Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
					.body(source.buffer().asResponseBody(null, declared)).build()
			}.build(),
		)
	}

	test("ordinary replies come through whole") {
		val r = Letters(300_000).http.get("http://server.test/Branding/Css")
		r.ok shouldBe true
		r.body!!.length shouldBe 300_000
		Letters(HomeMediaHttp.MAX_BYTES).http.get("http://server.test/x").body!!.length.toLong() shouldBe HomeMediaHttp.MAX_BYTES
	}

	test("an endless reply is dropped early instead of filling the memory") {
		val endless = Letters(1L shl 40)
		endless.http.get("http://server.test/theme.css") shouldBe HttpResult(0, null)
		endless.sent shouldBeLessThan HomeMediaHttp.MAX_BYTES + 100_000
	}

	test("a reply that says it is too big is not read") {
		val big = Letters(1L shl 40, declared = 1L shl 40)
		big.http.get("http://server.test/theme.css").ok shouldBe false
		big.sent shouldBe 0L
	}
})
