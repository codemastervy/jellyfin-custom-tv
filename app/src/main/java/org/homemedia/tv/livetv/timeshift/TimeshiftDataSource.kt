package org.homemedia.tv.livetv.timeshift

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.util.concurrent.ConcurrentHashMap

/**
 * Live playlists go to the network and through [TimeshiftPlaylist] (one per playlist address), so the player sees a
 * longer window; segments go through the timeshift cache, so the older ones are still there to rewind to.
 */
@OptIn(UnstableApi::class)
class TimeshiftDataSource(
	private val network: DataSource,
	private val cached: DataSource,
	private val playlists: ConcurrentHashMap<String, TimeshiftPlaylist>,
	private val maxSeconds: Double,
) : DataSource {
	private var active: DataSource? = null
	private var bytes: ByteArray? = null
	private var position = 0
	private var uri: Uri? = null

	override fun addTransferListener(transferListener: TransferListener) {
		network.addTransferListener(transferListener)
		cached.addTransferListener(transferListener)
	}

	override fun open(dataSpec: DataSpec): Long {
		val path = dataSpec.uri.path.orEmpty().lowercase()
		uri = dataSpec.uri
		if (!(path.endsWith(".m3u8") || path.endsWith(".m3u"))) {
			active = cached
			return cached.open(dataSpec)
		}
		network.open(dataSpec)
		val text = try {
			val out = java.io.ByteArrayOutputStream()
			val buffer = ByteArray(16 * 1024)
			while (true) {
				val n = network.read(buffer, 0, buffer.size)
				if (n == C.RESULT_END_OF_INPUT) break
				out.write(buffer, 0, n)
				if (out.size() > 4 * 1024 * 1024) break
			}
			uri = network.uri ?: dataSpec.uri
			out.toString(Charsets.UTF_8.name())
		} finally {
			network.close()
		}
		val key = dataSpec.uri.toString()
		val rewritten = playlists.getOrPut(key) { TimeshiftPlaylist(maxSeconds) }.update(text)
		bytes = rewritten.toByteArray(Charsets.UTF_8)
		position = 0
		active = null
		return bytes!!.size.toLong()
	}

	override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
		val b = bytes ?: return active!!.read(buffer, offset, length)
		if (position >= b.size) return C.RESULT_END_OF_INPUT
		val n = minOf(length, b.size - position)
		System.arraycopy(b, position, buffer, offset, n)
		position += n
		return n
	}

	override fun getUri(): Uri? = active?.uri ?: uri

	override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

	override fun close() {
		active?.close()
		active = null
		bytes = null
	}
}
