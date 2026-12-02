package org.homemedia.tv.theme.css

/** One CSS declaration, e.g. `color: #fff !important`. */
data class CssDeclaration(val property: String, val value: String, val important: Boolean)

/** A style rule with its comma-separated selector list (normalised) and declarations. */
data class CssRule(val selectors: List<String>, val declarations: List<CssDeclaration>)

/** Result of parsing one stylesheet. [baseUrl] is used to resolve relative url(...) values. */
data class CssSheet(
	val imports: List<String>,
	val rules: List<CssRule>,
	val baseUrl: String? = null,
)

/**
 * A small, tolerant CSS parser. It understands comments, strings, @import, style rules and
 * declarations. Other at-rules (@media, @keyframes, @font-face, @supports, ...) are skipped
 * entirely. It never throws: malformed input produces a partial result.
 */
object CssParser {
	fun parse(text: String, baseUrl: String? = null): CssSheet {
		val imports = mutableListOf<String>()
		val rules = mutableListOf<CssRule>()
		val src = try {
			stripComments(text)
		} catch (_: Throwable) {
			return CssSheet(emptyList(), emptyList(), baseUrl)
		}
		var i = 0
		val n = src.length
		try {
			while (i < n) {
				i = skipWhitespace(src, i)
				if (i >= n) break
				if (src[i] == '}') {
					// stray closing brace
					i++
					continue
				}
				if (src[i] == '@') {
					val nameEnd = scanIdent(src, i + 1)
					val name = src.substring(i + 1, nameEnd).lowercase()
					val (preludeEnd, terminator) = scanUntil(src, nameEnd, setOf(';', '{'))
					val prelude = src.substring(nameEnd, preludeEnd).trim()
					if (terminator == ';' || terminator == null) {
						if (name == "import") parseImportUrl(prelude)?.let(imports::add)
						i = if (terminator == null) n else preludeEnd + 1
					} else {
						// block at-rule: skip it entirely (including nested blocks)
						i = skipBlock(src, preludeEnd)
					}
					continue
				}
				val (selEnd, terminator) = scanUntil(src, i, setOf('{', ';'))
				if (terminator != '{') {
					// garbage up to ';' or end - skip it
					i = if (terminator == null) n else selEnd + 1
					continue
				}
				val selectorText = src.substring(i, selEnd)
				val blockEnd = findBlockEnd(src, selEnd)
				val body = src.substring(selEnd + 1, minOf(blockEnd, n))
				val selectors = splitTopLevel(selectorText, ',').map(::normalizeSelector).filter { it.isNotEmpty() }
				if (selectors.isNotEmpty()) rules += CssRule(selectors, parseDeclarations(body))
				i = blockEnd + 1
			}
		} catch (_: Throwable) {
			// keep what we have
		}
		return CssSheet(imports, rules, baseUrl)
	}

	fun parseDeclarations(body: String): List<CssDeclaration> {
		val out = mutableListOf<CssDeclaration>()
		// Nested blocks inside a declaration body are not valid for our purposes; drop them.
		for (part in splitTopLevel(body, ';')) {
			if ('{' in part) continue
			val colon = indexOfTopLevel(part, ':')
			if (colon <= 0) continue
			val prop = part.substring(0, colon).trim().lowercase().let {
				// keep custom property case-sensitive as written, but they are lower-case in practice
				if (part.substring(0, colon).trim().startsWith("--")) part.substring(0, colon).trim() else it
			}
			if (prop.isEmpty() || prop.any { it.isWhitespace() }) continue
			var value = part.substring(colon + 1).trim()
			var important = false
			val bang = Regex("""!\s*important\s*$""", RegexOption.IGNORE_CASE).find(value)
			if (bang != null) {
				important = true
				value = value.substring(0, bang.range.first).trim()
			}
			out += CssDeclaration(prop, value, important)
		}
		return out
	}

	fun parseImportUrl(prelude: String): String? {
		val p = prelude.trim()
		val urlMatch = Regex("""^url\(\s*(['"]?)(.*?)\1\s*\)""", RegexOption.IGNORE_CASE).find(p)
		if (urlMatch != null) return urlMatch.groupValues[2].trim().ifEmpty { null }
		val strMatch = Regex("""^(['"])(.*?)\1""").find(p)
		return strMatch?.groupValues?.get(2)?.trim()?.ifEmpty { null }
	}

	fun normalizeSelector(s: String): String = s.trim().replace(Regex("""\s+"""), " ")

	internal fun stripComments(s: String): String {
		val sb = StringBuilder(s.length)
		var i = 0
		var quote: Char? = null
		while (i < s.length) {
			val c = s[i]
			if (quote != null) {
				sb.append(c)
				if (c == '\\' && i + 1 < s.length) {
					sb.append(s[i + 1]); i += 2; continue
				}
				if (c == quote) quote = null
				i++
				continue
			}
			if (c == '"' || c == '\'') {
				quote = c; sb.append(c); i++; continue
			}
			if (c == '/' && i + 1 < s.length && s[i + 1] == '*') {
				val end = s.indexOf("*/", i + 2)
				i = if (end == -1) s.length else end + 2
				sb.append(' ')
				continue
			}
			sb.append(c)
			i++
		}
		return sb.toString()
	}

	private fun skipWhitespace(s: String, start: Int): Int {
		var i = start
		while (i < s.length && s[i].isWhitespace()) i++
		return i
	}

	private fun scanIdent(s: String, start: Int): Int {
		var i = start
		while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '-' || s[i] == '_')) i++
		return i
	}

	/** Scan to the first top-level char in [stops], honouring strings and parentheses. */
	private fun scanUntil(s: String, start: Int, stops: Set<Char>): Pair<Int, Char?> {
		var i = start
		var depth = 0
		var quote: Char? = null
		while (i < s.length) {
			val c = s[i]
			when {
				quote != null -> {
					if (c == '\\') i++ else if (c == quote) quote = null
				}
				c == '"' || c == '\'' -> quote = c
				c == '(' -> depth++
				c == ')' -> if (depth > 0) depth--
				depth == 0 && c in stops -> return i to c
			}
			i++
		}
		return s.length to null
	}

	/** Given index of '{', return index of matching '}' (or s.length if unterminated). */
	private fun findBlockEnd(s: String, open: Int): Int {
		var i = open + 1
		var depth = 1
		var quote: Char? = null
		while (i < s.length) {
			val c = s[i]
			when {
				quote != null -> {
					if (c == '\\') i++ else if (c == quote) quote = null
				}
				c == '"' || c == '\'' -> quote = c
				c == '{' -> depth++
				c == '}' -> {
					depth--
					if (depth == 0) return i
				}
			}
			i++
		}
		return s.length
	}

	private fun skipBlock(s: String, open: Int): Int = findBlockEnd(s, open) + 1

	/** Split on [sep] at top level (outside strings and parentheses). */
	fun splitTopLevel(s: String, sep: Char): List<String> {
		val out = mutableListOf<String>()
		var depth = 0
		var quote: Char? = null
		var last = 0
		var i = 0
		while (i < s.length) {
			val c = s[i]
			when {
				quote != null -> {
					if (c == '\\') i++ else if (c == quote) quote = null
				}
				c == '"' || c == '\'' -> quote = c
				c == '(' -> depth++
				c == ')' -> if (depth > 0) depth--
				depth == 0 && c == sep -> {
					out += s.substring(last, i)
					last = i + 1
				}
			}
			i++
		}
		out += s.substring(minOf(last, s.length))
		return out.map { it.trim() }.filter { it.isNotEmpty() }
	}

	private fun indexOfTopLevel(s: String, ch: Char): Int {
		var depth = 0
		var quote: Char? = null
		var i = 0
		while (i < s.length) {
			val c = s[i]
			when {
				quote != null -> {
					if (c == '\\') i++ else if (c == quote) quote = null
				}
				c == '"' || c == '\'' -> quote = c
				c == '(' -> depth++
				c == ')' -> if (depth > 0) depth--
				depth == 0 && c == ch -> return i
			}
			i++
		}
		return -1
	}
}
