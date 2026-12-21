package org.homemedia.tv.livetv.timeshift

/**
 * Keeps the segments of a live HLS media playlist that has already slid past, so the player can pause and rewind
 * further back than the channel's own short window. Each refresh of the channel's playlist goes through [update],
 * which returns the same playlist with the remembered older segments in front (up to [maxSeconds]).
 * Master playlists, VOD playlists and anything unreadable pass through unchanged. Pure, so it's tested.
 */
class TimeshiftPlaylist(private val maxSeconds: Double) {
	private data class Segment(val sequence: Long, val duration: Double, val lines: List<String>, val key: String?, val map: String?)

	private val segments = sortedMapOf<Long, Segment>()
	private var lastFirst = -1L

	/** Seconds of video remembered now. */
	val seconds: Double get() = segments.values.sumOf { it.duration }

	fun update(text: String): String {
		val lines = text.lines().map { it.trimEnd() }
		if (lines.firstOrNull()?.startsWith("#EXTM3U") != true) return text
		if (lines.any { it.startsWith("#EXT-X-STREAM-INF") || it.startsWith("#EXT-X-ENDLIST") }) return text
		if (lines.any { it.startsWith("#EXT-X-PLAYLIST-TYPE:VOD") || it.startsWith("#EXT-X-PLAYLIST-TYPE:EVENT") }) return text

		val header = mutableListOf<String>()
		var sequence = 0L
		var discontinuitySequence = 0L
		var key: String? = null
		var map: String? = null
		var pending = mutableListOf<String>()
		var duration = 0.0
		val incoming = mutableListOf<Segment>()
		var seenSegment = false
		for (line in lines.drop(1)) {
			when {
				line.isBlank() -> Unit
				line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
				line.startsWith("#EXT-X-KEY") -> key = line
				line.startsWith("#EXT-X-MAP") -> map = line
				line.startsWith("#EXTINF:") -> {
					duration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
					pending.add(line)
				}
				line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") -> discontinuitySequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
				line.startsWith("#EXT-X-DISCONTINUITY") || line.startsWith("#EXT-X-PROGRAM-DATE-TIME") ||
					line.startsWith("#EXT-X-BYTERANGE") || line.startsWith("#EXT-X-GAP") -> pending.add(line)
				line.startsWith("#") -> if (!seenSegment) header.add(line)
				else -> {
					seenSegment = true
					incoming.add(Segment(sequence + incoming.size, duration, pending + line, key, map))
					pending = mutableListOf()
					duration = 0.0
				}
			}
		}
		if (incoming.isEmpty()) return text
		val first = incoming.first().sequence

		// the channel restarted (numbering went back) or jumped past everything remembered: start again
		val last = segments.keys.lastOrNull()
		if (last != null && (first < lastFirst || first > last + 1)) segments.clear()
		lastFirst = first
		for (s in incoming) segments[s.sequence] = s
		while (segments.size > incoming.size && seconds > maxSeconds) segments.remove(segments.firstKey())
		// the discontinuity count at our first segment: the channel's, less the remembered discontinuities before its first
		val earlier = segments.values.count { it.sequence < first && it.lines.any { l -> l.startsWith("#EXT-X-DISCONTINUITY") } }
		val ourDiscontinuitySequence = (discontinuitySequence - earlier).coerceAtLeast(0)

		return buildString {
			append("#EXTM3U\n")
			header.filterNot { it.startsWith("#EXT-X-PLAYLIST-TYPE") }.forEach { append(it).append('\n') }
			append("#EXT-X-MEDIA-SEQUENCE:").append(segments.firstKey()).append('\n')
			if (ourDiscontinuitySequence > 0) append("#EXT-X-DISCONTINUITY-SEQUENCE:").append(ourDiscontinuitySequence).append('\n')
			var lastKey: String? = null
			var lastMap: String? = null
			for (s in segments.values) {
				if (s.key != lastKey && s.key != null) append(s.key).append('\n')
				if (s.map != lastMap && s.map != null) append(s.map).append('\n')
				lastKey = s.key
				lastMap = s.map
				s.lines.forEach { append(it).append('\n') }
			}
		}
	}
}
