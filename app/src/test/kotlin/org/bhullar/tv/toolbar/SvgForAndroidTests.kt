package org.bhullar.tv.toolbar

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SvgForAndroidTests : FunSpec({
	test("a tspan starting with a space keeps it") {
		svgForAndroid("<text><tspan font-weight='800'>Bhullar Family</tspan><tspan font-weight='500'> Media Server</tspan></text>") shouldBe
			"<text><tspan font-weight='800'>Bhullar Family</tspan> <tspan font-weight='500'>Media Server</tspan></text>"
	}

	test("plain tspans and other elements are left alone") {
		svgForAndroid("<tspan>A</tspan><tspanx> B</tspanx><text> C</text>") shouldBe "<tspan>A</tspan><tspanx> B</tspanx><text> C</text>"
		svgForAndroid("<tspan>\n  A</tspan>") shouldBe " <tspan>A</tspan>"
	}
})
