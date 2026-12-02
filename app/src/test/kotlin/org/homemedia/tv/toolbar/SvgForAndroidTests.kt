package org.homemedia.tv.toolbar

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SvgForAndroidTests : FunSpec({
	test("a tspan starting with a space keeps it") {
		svgForAndroid("<text><tspan font-weight='800'>Home Media</tspan><tspan font-weight='500'> Server</tspan></text>") shouldBe
			"<text><tspan font-weight='800'>Home Media</tspan> <tspan font-weight='500'>Server</tspan></text>"
	}

	test("plain tspans and other elements are left alone") {
		svgForAndroid("<tspan>A</tspan><tspanx> B</tspanx><text> C</text>") shouldBe "<tspan>A</tspan><tspanx> B</tspanx><text> C</text>"
		svgForAndroid("<tspan>\n  A</tspan>") shouldBe " <tspan>A</tspan>"
	}
})
