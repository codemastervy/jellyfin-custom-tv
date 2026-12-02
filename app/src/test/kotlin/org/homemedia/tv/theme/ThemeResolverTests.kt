package org.homemedia.tv.theme

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.homemedia.tv.theme.css.CssParser
import java.io.File

class ThemeResolverTests : FunSpec({
	val resolver = ThemeResolver(ThemeTestSupport.spec)

	fun resolveReal(): JsonObject = resolver.resolve(
		listOf(
			CssParser.parse(ThemeTestSupport.fixture("nebula.css"), ThemeTestSupport.NEBULA_URL),
			CssParser.parse(ThemeTestSupport.fixture("branding-custom.css"), ThemeTestSupport.SERVER_CSS_URL),
		)
	)

	test("real Glass CSS resolves to the expected tokens") {
		val t = resolveReal()
		val colors = t["colors"]!!.jsonObject
		fun c(name: String) = colors[name]!!.jsonPrimitive.content
		c("accent") shouldBe "#FFFFFFFF" // overridden from Nebula cyan to white
		c("accent2") shouldBe "#FFF2F2F2"
		c("bg1") shouldBe "#FF050A0F" // from Nebula
		c("title") shouldBe "#FFFFFFFF" // homemedia-v2 override
		c("text") shouldBe "#FFF5F5F4"
		c("playButtonBackground") shouldBe "#FFFFFFFF"
		c("playButtonContent") shouldBe "#FF000000"
		c("buttonBackground") shouldBe "#1AFFFFFF" // var(--g2)
		c("buttonBorder") shouldBe "#1FFFFFFF" // var(--gl)
		c("progress") shouldBe "#FFFFFFFF"
		c("badgeText") shouldBe "#FF000000"
		c("pillFocusedBackground") shouldBe "#FFFFFFFF"
		c("pillFocusedText") shouldBe "#FF000000"
		c("cardBackground") shouldBe "#FF0C121C"
		t["lengths"]!!.jsonObject["cardRadius"]!!.jsonPrimitive.double shouldBe 14.0 // --gr override
		t["lengths"]!!.jsonObject["radius"]!!.jsonPrimitive.double shouldBe (10.4 plusOrMinus 0.001)
		t["numbers"]!!.jsonObject["cardFocusScale"]!!.jsonPrimitive.double shouldBe 1.035
		t["numbers"]!!.jsonObject["pageOverlayOpacity"]!!.jsonPrimitive.double shouldBe 0.55
		t["fontFamily"]!!.jsonPrimitive.content shouldBe "Inter"
		t["rings"]!!.jsonObject["focusRing"]!!.jsonObject["width"]!!.jsonPrimitive.double shouldBe 2.0
		t["glows"]!!.jsonObject["focusGlow"]!!.jsonObject["radius"]!!.jsonPrimitive.double shouldBe 32.0
		val logo = t["logo"]!!.jsonObject
		logo["type"]!!.jsonPrimitive.content shouldBe "svg"
		logo["value"]!!.jsonPrimitive.content shouldContain "Home Media"
		val page = t["backgrounds"]!!.jsonObject["pageBackground"]!!.jsonArray
		page.size shouldBe 3
		// accent-rgb is white in the override, so the first radial stop is translucent white
		page[0].jsonObject["stops"]!!.jsonArray[0].jsonObject["color"]!!.jsonPrimitive.content shouldBe "#29FFFFFF"
	}

	test("library tiles get the web's My Media gradients in order, plus the shine on top") {
		val tokens = ThemeTokens.fromJson(resolveReal())
		val first = tokens.backgrounds["libraryTile1"]!!.single() as org.homemedia.tv.theme.css.BackgroundLayer.Linear
		first.angle shouldBe (135.0 plusOrMinus 0.01)
		first.stops.map { it.color.toHex() } shouldBe listOf("#FFFF3D77", "#FF7B2FF7")
		val third = tokens.backgrounds["libraryTile3"]!!.single() as org.homemedia.tv.theme.css.BackgroundLayer.Linear
		third.stops.map { it.color.toHex() } shouldBe listOf("#FF21D4FD", "#FF2152FF")
		tokens.libraryTiles.size shouldBe 4
		tokens.backgrounds["libraryTileShine"]!!.single().shouldBeInstanceOf<org.homemedia.tv.theme.css.BackgroundLayer.Radial>()
	}

	test("without My Media gradients there are no library tiles") {
		val tokens = ThemeTokens.fromJson(resolver.resolve(listOf(CssParser.parse(":root{--jt-accent:#fff}"))))
		tokens.libraryTiles shouldBe emptyList()
	}

	test("output matches the shared golden file used by the plugin tests") {
		val golden = File(ThemeTestSupport.specDir, "fixtures/expected-tokens.json")
		val actual = resolveReal()
		if (System.getenv("HOMEMEDIA_UPDATE_GOLDEN") == "1" || !golden.exists()) {
			golden.writeText(Json { prettyPrint = true }.encodeToString(JsonElement.serializer(), actual) + "\n")
		}
		Json.parseToJsonElement(golden.readText()) shouldBe actual
	}

	test("without the server CSS, Nebula defaults are used (cyan accent, theme logo URL)") {
		val t = resolver.resolve(listOf(CssParser.parse(ThemeTestSupport.fixture("nebula.css"), ThemeTestSupport.NEBULA_URL)))
		t["colors"]!!.jsonObject["accent"]!!.jsonPrimitive.content shouldBe "#FF06B6D4"
		t["logo"]!!.jsonObject["value"]!!.jsonPrimitive.content shouldBe
			"https://cdn.jsdelivr.net/gh/kingchenc/JellyThemes@master/assets/brand/jellythemes-logo.svg"
	}

	test("empty or malformed CSS falls back to defaults and never throws") {
		for (css in listOf("", "garbage {{{", ":root{--jt-accent:var(--jt-accent)}", ":root{--jt-accent:notacolor}")) {
			val t = resolver.resolve(listOf(CssParser.parse(css)))
			t["colors"]!!.jsonObject["accent"]!!.jsonPrimitive.content shouldBe "#FFFFFFFF"
			t["logo"] shouldBe JsonNull
			t["lengths"]!!.jsonObject["cardRadius"]!!.jsonPrimitive.double shouldBe 14.0
		}
	}

	test("var() cycles and fallbacks") {
		val vars = VarResolver(mapOf("--a" to "var(--b)", "--b" to "var(--a)", "--c" to "#123"))
		vars.substitute("var(--a)") shouldBe null
		vars.substitute("var(--missing, var(--c))") shouldBe "#123"
		vars.substitute("rgba(var(--rgb, 1,2,3), .5)") shouldBe "rgba(1,2,3, .5)"
	}

	test("important declarations beat later normal declarations; later wins otherwise") {
		val t = resolver.resolve(
			listOf(CssParser.parse(".itemProgressBarForeground{background:#111!important} .itemProgressBarForeground{background:#222}"))
		)
		t["colors"]!!.jsonObject["progress"]!!.jsonPrimitive.content shouldBe "#FF111111"
	}

	test("font imports are skipped, theme imports followed") {
		ThemeResolver.shouldFollowImport("https://fonts.googleapis.com/css2?family=Inter", ThemeTestSupport.spec) shouldBe false
		ThemeResolver.shouldFollowImport(ThemeTestSupport.NEBULA_URL, ThemeTestSupport.spec) shouldBe true
		ThemeResolver.shouldFollowImport("not a url", ThemeTestSupport.spec) shouldBe false
	}
})
