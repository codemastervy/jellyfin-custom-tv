package org.homemedia.tv.faststart

import android.content.Context
import androidx.core.content.FileProvider
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.homemedia.tv.plugin.FastStartInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * On the device, with the real ExoPlayer: a live HLS channel that needs a Referer and redirects from its
 * origin host to an edge host is played through the direct-play data path (scoped headers, playlists
 * from the network, segments through the cache). Checks that playback starts and that the channel's
 * headers reach only the stream host and its redirect target (approved condition C4).
 */
@RunWith(AndroidJUnit4::class)
class DirectPlayDeviceTest {
	private data class Seen(val server: String, val path: String, val referer: String?, val agent: String?)

	private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
	private val testAssets = InstrumentationRegistry.getInstrumentation().context.assets
	private val seen = CopyOnWriteArrayList<Seen>()
	private lateinit var origin: ServerSocket
	private lateinit var edge: ServerSocket
	private lateinit var other: ServerSocket
	private lateinit var cacheDir: File

	@Before
	fun setUp() {
		edge = serve("edge") { path -> edgeResponse(path) }
		origin = serve("origin") { path ->
			if (path == "/live/master.m3u8") Response(302, location = "http://localhost:${edge.localPort}/live/master.m3u8")
			else Response(404)
		}
		// a different host (the scope is per host, like the stream's CDN host): any loopback address works on Linux
		other = serve("other", bind = "0.0.0.0") { Response(200, body = "#EXTM3U\n".toByteArray()) }
		cacheDir = File(context.cacheDir, "homemedia-device-test").apply { deleteRecursively() }
	}

	@After
	fun tearDown() {
		listOf(origin, edge, other).forEach { runCatching { it.close() } }
		cacheDir.deleteRecursively()
	}

	@Test
	fun directPlayStartsAndHeadersStayWithTheStream() {
		val info = FastStartInfo(
			channelId = "test",
			url = "http://127.0.0.1:${origin.localPort}/live/master.m3u8",
			headers = mapOf("Referer" to "https://player.example/", "User-Agent" to "ChannelAgent/1.0"),
			container = "hls",
			videoCodec = "avc1.42c01e",
			audioCodec = "mp4a.40.2",
		)
		val scope = HeaderScope.forInfo(info)
		val network = OkHttpDataSource.Factory(ScopedHttp.clientFor(scope))
		val cache = SimpleCache(cacheDir, NoOpCacheEvictor(), StandaloneDatabaseProvider(context))
		val cached = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(network)
		val factory = DataSource.Factory { PlaylistBypassDataSource(network.createDataSource(), cached.createDataSource()) }

		var player: ExoPlayer? = null
		var error: PlaybackException? = null
		val started = System.currentTimeMillis()
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync {
			player = ExoPlayer.Builder(context).build().apply {
				addListener(object : Player.Listener {
					override fun onPlayerError(e: PlaybackException) {
						error = e
					}
				})
				setMediaSource(HomeMediaLiveStart.createSource(info, factory))
				volume = 0f
				playWhenReady = true
				prepare()
			}
		}

		var playingAt = -1L
		var position = 0L
		var hasVideo = false
		while (System.currentTimeMillis() - started < 15_000 && error == null) {
			instrumentation.runOnMainSync {
				val p = player!!
				if (p.isPlaying && playingAt < 0) playingAt = System.currentTimeMillis() - started
				position = p.currentPosition
				hasVideo = p.videoFormat != null
			}
			if (playingAt >= 0 && position > 500) break
			Thread.sleep(100)
		}
		instrumentation.runOnMainSync { player?.release() }
		cache.release()

		assertNull("playback error: ${error?.errorCodeName}", error)
		assertTrue("did not start playing within 15 s", playingAt >= 0)
		assertTrue("video track", hasVideo)

		// headers went to the origin and, after its redirect, the edge - for playlists and segments
		val originReq = seen.first { it.server == "origin" }
		assertEquals("https://player.example/", originReq.referer)
		assertEquals("ChannelAgent/1.0", originReq.agent)
		val edgeRequests = seen.filter { it.server == "edge" }
		assertTrue("edge requests", edgeRequests.any { it.path.endsWith(".ts") })
		edgeRequests.forEach { assertEquals("${it.path} referer", "https://player.example/", it.referer) }

		// a request to any other host with the same client carries none of them
		ScopedHttp.get(scope, "http://127.0.0.2:${other.localPort}/logo.png")
		val otherReq = seen.single { it.server == "other" }
		assertNull(otherReq.referer)
		assertTrue(otherReq.agent != "ChannelAgent/1.0")

		android.util.Log.i("HomeMediaDeviceTest", "direct play started in $playingAt ms")
	}

	@Test
	fun updateFileProviderServesTheDownloadedApk() {
		val apk = File(context.filesDir, "updates/homemedia-tv.apk").apply {
			parentFile!!.mkdirs()
			writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
		}
		try {
			val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
			assertEquals("content", uri.scheme)
			context.contentResolver.openInputStream(uri).use { assertNotNull(it); assertEquals(0x50, it!!.read()) }
		} finally {
			apk.delete()
		}
	}

	// --- a tiny HTTP/1.1 server (one request per connection) ---

	private class Response(val code: Int, val body: ByteArray = ByteArray(0), val type: String = "application/octet-stream", val location: String? = null)

	private fun edgeResponse(path: String): Response = when (path) {
		"/live/master.m3u8" -> Response(
			200,
			"#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=320x180,CODECS=\"avc1.42c01e,mp4a.40.2\"\nmedia.m3u8\n".toByteArray(),
			"application/vnd.apple.mpegurl",
		)
		// live playlist (no ENDLIST), like an IPTV channel
		"/live/media.m3u8" -> Response(
			200,
			buildString {
				append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n")
				for (i in 0..2) append("#EXTINF:2.0,\nseg$i.ts\n")
			}.toByteArray(),
			"application/vnd.apple.mpegurl",
		)
		else -> {
			val name = path.substringAfterLast('/')
			if (name.matches(Regex("seg[0-2]\\.ts"))) Response(200, testAssets.open("hls/$name").use { it.readBytes() }, "video/mp2t")
			else Response(404)
		}
	}

	private fun serve(name: String, bind: String = "127.0.0.1", handler: (String) -> Response): ServerSocket {
		val server = ServerSocket(0, 16, InetAddress.getByName(bind))
		thread(isDaemon = true, name = "test-$name") {
			while (!server.isClosed) {
				val socket = runCatching { server.accept() }.getOrNull() ?: break
				thread(isDaemon = true) { handle(name, socket, handler) }
			}
		}
		return server
	}

	private fun handle(name: String, socket: Socket, handler: (String) -> Response) = socket.use {
		val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
		val requestLine = input.readLine() ?: return@use
		val headers = mutableMapOf<String, String>()
		while (true) {
			val line = input.readLine() ?: break
			if (line.isEmpty()) break
			val colon = line.indexOf(':')
			if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
		}
		val path = requestLine.split(' ').getOrElse(1) { "/" }.substringBefore('?')
		seen += Seen(name, path, headers["referer"], headers["user-agent"])
		val r = handler(path)
		val head = buildString {
			append("HTTP/1.1 ${r.code} X\r\n")
			append("Content-Length: ${r.body.size}\r\n")
			append("Content-Type: ${r.type}\r\n")
			r.location?.let { l -> append("Location: $l\r\n") }
			append("Connection: close\r\n\r\n")
		}
		val out = it.getOutputStream()
		out.write(head.toByteArray(Charsets.ISO_8859_1))
		out.write(r.body)
		out.flush()
	}
}
