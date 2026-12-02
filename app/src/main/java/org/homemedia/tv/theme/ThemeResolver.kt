package org.homemedia.tv.theme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.homemedia.tv.theme.css.Argb
import org.homemedia.tv.theme.css.BackgroundLayer
import org.homemedia.tv.theme.css.CssImage
import org.homemedia.tv.theme.css.CssSheet
import org.homemedia.tv.theme.css.CssValues
import org.homemedia.tv.theme.css.GradientStop
import kotlin.math.roundToLong

/** One source in the mapping spec: a custom property or a selector + property. */
data class SpecSource(val variable: String?, val selector: String?, val property: String?, val pick: String?)

data class SpecToken(val name: String, val type: String, val sources: List<SpecSource>, val default: JsonElement)

data class ThemeSpec(val tokens: List<SpecToken>, val importSkipHosts: List<String>) {
	companion object {
		fun parse(json: String): ThemeSpec {
			val root = Json.parseToJsonElement(json).jsonObject
			val tokens = root["tokens"]!!.jsonObject.map { (name, def) ->
				val o = def.jsonObject
				SpecToken(
					name = name,
					type = o["type"]!!.jsonPrimitive.content,
					sources = o["sources"]!!.jsonArray.map { s ->
						val so = s.jsonObject
						SpecSource(
							variable = so["var"]?.jsonPrimitive?.contentOrNull,
							selector = so["rule"]?.jsonPrimitive?.contentOrNull,
							property = so["prop"]?.jsonPrimitive?.contentOrNull,
							pick = so["pick"]?.jsonPrimitive?.contentOrNull,
						)
					},
					default = o["default"] ?: JsonNull,
				)
			}
			val skip = root["importSkipHosts"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
			return ThemeSpec(tokens, skip)
		}
	}
}

/**
 * Resolves theme tokens from a cascade of stylesheets (imports first, then the server's custom CSS)
 * according to the shared mapping spec. The output JSON is identical in shape to what the companion
 * plugin returns from /HomeMediaTv/Theme. Never throws for bad CSS; unresolvable tokens use defaults.
 */
class ThemeResolver(private val spec: ThemeSpec) {
	private data class Decl(val value: String, val important: Boolean, val order: Int, val baseUrl: String?)

	fun resolve(sheets: List<CssSheet>): JsonObject {
		val vars = HashMap<String, Decl>()
		val props = HashMap<String, Decl>() // key = "selector|property"
		var order = 0
		for (sheet in sheets) for (rule in sheet.rules) for (d in rule.declarations) {
			val decl = Decl(d.value, d.important, order++, sheet.baseUrl)
			if (d.property.startsWith("--")) {
				if (rule.selectors.any { it == ":root" || it == "html" }) put(vars, d.property, decl)
			} else {
				for (sel in rule.selectors) {
					put(props, "$sel|${d.property}", decl)
					// background-color is also a valid source when asking for "background"
					if (d.property == "background-color") put(props, "$sel|background", decl, weaker = true)
				}
			}
		}

		val resolver = VarResolver(vars.mapValues { it.value.value })
		val colors = linkedMapOf<String, JsonElement>()
		val lengths = linkedMapOf<String, JsonElement>()
		val numbers = linkedMapOf<String, JsonElement>()
		val backgrounds = linkedMapOf<String, JsonElement>()
		val rings = linkedMapOf<String, JsonElement>()
		val glows = linkedMapOf<String, JsonElement>()
		var font: JsonElement = JsonNull
		var logo: JsonElement = JsonNull

		for (token in spec.tokens) {
			val candidates = token.sources.mapNotNull { src ->
				val decl = when {
					src.variable != null -> vars[src.variable]
					src.selector != null && src.property != null -> props["${src.selector}|${src.property}"]
					else -> null
				} ?: return@mapNotNull null
				val resolved = resolver.substitute(decl.value) ?: return@mapNotNull null
				resolved to decl.baseUrl
			}
			when (token.type) {
				"color" -> colors[token.name] = JsonPrimitive(
					candidates.firstNotNullOfOrNull { (v, _) -> CssValues.findFirstColor(v) }?.toHex()
						?: token.default.jsonPrimitive.content
				)
				"length" -> lengths[token.name] = JsonPrimitive(round(
					candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseLength(v) }
						?: CssValues.parseLength(token.default.jsonPrimitive.content) ?: 0.0
				))
				"number" -> numbers[token.name] = JsonPrimitive(round(
					candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseNumber(v) }
						?: token.default.jsonPrimitive.doubleOrNull ?: 0.0
				))
				"scale" -> numbers[token.name] = JsonPrimitive(round(
					candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseScale(v) }
						?: token.default.jsonPrimitive.doubleOrNull ?: 1.0
				))
				"font" -> font = JsonPrimitive(
					candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseFontFamily(v) }
						?: token.default.jsonPrimitive.content
				)
				"image" -> logo = candidates.firstNotNullOfOrNull { (v, base) -> CssValues.parseImage(v, base) }
					?.let(::imageJson) ?: JsonNull
				"background" -> backgrounds[token.name] = candidates
					.firstNotNullOfOrNull { (v, _) -> CssValues.parseBackground(v) }
					?.let(::layersJson) ?: JsonNull
				"ring" -> rings[token.name] = (candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseRing(v) }
					?: CssValues.parseRing(token.default.jsonPrimitive.content))
					?.let { buildJsonObject { put("color", it.color.toHex()); put("width", round(it.width)) } } ?: JsonNull
				"glow" -> glows[token.name] = (candidates.firstNotNullOfOrNull { (v, _) -> CssValues.parseGlow(v) }
					?: CssValues.parseGlow(token.default.jsonPrimitive.content))
					?.let { buildJsonObject { put("color", it.color.toHex()); put("radius", round(it.radius)) } } ?: JsonNull
			}
		}

		return buildJsonObject {
			put("version", 1)
			put("colors", JsonObject(colors))
			put("lengths", JsonObject(lengths))
			put("numbers", JsonObject(numbers))
			put("fontFamily", font)
			put("logo", logo)
			put("backgrounds", JsonObject(backgrounds))
			put("rings", JsonObject(rings))
			put("glows", JsonObject(glows))
		}
	}

	private fun put(map: HashMap<String, Decl>, key: String, decl: Decl, weaker: Boolean = false) {
		val existing = map[key]
		if (existing == null) {
			map[key] = decl; return
		}
		if (weaker) return
		// Cascade: !important beats normal; otherwise later wins.
		if (existing.important && !decl.important) return
		map[key] = decl
	}

	private fun imageJson(img: CssImage): JsonObject = when (img) {
		is CssImage.Svg -> buildJsonObject { put("type", "svg"); put("value", img.svg) }
		is CssImage.Url -> buildJsonObject { put("type", "url"); put("value", img.url) }
	}

	private fun stopsJson(stops: List<GradientStop>) = buildJsonArray {
		for (s in stops) add(buildJsonObject {
			put("color", s.color.toHex())
			put("pos", s.position?.let { JsonPrimitive(round(it)) } ?: JsonNull)
		})
	}

	private fun layersJson(layers: List<BackgroundLayer>): JsonArray = buildJsonArray {
		for (l in layers) add(
			when (l) {
				is BackgroundLayer.Solid -> buildJsonObject { put("type", "solid"); put("color", l.color.toHex()) }
				is BackgroundLayer.Linear -> buildJsonObject {
					put("type", "linear"); put("angle", round(l.angle)); put("stops", stopsJson(l.stops))
				}
				is BackgroundLayer.Radial -> buildJsonObject {
					put("type", "radial")
					put("cx", round(l.cx)); put("cy", round(l.cy)); put("rx", round(l.rx)); put("ry", round(l.ry))
					put("stops", stopsJson(l.stops))
				}
			}
		)
	}

	companion object {
		fun round(v: Double): Double = (v * 1000).roundToLong() / 1000.0

		fun shouldFollowImport(url: String, spec: ThemeSpec): Boolean {
			val host = try {
				java.net.URI(url).host?.lowercase()
			} catch (_: Throwable) {
				null
			} ?: return false
			return spec.importSkipHosts.none { host == it || host.endsWith(".$it") }
		}

		@Suppress("unused")
		fun colorOf(hex: String?): Argb? = hex?.let(Argb::parseHex)
	}
}

/** Resolves var(--x, fallback) references with cycle and depth protection. */
class VarResolver(private val vars: Map<String, String>) {
	fun substitute(value: String, depth: Int = 0, seen: Set<String> = emptySet()): String? {
		if (depth > 16) return null
		val sb = StringBuilder()
		var i = 0
		while (i < value.length) {
			val idx = value.indexOf("var(", i, ignoreCase = true)
			if (idx == -1) {
				sb.append(value, i, value.length); break
			}
			sb.append(value, i, idx)
			// find matching ')'
			var depthP = 0
			var j = idx + 3
			var end = -1
			while (j < value.length) {
				when (value[j]) {
					'(' -> depthP++
					')' -> { depthP--; if (depthP == 0) { end = j; break } }
				}
				j++
			}
			if (end == -1) return null
			val inner = value.substring(idx + 4, end)
			val comma = inner.indexOf(',')
			val name = (if (comma == -1) inner else inner.substring(0, comma)).trim()
			val fallback = if (comma == -1) null else inner.substring(comma + 1).trim()
			val fromVar = if (name in seen) null else vars[name]?.let { substitute(it, depth + 1, seen + name) }
			val replacement = fromVar ?: fallback?.let { substitute(it, depth + 1, seen) } ?: return null
			sb.append(replacement)
			i = end + 1
		}
		return sb.toString()
	}
}
