package org.homemedia.tv.theme

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.homemedia.tv.theme.css.Argb
import org.homemedia.tv.theme.css.BackgroundLayer
import org.homemedia.tv.theme.css.CssImage
import org.homemedia.tv.theme.css.GradientStop

/**
 * Typed view of the resolved theme JSON (same format from the app resolver and /HomeMediaTv/Theme).
 * Colours are ARGB longs; lengths are CSS px (used 1:1 as dp on the TV).
 */
data class ThemeTokens(
	val colors: Map<String, Long>,
	val lengths: Map<String, Double>,
	val numbers: Map<String, Double>,
	val fontFamily: String,
	val logo: CssImage?,
	val pageBackground: List<BackgroundLayer>,
	val pageOverlay: List<BackgroundLayer>,
	val ringColor: Long,
	val ringWidth: Double,
	val glowColor: Long,
	val glowRadius: Double,
	/** Every resolved background token by name (pageBackground, libraryTile1…4, libraryTileShine, …). */
	val backgrounds: Map<String, List<BackgroundLayer>> = emptyMap(),
) {
	/** The web's My Media tile gradients in order (libraryTile1, 2, …), stopping at the first missing one. */
	val libraryTiles: List<List<BackgroundLayer>>
		get() = generateSequence(1) { it + 1 }.map { backgrounds["libraryTile$it"].orEmpty() }.takeWhile { it.isNotEmpty() }.toList()

	fun color(name: String): Long = colors[name] ?: FALLBACK_COLORS[name] ?: 0xFFFFFFFF

	val accent get() = color("accent")
	val bg1 get() = color("bg1")
	val bg2 get() = color("bg2")
	val bg3 get() = color("bg3")
	val title get() = color("title")
	val text get() = color("text")
	val text2 get() = color("text2")
	val text3 get() = color("text3")
	val cardRadius get() = lengths["cardRadius"] ?: 14.0
	val radius get() = lengths["radius"] ?: 10.4
	val focusScale get() = numbers["cardFocusScale"] ?: 1.04
	val overlayOpacity get() = numbers["pageOverlayOpacity"] ?: 1.0

	/** True when the theme font is Inter (bundled); anything else uses the system font. */
	val usesInter get() = fontFamily.startsWith("Inter", ignoreCase = true)

	companion object {
		private val FALLBACK_COLORS = mapOf(
			"accent" to 0xFFFFFFFF, "bg1" to 0xFF050A0F, "bg2" to 0xFF0A141A, "bg3" to 0xFF001A2E,
			"title" to 0xFFFFFFFF, "text" to 0xFFF5F5F4, "text2" to 0xB8F5F5F4, "text3" to 0x80F5F5F4,
			"pillFocusedText" to 0xFF000000, "playButtonContent" to 0xFF000000, "badgeText" to 0xFF000000,
		)

		fun parse(json: String): ThemeTokens = fromJson(Json.parseToJsonElement(json).jsonObject)

		fun fromJson(o: JsonObject): ThemeTokens {
			fun obj(name: String) = (o[name] as? JsonObject) ?: JsonObject(emptyMap())
			val colors = obj("colors").mapNotNull { (k, v) ->
				v.jsonPrimitive.contentOrNull?.let(Argb::parseHex)?.let { k to it.value }
			}.toMap()
			val lengths = obj("lengths").mapNotNull { (k, v) -> v.jsonPrimitive.doubleOrNull?.let { k to it } }.toMap()
			val numbers = obj("numbers").mapNotNull { (k, v) -> v.jsonPrimitive.doubleOrNull?.let { k to it } }.toMap()
			val logo = (o["logo"] as? JsonObject)?.let { l ->
				val value = l["value"]?.jsonPrimitive?.contentOrNull ?: return@let null
				when (l["type"]?.jsonPrimitive?.contentOrNull) {
					"svg" -> CssImage.Svg(value)
					"url" -> CssImage.Url(value)
					else -> null
				}
			}
			val bgs = obj("backgrounds")
			val ring = obj("rings")["focusRing"] as? JsonObject
			val glow = obj("glows")["focusGlow"] as? JsonObject
			return ThemeTokens(
				colors = colors,
				lengths = lengths,
				numbers = numbers,
				fontFamily = o["fontFamily"]?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() } ?: "Inter",
				logo = logo,
				pageBackground = (bgs["pageBackground"] as? JsonArray)?.let(::layers).orEmpty(),
				pageOverlay = (bgs["pageOverlay"] as? JsonArray)?.let(::layers).orEmpty(),
				ringColor = ring?.get("color")?.jsonPrimitive?.contentOrNull?.let(Argb::parseHex)?.value ?: 0xE6FFFFFF,
				ringWidth = ring?.get("width")?.jsonPrimitive?.doubleOrNull ?: 2.0,
				glowColor = glow?.get("color")?.jsonPrimitive?.contentOrNull?.let(Argb::parseHex)?.value ?: 0x2EFFFFFF,
				glowRadius = glow?.get("radius")?.jsonPrimitive?.doubleOrNull ?: 32.0,
				backgrounds = bgs.mapNotNull { (k, v) -> (v as? JsonArray)?.let(::layers)?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap(),
			)
		}

		private fun stops(a: JsonArray?): List<GradientStop> = a.orEmpty().mapNotNull { s ->
			val so = s.jsonObject
			val c = so["color"]?.jsonPrimitive?.contentOrNull?.let(Argb::parseHex) ?: return@mapNotNull null
			GradientStop(c, so["pos"]?.let { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull() })
		}

		private fun layers(a: JsonArray): List<BackgroundLayer> = a.mapNotNull { l ->
			val lo = l as? JsonObject ?: return@mapNotNull null
			fun d(k: String, def: Double) = lo[k]?.jsonPrimitive?.doubleOrNull ?: def
			when (lo["type"]?.jsonPrimitive?.contentOrNull) {
				"solid" -> lo["color"]?.jsonPrimitive?.contentOrNull?.let(Argb::parseHex)?.let { BackgroundLayer.Solid(it) }
				"linear" -> BackgroundLayer.Linear(d("angle", 180.0), stops(lo["stops"]?.jsonArray))
				"radial" -> BackgroundLayer.Radial(d("cx", .5), d("cy", .5), d("rx", .5), d("ry", .5), stops(lo["stops"]?.jsonArray))
				else -> null
			}
		}
	}
}
