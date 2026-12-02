package org.homemedia.tv.faststart

import java.net.URI

/** Minimal HLS playlist reader: enough to learn codecs/resolution and target duration. */
data class HlsPlaylist(
	val isValid: Boolean,
	val isMaster: Boolean,
	val variants: List<Variant>,
	val targetDurationSeconds: Int?,
	val segments: List<String>,
) {
	data class Variant(
		val uri: String,
		val bandwidth: Long,
		val width: Int?,
		val height: Int?,
		val codecs: String?,
	)

	/** Highest-bandwidth variant that has video (or no codec info), else null. */
	fun bestVideoVariant(): Variant? = variants
		.filter { v -> v.codecs == null || v.width != null || DirectPlayDecider.splitCodecs(v.codecs).first != null }
		.maxByOrNull { it.bandwidth }

	companion object {
		fun parse(text: String, baseUrl: String): HlsPlaylist {
			val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
			if (lines.firstOrNull()?.startsWith("#EXTM3U") != true) return HlsPlaylist(false, false, emptyList(), null, emptyList())
			val variants = mutableListOf<Variant>()
			val segments = mutableListOf<String>()
			var target: Int? = null
			var pendingInf: Map<String, String>? = null
			var expectSegment = false
			for (line in lines.drop(1)) {
				when {
					line.startsWith("#EXT-X-STREAM-INF:") -> pendingInf = attributes(line.substringAfter(':'))
					line.startsWith("#EXT-X-TARGETDURATION:") -> target = line.substringAfter(':').trim().toDoubleOrNull()?.toInt()
					line.startsWith("#EXTINF:") -> expectSegment = true
					line.startsWith("#") -> Unit
					pendingInf != null -> {
						val a = pendingInf
						val res = a["RESOLUTION"]?.split('x')
						variants += Variant(
							uri = resolve(baseUrl, line),
							bandwidth = a["BANDWIDTH"]?.toLongOrNull() ?: 0,
							width = res?.getOrNull(0)?.toIntOrNull(),
							height = res?.getOrNull(1)?.toIntOrNull(),
							codecs = a["CODECS"],
						)
						pendingInf = null
					}

					expectSegment -> {
						segments += resolve(baseUrl, line)
						expectSegment = false
					}
				}
			}
			return HlsPlaylist(true, variants.isNotEmpty(), variants, target, segments)
		}

		fun attributes(list: String): Map<String, String> {
			val out = linkedMapOf<String, String>()
			var i = 0
			while (i < list.length) {
				val eq = list.indexOf('=', i)
				if (eq < 0) break
				val key = list.substring(i, eq).trim()
				var j = eq + 1
				val value: String
				if (j < list.length && list[j] == '"') {
					val end = list.indexOf('"', j + 1).let { if (it < 0) list.length else it }
					value = list.substring(j + 1, end)
					j = end + 1
				} else {
					val end = list.indexOf(',', j).let { if (it < 0) list.length else it }
					value = list.substring(j, end)
					j = end
				}
				out[key] = value
				i = if (j < list.length && list[j] == ',') j + 1 else j
			}
			return out
		}

		fun resolve(base: String, ref: String): String = runCatching { URI(base).resolve(ref.trim()).toString() }.getOrDefault(ref)
	}
}
