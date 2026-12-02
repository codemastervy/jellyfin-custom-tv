package org.homemedia.tv.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class AppVersionTests : FunSpec({
	test("version comparison") {
		AppVersion.isNewer("0.20.1-homemedia.4", "0.20.1-homemedia.3") shouldBe true
		AppVersion.isNewer("v0.20.2-homemedia.1", "0.20.1-homemedia.9") shouldBe true
		AppVersion.isNewer("0.20.1-homemedia.3", "0.20.1-homemedia.3") shouldBe false
		AppVersion.isNewer("0.20.1-homemedia.2", "0.20.1-homemedia.3") shouldBe false
		AppVersion.isNewer("0.21.0-rc.1-homemedia.1", "0.20.9-homemedia.5") shouldBe true
		AppVersion.isNewer("0.21.0-homemedia.1", "0.21.0-rc.2-homemedia.4") shouldBe true
		AppVersion.isNewer("0.21.0-rc.2-homemedia.1", "0.21.0-homemedia.1") shouldBe false
		AppVersion.isNewer("garbage", "0.20.1-homemedia.1") shouldBe false
		AppVersion.isNewer("0.20.1-homemedia.1", "0.0.0-dev.1") shouldBe true
		AppVersion.parse("0.20.1") shouldBe AppVersion(0, 20, 1, null, 0)
	}

	test("GitHub release parsing picks the signed release APK and skips drafts/pre-releases") {
		val json = """
			{"tag_name":"v0.20.1-homemedia.2","body":"Notes","draft":false,"prerelease":false,
			 "assets":[{"name":"homemedia-tv-v0.20.1-homemedia.2-debug.apk","browser_download_url":"https://x/debug.apk"},
			           {"name":"homemedia-tv-v0.20.1-homemedia.2-release.apk","browser_download_url":"https://x/release.apk"},
			           {"name":"homemedia-tv-companion_1.0.0.0.zip","browser_download_url":"https://x/plugin.zip"}]}
		""".trimIndent()
		ReleaseParser.fromGithub(json) shouldBe UpdateInfo("0.20.1-homemedia.2", "https://x/release.apk", "Notes")
		ReleaseParser.fromGithub(json.replace("\"prerelease\":false", "\"prerelease\":true")) shouldBe null
		ReleaseParser.fromGithub("""{"tag_name":"v1","assets":[]}""") shouldBe null
		ReleaseParser.fromGithub("nope") shouldBe null
	}
})
