package org.homemedia.tv.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.homemedia.tv.plugin.PluginVersionInfo

class UpdateCheckerTests : FunSpec({
	val day = 24 * 60 * 60 * 1000L

	test("plugin info wins when it names a newer app with an APK") {
		val plugin = PluginVersionInfo(latestAppVersion = "0.20.1-homemedia.4", apkUrl = "https://github.com/x/y/releases/download/v1/app-release.apk")
		UpdatePolicy.fromPlugin(plugin) shouldBe UpdateInfo("0.20.1-homemedia.4", plugin.apkUrl!!, null)
		UpdatePolicy.fromPlugin(PluginVersionInfo(latestAppVersion = "0.20.1-homemedia.4")) shouldBe null
		UpdatePolicy.fromPlugin(null) shouldBe null
	}

	test("only offers a strictly newer version") {
		val info = UpdateInfo("0.20.1-homemedia.4", "https://github.com/a/b/releases/download/v1/app-release.apk", null)
		UpdatePolicy.offer(info, "0.20.1-homemedia.3") shouldBe info
		UpdatePolicy.offer(info, "0.20.1-homemedia.4") shouldBe null
		UpdatePolicy.offer(info, "0.20.2-homemedia.1") shouldBe null
		UpdatePolicy.offer(null, "0.20.1-homemedia.1") shouldBe null
	}

	test("automatic checks run at most daily, manual always") {
		UpdatePolicy.shouldCheck(manual = false, enabled = true, lastCheck = 0, now = day) shouldBe true
		UpdatePolicy.shouldCheck(manual = false, enabled = true, lastCheck = day, now = day + 1000) shouldBe false
		UpdatePolicy.shouldCheck(manual = false, enabled = false, lastCheck = 0, now = day) shouldBe false
		UpdatePolicy.shouldCheck(manual = true, enabled = false, lastCheck = day, now = day + 1) shouldBe true
	}

	test("download urls are limited to https") {
		UpdatePolicy.isAllowedApkUrl("https://github.com/codemastervy/jellyfin-custom-tv/releases/download/v1/a.apk") shouldBe true
		UpdatePolicy.isAllowedApkUrl("http://evil.example/a.apk") shouldBe false
		UpdatePolicy.isAllowedApkUrl("https://github.com/a/b/c.zip") shouldBe false
	}

	test("a downloaded APK must be this app, signed with its key") {
		val installed = ApkIdentity("org.homemedia.tv", setOf("aa"))
		ApkCheck.problem(installed, ApkIdentity("org.homemedia.tv", setOf("aa"))) shouldBe null
		ApkCheck.problem(installed, ApkIdentity("org.homemedia.tv", setOf("bb", "aa"))) shouldBe null
		ApkCheck.problem(installed, null) shouldBe "The download isn't a valid app package"
		ApkCheck.problem(installed, ApkIdentity("org.homemedia.tv", setOf("bb"))) shouldBe "The update isn't signed with this app's key"
		ApkCheck.problem(installed, ApkIdentity("org.other", setOf("aa"))) shouldBe "The update is for another version of the app (org.other)"
	}
})
