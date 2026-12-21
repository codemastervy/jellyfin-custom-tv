package org.homemedia.tv.livetv

import android.content.res.AssetManager
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * A live HLS channel for the device tests, served from the test APK's three TS files: a 3-segment sliding window
 * that moves on one segment every 2 s, like an IPTV channel. [frozen] stops it moving (a stalled channel).
 */
class LiveTestServer(private val assets: AssetManager) {
	private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
	private val startedAt = System.currentTimeMillis()
	@Volatile var frozen = false
	@Volatile private var frozenSequence = 0L
	val requests = java.util.concurrent.CopyOnWriteArrayList<String>()

	val url get() = "http://127.0.0.1:${server.localPort}/live/media.m3u8"

	init {
		thread(isDaemon = true, name = "live-test-server") {
			while (!server.isClosed) {
				val socket = runCatching { server.accept() }.getOrNull() ?: break
				thread(isDaemon = true) { handle(socket) }
			}
		}
	}

	fun freeze() {
		frozenSequence = currentFirst()
		frozen = true
	}

	fun unfreeze() {
		frozen = false
	}

	private fun currentFirst(): Long = if (frozen) frozenSequence else (System.currentTimeMillis() - startedAt) / 2000

	fun playlist(first: Long): String = buildString {
		append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:$first\n")
		// discontinuities before the first listed segment: one before every third segment
		val before = if (first >= 1) (first - 1) / 3 else 0
		if (before > 0) append("#EXT-X-DISCONTINUITY-SEQUENCE:$before\n")
		for (n in first until first + 3) {
			if (n > 0 && n % 3 == 0L) append("#EXT-X-DISCONTINUITY\n")
			append("#EXTINF:2.0,\nseg$n.ts\n")
		}
	}

	private fun handle(socket: Socket) = socket.use {
		val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
		val requestLine = input.readLine() ?: return@use
		while (true) {
			val line = input.readLine() ?: break
			if (line.isEmpty()) break
		}
		val path = requestLine.split(' ').getOrElse(1) { "/" }.substringBefore('?')
		requests += path
		val (code, body, type) = when {
			path == "/live/media.m3u8" -> Triple(200, playlist(currentFirst()).toByteArray(), "application/vnd.apple.mpegurl")
			path.startsWith("/live/seg") && path.endsWith(".ts") -> {
				val n = path.removePrefix("/live/seg").removeSuffix(".ts").toLongOrNull()
				if (n == null) Triple(404, ByteArray(0), "text/plain")
				else Triple(200, assets.open("hls/seg${n % 3}.ts").use { s -> s.readBytes() }, "video/mp2t")
			}
			else -> Triple(404, ByteArray(0), "text/plain")
		}
		val out = it.getOutputStream()
		out.write("HTTP/1.1 $code X\r\nContent-Length: ${body.size}\r\nContent-Type: $type\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
		out.write(body)
		out.flush()
	}

	fun close() = runCatching { server.close() }
}
