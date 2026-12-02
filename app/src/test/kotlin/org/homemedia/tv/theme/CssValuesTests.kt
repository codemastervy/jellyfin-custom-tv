package org.homemedia.tv.theme

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.homemedia.tv.theme.css.BackgroundLayer
import org.homemedia.tv.theme.css.CssImage
import org.homemedia.tv.theme.css.CssValues

class CssValuesTests : FunSpec({
	test("colours") {
		CssValues.parseColor("#fff")?.toHex() shouldBe "#FFFFFFFF"
		CssValues.parseColor("#06b6d4")?.toHex() shouldBe "#FF06B6D4"
		CssValues.parseColor("#0008")?.toHex() shouldBe "#88000000"
		CssValues.parseColor("rgba(255,255,255,.12)")?.toHex() shouldBe "#1FFFFFFF"
		CssValues.parseColor("rgb(10 20 30 / 50%)")?.toHex() shouldBe "#800A141E"
		CssValues.parseColor("white")?.toHex() shouldBe "#FFFFFFFF"
		CssValues.parseColor("hsl(1,2%,3%)").shouldBeNull()
		CssValues.parseColor("#ggg").shouldBeNull()
		CssValues.parseColor("rgba(1,2)").shouldBeNull()
		CssValues.findFirstColor("1px solid rgba(255,255,255,.12)")?.toHex() shouldBe "#1FFFFFFF"
	}

	test("lengths, scale, font") {
		CssValues.parseLength("14px") shouldBe 14.0
		CssValues.parseLength("0.65em") shouldBe 10.4
		CssValues.parseLength("1rem") shouldBe 16.0
		CssValues.parseLength("50%").shouldBeNull()
		CssValues.parseScale("translateY(-6px) scale(1.035)") shouldBe 1.035
		CssValues.parseScale("1.04") shouldBe 1.04
		CssValues.parseScale("scale(3)").shouldBeNull()
		CssValues.parseFontFamily("\"Inter\",system-ui,sans-serif") shouldBe "Inter"
	}

	test("ring and glow from the web hover box-shadow") {
		val shadow = "0 0 0 2px rgba(255,255,255,.9),0 18px 40px rgba(0,0,0,.6),0 0 32px rgba(255,255,255,.18)"
		CssValues.parseRing(shadow)!!.let { it.color.toHex() to it.width } shouldBe ("#E6FFFFFF" to 2.0)
		CssValues.parseGlow(shadow)!!.let { it.color.toHex() to it.radius } shouldBe ("#2EFFFFFF" to 32.0)
		CssValues.parseRing("inset 0 0 0 1px #fff").shouldBeNull()
	}

	test("gradients") {
		val layers = CssValues.parseBackground(
			"radial-gradient(70vw 55vh at 12% 0, rgba(255,255,255,0.16), rgba(255,255,255,0)),linear-gradient(180deg, #001a2e 0, #0a141a 40vh, #050a0f 100vh)"
		)!!
		val radial = layers[0] as BackgroundLayer.Radial
		listOf(radial.cx, radial.cy, radial.rx, radial.ry) shouldBe listOf(0.12, 0.0, 0.7, 0.55)
		val linear = layers[1] as BackgroundLayer.Linear
		linear.angle shouldBe 180.0
		linear.stops.map { it.position } shouldBe listOf(0.0, 0.4, 1.0)
		CssValues.parseBackground("radial-gradient(40% 35% at 15% 10%,rgba(120,140,255,.16),transparent 70%)")!![0]
			.shouldBeInstanceOf<BackgroundLayer.Radial>().stops[1].position shouldBe 0.7
		CssValues.parseBackground("#fff")!![0] shouldBe BackgroundLayer.Solid(CssValues.parseColor("#fff")!!)
		CssValues.parseBackground("conic-gradient(red, blue)").shouldBeNull()
	}

	test("images") {
		val svg = CssValues.parseImage("url(\"data:image/svg+xml,%3Csvg xmlns='x'%3E%3C/svg%3E\")", null)
		svg shouldBe CssImage.Svg("<svg xmlns='x'></svg>")
		CssValues.parseImage("url(\"../../assets/brand/logo.svg\")", "https://cdn.example.com/gh/a/Themes/Nebula/Nebula.css") shouldBe
			CssImage.Url("https://cdn.example.com/gh/a/assets/brand/logo.svg")
		CssValues.parseImage("url(logo.svg)", null).shouldBeNull()
		CssValues.parseImage("none", null).shouldBeNull()
	}
})
