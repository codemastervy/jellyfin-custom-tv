package org.homemedia.tv.theme

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class ThemeSourceTests : FunSpec({
	val server = buildJsonObject { put("from", JsonPrimitive("server")) }
	val plugin = buildJsonObject { put("from", JsonPrimitive("plugin")) }

	test("the server's own CSS wins, so the TV matches the web even with an older plugin") {
		var pluginAsked = false
		ThemeRepository.pickTheme({ server }, { pluginAsked = true; plugin }) shouldBe server
		pluginAsked shouldBe false
	}

	test("the plugin's copy is only used when the server CSS can't be read") {
		ThemeRepository.pickTheme({ null }, { plugin }) shouldBe plugin
	}

	test("nothing readable keeps the cached theme") {
		ThemeRepository.pickTheme({ null }, { null }) shouldBe null
	}
})
