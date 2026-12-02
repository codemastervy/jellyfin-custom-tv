package org.homemedia.tv.theme.css

import kotlin.math.roundToInt

/** ARGB colour as 0xAARRGGBB. */
@JvmInline
value class Argb(val value: Long) {
	val alpha get() = ((value shr 24) and 0xFF).toInt()
	val red get() = ((value shr 16) and 0xFF).toInt()
	val green get() = ((value shr 8) and 0xFF).toInt()
	val blue get() = (value and 0xFF).toInt()

	fun toHex(): String = "#%02X%02X%02X%02X".format(alpha, red, green, blue)

	companion object {
		fun of(a: Int, r: Int, g: Int, b: Int) = Argb(
			(a.coerceIn(0, 255).toLong() shl 24) or (r.coerceIn(0, 255).toLong() shl 16) or
				(g.coerceIn(0, 255).toLong() shl 8) or b.coerceIn(0, 255).toLong()
		)

		fun parseHex(hex: String): Argb? {
			val h = hex.removePrefix("#")
			if (h.length != 8 || h.any { !it.isHexDigit() }) return null
			return Argb(h.toLong(16))
		}

		private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
	}
}

data class GradientStop(val color: Argb, val position: Double?)

sealed interface BackgroundLayer {
	data class Solid(val color: Argb) : BackgroundLayer
	/** [angle] in CSS degrees (0 = to top, 90 = to right, 180 = to bottom). */
	data class Linear(val angle: Double, val stops: List<GradientStop>) : BackgroundLayer
	/** Centre and radii are fractions of the view's width/height. */
	data class Radial(val cx: Double, val cy: Double, val rx: Double, val ry: Double, val stops: List<GradientStop>) : BackgroundLayer
}

data class Ring(val color: Argb, val width: Double)
data class Glow(val color: Argb, val radius: Double)

data class Shadow(val x: Double, val y: Double, val blur: Double, val spread: Double, val color: Argb?, val inset: Boolean)

sealed interface CssImage {
	data class Svg(val svg: String) : CssImage
	data class Url(val url: String) : CssImage
}

/** Parsers for individual CSS values. All return null on anything they don't understand. */
object CssValues {
	const val REM_PX = 16.0

	private val NAMED = mapOf(
		"white" to Argb.of(255, 255, 255, 255),
		"black" to Argb.of(255, 0, 0, 0),
		"transparent" to Argb.of(0, 0, 0, 0),
	)

	fun parseColor(raw: String): Argb? {
		val s = raw.trim().lowercase()
		NAMED[s]?.let { return it }
		if (s.startsWith("#")) return parseHexColor(s.substring(1))
		val fn = Regex("""^(rgba?)\((.*)\)$""").find(s) ?: return null
		val args = fn.groupValues[2].trim()
		val parts: List<String>
		var alphaPart: String? = null
		if (',' in args) {
			val p = args.split(',').map(String::trim)
			if (p.size !in 3..4) return null
			parts = p.take(3)
			alphaPart = p.getOrNull(3)
		} else {
			val slash = args.split('/').map(String::trim)
			parts = slash[0].split(Regex("""\s+""")).filter { it.isNotEmpty() }
			if (parts.size != 3) return null
			alphaPart = slash.getOrNull(1)
		}
		val rgb = parts.map { channel(it) ?: return null }
		val a = alphaPart?.let { alpha(it) ?: return null } ?: 1.0
		return Argb.of((a * 255).roundToInt(), rgb[0], rgb[1], rgb[2])
	}

	private fun channel(s: String): Int? = if (s.endsWith("%")) {
		s.dropLast(1).toDoubleOrNull()?.let { (it * 2.55).roundToInt() }
	} else s.toDoubleOrNull()?.roundToInt()

	private fun alpha(s: String): Double? = if (s.endsWith("%")) {
		s.dropLast(1).toDoubleOrNull()?.div(100)
	} else s.toDoubleOrNull()

	private fun parseHexColor(h: String): Argb? {
		if (h.any { !(it in '0'..'9' || it in 'a'..'f') }) return null
		fun d(c: Char) = c.digitToInt(16)
		return when (h.length) {
			3 -> Argb.of(255, d(h[0]) * 17, d(h[1]) * 17, d(h[2]) * 17)
			4 -> Argb.of(d(h[3]) * 17, d(h[0]) * 17, d(h[1]) * 17, d(h[2]) * 17)
			6 -> Argb.of(255, h.substring(0, 2).toInt(16), h.substring(2, 4).toInt(16), h.substring(4, 6).toInt(16))
			8 -> Argb.of(h.substring(6, 8).toInt(16), h.substring(0, 2).toInt(16), h.substring(2, 4).toInt(16), h.substring(4, 6).toInt(16))
			else -> null
		}
	}

	/** Find the first colour token inside a compound value (border, box-shadow, background...). */
	fun findFirstColor(value: String): Argb? {
		parseColor(value)?.let { return it }
		for (token in tokens(value)) parseColor(token)?.let { return it }
		return null
	}

	/** Split a value into top-level space separated tokens, keeping functions intact. */
	fun tokens(value: String): List<String> {
		val out = mutableListOf<String>()
		val sb = StringBuilder()
		var depth = 0
		for (c in value) {
			when {
				c == '(' -> { depth++; sb.append(c) }
				c == ')' -> { if (depth > 0) depth--; sb.append(c) }
				c.isWhitespace() && depth == 0 -> if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() }
				else -> sb.append(c)
			}
		}
		if (sb.isNotEmpty()) out += sb.toString()
		return out
	}

	/** Length in px. Supports px, em, rem and unitless 0. */
	fun parseLength(raw: String): Double? {
		val s = raw.trim().lowercase()
		if (s == "0") return 0.0
		val m = Regex("""^(-?\d*\.?\d+)(px|em|rem)$""").find(s) ?: return null
		val v = m.groupValues[1].toDouble()
		return when (m.groupValues[2]) {
			"px" -> v
			else -> v * REM_PX
		}
	}

	fun parseNumber(raw: String): Double? = raw.trim().toDoubleOrNull()

	/** `scale(1.035)` inside a transform, or a plain number. Clamped to a sane focus range. */
	fun parseScale(raw: String): Double? {
		val s = raw.trim().lowercase()
		val v = Regex("""scale\(\s*(\d*\.?\d+)""").find(s)?.groupValues?.get(1)?.toDoubleOrNull()
			?: s.toDoubleOrNull()
			?: return null
		return if (v in 1.0..1.2) v else null
	}

	fun parseShadows(raw: String): List<Shadow> = CssParser.splitTopLevel(raw, ',').mapNotNull { part ->
		val toks = tokens(part)
		var inset = false
		var color: Argb? = null
		val lengths = mutableListOf<Double>()
		for (t in toks) {
			when {
				t.equals("inset", true) -> inset = true
				parseLength(t) != null -> lengths += parseLength(t)!!
				parseColor(t) != null -> color = parseColor(t)
				else -> return@mapNotNull null
			}
		}
		if (lengths.size < 2) return@mapNotNull null
		Shadow(lengths[0], lengths[1], lengths.getOrElse(2) { 0.0 }, lengths.getOrElse(3) { 0.0 }, color, inset)
	}

	/** The focus ring: an outset shadow with no offset, no blur and a positive spread. */
	fun parseRing(raw: String): Ring? = parseShadows(raw)
		.firstOrNull { !it.inset && it.x == 0.0 && it.y == 0.0 && it.blur == 0.0 && it.spread > 0 && it.color != null }
		?.let { Ring(it.color!!, it.spread) }

	/** The focus glow: an outset shadow with no offset and a positive blur. */
	fun parseGlow(raw: String): Glow? = parseShadows(raw)
		.firstOrNull { !it.inset && it.x == 0.0 && it.y == 0.0 && it.blur > 0 && it.color != null }
		?.let { Glow(it.color!!, it.blur) }

	/** First family name in a font-family list, without quotes. */
	fun parseFontFamily(raw: String): String? = CssParser.splitTopLevel(raw, ',')
		.firstOrNull()
		?.trim()
		?.trim('"', '\'')
		?.trim()
		?.ifEmpty { null }

	/** url(...) value: data:image/svg+xml (percent-encoded or base64) or http(s), resolving relative URLs. */
	fun parseImage(raw: String, baseUrl: String?): CssImage? {
		val m = Regex("""^url\(\s*(['"]?)(.*)\1\s*\)$""", RegexOption.DOT_MATCHES_ALL).find(raw.trim()) ?: return null
		val url = m.groupValues[2].trim()
		if (url.startsWith("data:image/svg+xml", ignoreCase = true)) {
			val comma = url.indexOf(',')
			if (comma == -1) return null
			val meta = url.substring(0, comma)
			val data = url.substring(comma + 1)
			val svg = try {
				if (meta.contains(";base64", true)) String(java.util.Base64.getDecoder().decode(data), Charsets.UTF_8)
				else percentDecode(data)
			} catch (_: Throwable) {
				return null
			}
			return if (svg.contains("<svg", true)) CssImage.Svg(svg) else null
		}
		if (url.startsWith("http://", true) || url.startsWith("https://", true)) return CssImage.Url(url)
		if (url.startsWith("data:", true)) return null
		val base = baseUrl ?: return null
		return try {
			CssImage.Url(java.net.URI(base).resolve(url).toString())
		} catch (_: Throwable) {
			null
		}
	}

	fun percentDecode(s: String): String {
		val bytes = java.io.ByteArrayOutputStream()
		var i = 0
		while (i < s.length) {
			val c = s[i]
			if (c == '%' && i + 2 < s.length) {
				val v = s.substring(i + 1, i + 3).toIntOrNull(16)
				if (v != null) {
					bytes.write(v); i += 3; continue
				}
			}
			bytes.write(c.toString().toByteArray(Charsets.UTF_8))
			i++
		}
		return bytes.toString(Charsets.UTF_8.name())
	}

	/** Background value -> layers (top layer first, as in CSS). */
	fun parseBackground(raw: String): List<BackgroundLayer>? {
		val layers = CssParser.splitTopLevel(raw, ',').map { part ->
			val p = part.trim()
			when {
				p.startsWith("linear-gradient(", true) -> parseLinear(inner(p)) ?: return null
				p.startsWith("radial-gradient(", true) -> parseRadial(inner(p)) ?: return null
				else -> BackgroundLayer.Solid(findFirstColor(p) ?: return null)
			}
		}
		return layers.ifEmpty { null }
	}

	private fun inner(fn: String): String = fn.substring(fn.indexOf('(') + 1, fn.lastIndexOf(')').let { if (it == -1) fn.length else it })

	private fun parseLinear(args: String): BackgroundLayer.Linear? {
		val parts = CssParser.splitTopLevel(args, ',')
		if (parts.isEmpty()) return null
		var angle = 180.0
		var stopParts = parts
		val first = parts[0].trim().lowercase()
		val deg = Regex("""^(-?\d*\.?\d+)deg$""").find(first)
		if (deg != null) {
			angle = deg.groupValues[1].toDouble(); stopParts = parts.drop(1)
		} else if (first.startsWith("to ")) {
			angle = when (first.removePrefix("to ").trim()) {
				"top" -> 0.0; "right" -> 90.0; "bottom" -> 180.0; "left" -> 270.0
				"top right", "right top" -> 45.0; "bottom right", "right bottom" -> 135.0
				"bottom left", "left bottom" -> 225.0; "top left", "left top" -> 315.0
				else -> 180.0
			}
			stopParts = parts.drop(1)
		}
		val stops = parseStops(stopParts) ?: return null
		return BackgroundLayer.Linear(angle, stops)
	}

	private fun parseRadial(args: String): BackgroundLayer.Radial? {
		val parts = CssParser.splitTopLevel(args, ',')
		if (parts.isEmpty()) return null
		var cx = 0.5
		var cy = 0.5
		var rx = 0.5
		var ry = 0.5
		var stopParts = parts
		val first = parts[0].trim().lowercase()
		if (parseColor(tokens(first).firstOrNull() ?: "") == null) {
			stopParts = parts.drop(1)
			val atIdx = first.indexOf(" at ").let { if (first.startsWith("at ")) 0 else it }
			val sizePart = if (atIdx == -1) first else first.substring(0, atIdx).trim()
			val posPart = if (atIdx == -1) "" else first.substring(atIdx).trim().removePrefix("at").trim()
			val sizes = tokens(sizePart).mapNotNull { fraction(it) }
			if (sizes.size == 1) { rx = sizes[0]; ry = sizes[0] }
			if (sizes.size >= 2) { rx = sizes[0]; ry = sizes[1] }
			val pos = tokens(posPart).map { keywordPos(it) ?: fraction(it) }
			if (pos.isNotEmpty()) pos[0]?.let { cx = it }
			if (pos.size >= 2) pos[1]?.let { cy = it }
		}
		val stops = parseStops(stopParts) ?: return null
		return BackgroundLayer.Radial(cx, cy, rx, ry, stops)
	}

	private fun keywordPos(t: String): Double? = when (t) {
		"left", "top" -> 0.0; "center" -> 0.5; "right", "bottom" -> 1.0; else -> null
	}

	/** %, vw, vh -> fraction; px -> fraction of a 1080 high screen; 0 -> 0. */
	private fun fraction(t: String): Double? {
		val s = t.trim().lowercase()
		if (s == "0") return 0.0
		val m = Regex("""^(-?\d*\.?\d+)(%|vw|vh|px)$""").find(s) ?: return null
		val v = m.groupValues[1].toDouble()
		return when (m.groupValues[2]) {
			"px" -> v / 1080.0
			else -> v / 100.0
		}
	}

	private fun parseStops(parts: List<String>): List<GradientStop>? {
		if (parts.isEmpty()) return null
		val stops = parts.map { part ->
			val toks = tokens(part)
			val color = parseColor(toks.firstOrNull() ?: return null) ?: return null
			GradientStop(color, toks.getOrNull(1)?.let(::fraction))
		}
		return if (stops.size >= 1) stops else null
	}
}
