package org.jellyfin.androidtv.util.sdk

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class TrailerUtilsTests : FunSpec({
	test("web trailers can be opened") {
		TrailerUtils.isWebAddress("https://www.youtube.com/watch?v=aaaaaaaaaaa") shouldBe true
		TrailerUtils.isWebAddress("HTTP://example.com/trailer.mp4") shouldBe true
	}

	test("trailers that point into other apps or files are ignored") {
		listOf("content://settings/secure", "file:///sdcard/a.apk", "market://details?id=x", "tel:111", "someapp://do", "", "youtube.com/watch")
			.forEach { TrailerUtils.isWebAddress(it) shouldBe false }
	}
})
