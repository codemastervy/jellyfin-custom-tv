package org.homemedia.tv.family

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * A full-screen PIN pad: digit buttons for the remote's arrows and OK, and the remote's number keys work too.
 * 4 to 8 digits, shown as dots. Back, or the cancel button, returns null.
 */
object PinPad {
	/** Pure: the PIN after a key ("0"-"9", "del", "clear"). */
	fun press(pin: String, key: String): String = when {
		key == "del" -> pin.dropLast(1)
		key == "clear" -> ""
		key.length == 1 && key[0] in '0'..'9' && pin.length < 8 -> pin + key
		else -> pin
	}

	fun dots(pin: String): String = if (pin.isEmpty()) "–" else "●".repeat(pin.length)

	suspend fun ask(context: Context, title: String, message: String? = null, cancelLabel: String? = null): String? =
		suspendCancellableCoroutine { cont ->
			val density = context.resources.displayMetrics.density
			fun dp(v: Int) = (v * density).toInt()
			var pin = ""
			var done = false
			val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
			fun finish(result: String?) {
				if (done) return
				done = true
				runCatching { dialog.dismiss() }
				cont.resume(result)
			}

			val dotsView = TextView(context).apply {
				setTextColor(Color.WHITE)
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
				gravity = Gravity.CENTER
				letterSpacing = 0.3f
				text = dots(pin)
			}
			fun update(key: String) {
				pin = press(pin, key)
				dotsView.text = dots(pin)
			}
			fun button(label: String, onClick: () -> Unit) = Button(context).apply {
				text = label
				isAllCaps = false
				setTextColor(Color.WHITE)
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
				background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(Color.argb(46, 255, 255, 255)) }
				setOnFocusChangeListener { v, has ->
					(v.background as? GradientDrawable)?.setColor(if (has) Color.argb(200, 255, 255, 255) else Color.argb(46, 255, 255, 255))
					(v as Button).setTextColor(if (has) Color.BLACK else Color.WHITE)
				}
				setOnClickListener { onClick() }
			}

			val grid = GridLayout(context).apply {
				columnCount = 3
				val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
				keys.forEach { k ->
					val b = when (k) {
						"⌫" -> button(k) { update("del") }
						"OK" -> button(k) { if (LocalPin.valid(pin)) finish(pin) }
						else -> button(k) { update(k) }
					}
					addView(b, GridLayout.LayoutParams().apply { width = dp(96); height = dp(64); setMargins(dp(8), dp(8), dp(8), dp(8)) })
				}
			}
			val root = LinearLayout(context).apply {
				orientation = LinearLayout.VERTICAL
				gravity = Gravity.CENTER
				setBackgroundColor(Color.argb(242, 10, 12, 16))
				addView(TextView(context).apply {
					text = title
					setTextColor(Color.WHITE)
					setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
					gravity = Gravity.CENTER
				})
				if (message != null) addView(TextView(context).apply {
					text = message
					setTextColor(Color.argb(190, 255, 255, 255))
					setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
					gravity = Gravity.CENTER
					setPadding(dp(48), dp(8), dp(48), 0)
				})
				addView(dotsView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18); bottomMargin = dp(8) })
				addView(grid)
				addView(button(cancelLabel ?: context.getString(android.R.string.cancel)) { finish(null) },
					LinearLayout.LayoutParams(dp(240), dp(56)).apply { topMargin = dp(16) })
			}
			dialog.setContentView(root)
			dialog.setOnCancelListener { finish(null) }
			dialog.setOnKeyListener { _, keyCode, event ->
				if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
				when (keyCode) {
					in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> { update((keyCode - KeyEvent.KEYCODE_0).toString()); true }
					KeyEvent.KEYCODE_DEL -> { update("del"); true }
					KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (LocalPin.valid(pin)) finish(pin); true }
					else -> false
				}
			}
			dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
			cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
			dialog.show()
			grid.getChildAt(0)?.requestFocus()
		}
}
