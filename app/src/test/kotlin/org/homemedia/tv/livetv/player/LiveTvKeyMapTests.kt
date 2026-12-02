package org.homemedia.tv.livetv.player

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LiveTvKeyMapTests : FunSpec({
	val idle = LiveKeyState(controlsVisible = false, upstreamPanelVisible = false, miniGuideVisible = false, numberActive = false)
	fun map(key: Int, state: LiveKeyState = idle, repeat: Int = 0) = LiveTvKeyMap.map(key, repeat, state)

	test("digits from the number row and the numpad start number entry") {
		map(KeyEvent.KEYCODE_7) shouldBe LiveKeyAction.Digit(7)
		map(KeyEvent.KEYCODE_NUMPAD_3) shouldBe LiveKeyAction.Digit(3)
	}

	test("channel keys always step; up/down step only while the controls are hidden") {
		map(KeyEvent.KEYCODE_CHANNEL_UP) shouldBe LiveKeyAction.Step(+1)
		map(KeyEvent.KEYCODE_CHANNEL_DOWN, idle.copy(controlsVisible = true)) shouldBe LiveKeyAction.Step(-1)
		map(KeyEvent.KEYCODE_DPAD_UP) shouldBe LiveKeyAction.Step(+1)
		map(KeyEvent.KEYCODE_DPAD_DOWN) shouldBe LiveKeyAction.Step(-1)
		map(KeyEvent.KEYCODE_DPAD_DOWN, idle.copy(controlsVisible = true)) shouldBe null
	}

	test("recall: last-channel key or long-press Back; short Back is left to upstream") {
		map(KeyEvent.KEYCODE_LAST_CHANNEL) shouldBe LiveKeyAction.Recall
		map(KeyEvent.KEYCODE_BACK, repeat = 1) shouldBe LiveKeyAction.Recall
		map(KeyEvent.KEYCODE_BACK) shouldBe null
	}

	test("OK opens the mini guide unless disabled or the controls are up") {
		map(KeyEvent.KEYCODE_DPAD_CENTER) shouldBe LiveKeyAction.OpenMiniGuide
		map(KeyEvent.KEYCODE_DPAD_CENTER, idle.copy(miniGuideEnabled = false)) shouldBe null
		map(KeyEvent.KEYCODE_DPAD_CENTER, idle.copy(controlsVisible = true)) shouldBe null
	}

	test("while typing a number: OK commits, Back deletes a digit") {
		val typing = idle.copy(numberActive = true)
		map(KeyEvent.KEYCODE_ENTER, typing) shouldBe LiveKeyAction.CommitNumber
		map(KeyEvent.KEYCODE_BACK, typing) shouldBe LiveKeyAction.Backspace
	}

	test("mini guide navigation") {
		val guide = idle.copy(miniGuideVisible = true)
		map(KeyEvent.KEYCODE_DPAD_LEFT, guide) shouldBe LiveKeyAction.MiniGuideMove(-1)
		map(KeyEvent.KEYCODE_DPAD_RIGHT, guide) shouldBe LiveKeyAction.MiniGuideMove(+1)
		map(KeyEvent.KEYCODE_DPAD_CENTER, guide) shouldBe LiveKeyAction.MiniGuideTune
		map(KeyEvent.KEYCODE_BACK, guide) shouldBe LiveKeyAction.MiniGuideClose
		map(KeyEvent.KEYCODE_DPAD_DOWN, guide) shouldBe LiveKeyAction.MiniGuideToControls
		map(KeyEvent.KEYCODE_5, guide) shouldBe LiveKeyAction.Digit(5)
	}

	test("upstream guide or chapter panel keeps all keys") {
		map(KeyEvent.KEYCODE_5, idle.copy(upstreamPanelVisible = true)) shouldBe null
		map(KeyEvent.KEYCODE_CHANNEL_UP, idle.copy(upstreamPanelVisible = true)) shouldBe null
	}

	test("uuid normalisation") {
		LiveTvPlayerHelper.normalizeUuid("0123456789abcdef0123456789abcdef") shouldBe "01234567-89ab-cdef-0123-456789abcdef"
		LiveTvPlayerHelper.normalizeUuid("x") shouldBe "x"
	}
})
