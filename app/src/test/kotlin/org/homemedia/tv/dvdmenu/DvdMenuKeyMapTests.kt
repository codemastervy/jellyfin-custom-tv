package org.homemedia.tv.dvdmenu

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class DvdMenuKeyMapTests : FunSpec({
	test("D-pad moves, OK activates") {
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_DPAD_UP, 0) shouldBe DvdKeyAction.Move("up")
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_DPAD_RIGHT, 3) shouldBe DvdKeyAction.Move("right")
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_DPAD_CENTER, 0) shouldBe DvdKeyAction.Activate
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_ENTER, 1) shouldBe null // a held OK does not activate twice
	}

	test("Menu, Guide and long-press Back open the disc's root menu; Info the title menu") {
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_MENU, 0) shouldBe DvdKeyAction.DiscMenu("root")
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_GUIDE, 0) shouldBe DvdKeyAction.DiscMenu("root")
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_BACK, 1) shouldBe DvdKeyAction.DiscMenu("root")
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_INFO, 0) shouldBe DvdKeyAction.DiscMenu("title")
	}

	test("short Back exits on release, a long press does not") {
		DvdMenuKeyMap.map(KeyEvent.KEYCODE_BACK, 0) shouldBe null
		DvdMenuKeyMap.onBackUp(longPressed = false) shouldBe DvdKeyAction.Exit
		DvdMenuKeyMap.onBackUp(longPressed = true) shouldBe null
	}

	test("while a title plays only Menu/Guide and long-press Back are taken") {
		DvdMenuKeyMap.mapPlaying(KeyEvent.KEYCODE_MENU, 0) shouldBe DvdPlayKeyAction.BackToDiscMenu
		DvdMenuKeyMap.mapPlaying(KeyEvent.KEYCODE_BACK, 1) shouldBe DvdPlayKeyAction.BackToDiscMenu
		DvdMenuKeyMap.mapPlaying(KeyEvent.KEYCODE_BACK, 0) shouldBe null
		DvdMenuKeyMap.mapPlaying(KeyEvent.KEYCODE_DPAD_LEFT, 0) shouldBe null
	}

	test("optimistic highlight follows the button's links and ignores bad ones") {
		val buttons = listOf(
			DvdButton(1, 0, 0, 9, 9, up = 4, down = 2),
			DvdButton(2, 0, 10, 9, 19, up = 1, down = 9),
		)
		DvdMenuKeyMap.nextButton(buttons, 1, "down") shouldBe 2
		DvdMenuKeyMap.nextButton(buttons, 1, "up") shouldBe 1 // button 4 does not exist
		DvdMenuKeyMap.nextButton(buttons, 2, "down") shouldBe 2
		DvdMenuKeyMap.nextButton(buttons, 0, "down") shouldBe 0
	}

	test("stage fits 4:3 and 16:9 pictures and maps button rects") {
		val s = DvdStage.fit(1920f, 1080f, "4:3")
		s.width shouldBe 1440f
		s.left shouldBe 240f
		val w = DvdStage.fit(1920f, 1080f, "16:9")
		w.width shouldBe 1920f
		w.top shouldBe 0f
		val b = s.map(720, 480, 360, 240, 539, 299)
		b.left shouldBe (240f + 720f).plusOrMinus(0.01f)
		b.top shouldBe 540f
		b.width shouldBe 360f
		b.height shouldBe 135f
	}
})
