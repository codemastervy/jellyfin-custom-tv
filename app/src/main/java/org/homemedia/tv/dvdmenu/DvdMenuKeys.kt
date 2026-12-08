package org.homemedia.tv.dvdmenu

import android.view.KeyEvent

/** What a remote key does on the disc menu screen. Pure, unit-tested. */
sealed interface DvdKeyAction {
	data class Move(val dir: String) : DvdKeyAction
	data object Activate : DvdKeyAction
	/** The disc's own menus: root (Menu/Guide, long-press Back), title (Info / Y). */
	data class DiscMenu(val which: String) : DvdKeyAction
	data object Resume : DvdKeyAction
	data object Exit : DvdKeyAction
}

/** What a key does while a title started from the disc menu plays (only the keys we take; null = the player's). */
sealed interface DvdPlayKeyAction {
	data object BackToDiscMenu : DvdPlayKeyAction
}

object DvdMenuKeyMap {
	fun isBack(keyCode: Int) = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_ESCAPE
	private fun isOk(keyCode: Int) = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
		keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A
	private fun isMenu(keyCode: Int) = keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_GUIDE || keyCode == KeyEvent.KEYCODE_DVR

	/**
	 * Map an ACTION_DOWN on the menu screen. Back: a short press exits on key up (see [onBackUp]), a long press
	 * (repeatCount > 0) opens the root menu.
	 */
	fun map(keyCode: Int, repeatCount: Int): DvdKeyAction? = when {
		keyCode == KeyEvent.KEYCODE_DPAD_UP -> DvdKeyAction.Move("up")
		keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> DvdKeyAction.Move("down")
		keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> DvdKeyAction.Move("left")
		keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> DvdKeyAction.Move("right")
		isOk(keyCode) && repeatCount == 0 -> DvdKeyAction.Activate
		isMenu(keyCode) -> DvdKeyAction.DiscMenu("root")
		keyCode == KeyEvent.KEYCODE_INFO || keyCode == KeyEvent.KEYCODE_BUTTON_Y -> DvdKeyAction.DiscMenu("title")
		keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> DvdKeyAction.Resume
		isBack(keyCode) && repeatCount == 1 -> DvdKeyAction.DiscMenu("root")
		else -> null
	}

	/** Back released: exit unless it was a long press (already handled as the root menu). */
	fun onBackUp(longPressed: Boolean): DvdKeyAction? = if (longPressed) null else DvdKeyAction.Exit

	/** During a title from the disc menu: Menu/Guide or long-press Back go back to the disc menu. */
	fun mapPlaying(keyCode: Int, repeatCount: Int): DvdPlayKeyAction? = when {
		isMenu(keyCode) -> DvdPlayKeyAction.BackToDiscMenu
		isBack(keyCode) && repeatCount == 1 -> DvdPlayKeyAction.BackToDiscMenu
		else -> null
	}

	/** The optimistic next highlight for a move (the server's answer wins). 0 = stay. */
	fun nextButton(buttons: List<DvdButton>, current: Int, dir: String): Int {
		val b = buttons.firstOrNull { it.n == current } ?: return current
		val n = when (dir) { "up" -> b.up; "down" -> b.down; "left" -> b.left; "right" -> b.right; else -> 0 }
		return if (n in 1..buttons.size && buttons.any { it.n == n }) n else current
	}
}

/** Where the 4:3 or 16:9 picture sits on the screen, and where a button rect of the 720x480/576 frame lands. */
data class DvdStage(val left: Float, val top: Float, val width: Float, val height: Float) {
	fun map(frameW: Int, frameH: Int, x0: Int, y0: Int, x1: Int, y1: Int): DvdStage =
		DvdStage(left + x0 * width / frameW, top + y0 * height / frameH, (x1 - x0 + 1) * width / frameW, (y1 - y0 + 1) * height / frameH)

	companion object {
		fun fit(screenW: Float, screenH: Float, aspect: String): DvdStage {
			val ar = if (aspect == "16:9") 16f / 9f else 4f / 3f
			val w = minOf(screenW, screenH * ar)
			val h = w / ar
			return DvdStage((screenW - w) / 2f, (screenH - h) / 2f, w, h)
		}
	}
}
