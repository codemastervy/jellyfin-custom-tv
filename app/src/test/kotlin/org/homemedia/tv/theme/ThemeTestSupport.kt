package org.homemedia.tv.theme

import java.io.File

object ThemeTestSupport {
	val specDir: File = File(System.getProperty("homemedia.specDir") ?: "../spec")

	val spec: ThemeSpec by lazy { ThemeSpec.parse(File(specDir, "shared/theme-mapping.json").readText()) }

	fun fixture(name: String): String = File(specDir, "fixtures/$name").readText()

	const val NEBULA_URL = "https://cdn.jsdelivr.net/gh/kingchenc/JellyThemes@master/Themes/Nebula/Nebula.css"
	const val SERVER_CSS_URL = "http://your-server:8096/Branding/Css"
}
