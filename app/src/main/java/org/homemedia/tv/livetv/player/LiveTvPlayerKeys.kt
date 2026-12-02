package org.homemedia.tv.livetv.player

import android.view.KeyEvent

/** What a remote key should do while Live TV is playing. Pure, so it can be unit-tested. */
sealed interface LiveKeyAction {
	data class Digit(val digit: Int) : LiveKeyAction
	data object Backspace : LiveKeyAction
	data object CommitNumber : LiveKeyAction
	data class Step(val delta: Int) : LiveKeyAction
	data object Recall : LiveKeyAction
	data object OpenMiniGuide : LiveKeyAction
	data class MiniGuideMove(val delta: Int) : LiveKeyAction
	data object MiniGuideTune : LiveKeyAction
	data object MiniGuideClose : LiveKeyAction
	data object MiniGuideToControls : LiveKeyAction
	data object Consume : LiveKeyAction
}

data class LiveKeyState(
	val controlsVisible: Boolean,
	val upstreamPanelVisible: Boolean,
	val miniGuideVisible: Boolean,
	val numberActive: Boolean,
	val miniGuideEnabled: Boolean = true,
)

object LiveTvKeyMap {
	fun digitOf(keyCode: Int): Int? = when (keyCode) {
		in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
		in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
		else -> null
	}

	private fun isBack(keyCode: Int) = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B || keyCode == KeyEvent.KEYCODE_ESCAPE
	private fun isOk(keyCode: Int) = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

	/**
	 * Map an ACTION_DOWN key to an action, or null to let upstream handle it.
	 * [repeatCount] > 0 with Back means a long press.
	 */
	fun map(keyCode: Int, repeatCount: Int, state: LiveKeyState): LiveKeyAction? {
		// Upstream full guide / chapter panel own the keys while open
		if (state.upstreamPanelVisible) return null

		if (state.miniGuideVisible) return when {
			keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> LiveKeyAction.MiniGuideMove(-1)
			keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> LiveKeyAction.MiniGuideMove(+1)
			isOk(keyCode) -> LiveKeyAction.MiniGuideTune
			isBack(keyCode) || keyCode == KeyEvent.KEYCODE_DPAD_UP -> LiveKeyAction.MiniGuideClose
			keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> LiveKeyAction.MiniGuideToControls
			keyCode == KeyEvent.KEYCODE_CHANNEL_UP -> LiveKeyAction.Step(+1)
			keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN -> LiveKeyAction.Step(-1)
			else -> digitOf(keyCode)?.let(LiveKeyAction::Digit)
		}

		digitOf(keyCode)?.let { return LiveKeyAction.Digit(it) }
		if (state.numberActive) {
			if (keyCode == KeyEvent.KEYCODE_DEL || (isBack(keyCode) && repeatCount == 0)) return LiveKeyAction.Backspace
			if (isOk(keyCode)) return LiveKeyAction.CommitNumber
		}
		return when {
			keyCode == KeyEvent.KEYCODE_CHANNEL_UP -> LiveKeyAction.Step(+1)
			keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN -> LiveKeyAction.Step(-1)
			keyCode == KeyEvent.KEYCODE_LAST_CHANNEL -> LiveKeyAction.Recall
			isBack(keyCode) && repeatCount > 0 -> LiveKeyAction.Recall
			state.controlsVisible -> null
			keyCode == KeyEvent.KEYCODE_DPAD_UP -> LiveKeyAction.Step(+1)
			keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> LiveKeyAction.Step(-1)
			isOk(keyCode) && state.miniGuideEnabled -> LiveKeyAction.OpenMiniGuide
			else -> null
		}
	}
}
