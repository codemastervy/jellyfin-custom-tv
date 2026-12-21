package org.homemedia.tv.player

/** One WebVTT cue: start and end in milliseconds, plain text (tags removed). */
data class VttCue(val startMs: Long, val endMs: Long, val text: String)

/** A small WebVTT reader for the second subtitle track: timings and text only, styling dropped. Pure, so it's tested. */
object WebVtt {
	private val timing = Regex("""^\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s+-->\s+((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})""")
	private val tag = Regex("""<[^>]*>""")

	/** "01:02:03.500" or "02:03.5" in milliseconds, or null. */
	fun time(value: String): Long? {
		val parts = value.trim().replace(',', '.').split(':')
		if (parts.size !in 2..3) return null
		val secParts = parts.last().split('.')
		val sec = secParts[0].toLongOrNull() ?: return null
		val frac = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0
		val min = parts[parts.size - 2].toLongOrNull() ?: return null
		val hour = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0
		return ((hour * 60 + min) * 60 + sec) * 1000 + frac
	}

	private fun clean(line: String): String = tag.replace(line, "")
		.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&lrm;", "").replace("&rlm;", "")
		.trim()

	/** Cues sorted by start time. NOTE, STYLE and REGION blocks and cue settings are skipped. */
	fun parse(text: String): List<VttCue> {
		val cues = mutableListOf<VttCue>()
		val lines = text.replace("\r\n", "\n").replace('\r', '\n').lines()
		var i = 0
		while (i < lines.size) {
			val match = timing.find(lines[i])
			if (match == null) { i++; continue }
			val start = time(match.groupValues[1])
			val end = time(match.groupValues[2])
			i++
			val body = mutableListOf<String>()
			while (i < lines.size && lines[i].isNotBlank()) {
				if (timing.find(lines[i]) != null) break
				clean(lines[i]).takeIf { it.isNotEmpty() }?.let(body::add)
				i++
			}
			if (start != null && end != null && end > start && body.isNotEmpty()) cues += VttCue(start, end, body.joinToString("\n"))
		}
		return cues.sortedBy { it.startMs }
	}

	/** Text of every cue showing at [positionMs], oldest first, or "" when none. */
	fun at(cues: List<VttCue>, positionMs: Long): String {
		if (cues.isEmpty()) return ""
		// last cue starting at or before the position
		var lo = 0
		var hi = cues.size - 1
		var last = -1
		while (lo <= hi) {
			val mid = (lo + hi) ushr 1
			if (cues[mid].startMs <= positionMs) { last = mid; lo = mid + 1 } else hi = mid - 1
		}
		if (last < 0) return ""
		val showing = ArrayList<String>(2)
		// overlapping cues are rare and short; look back a little
		var k = last
		while (k >= 0 && last - k < 20) {
			val cue = cues[k]
			if (positionMs < cue.endMs) showing.add(cue.text)
			k--
		}
		return showing.asReversed().joinToString("\n")
	}
}
