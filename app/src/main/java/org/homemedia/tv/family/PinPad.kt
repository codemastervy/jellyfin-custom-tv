package org.homemedia.tv.family

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** A PIN prompt: digits only, hidden, 4 to 8 long. Returns null when cancelled with Back. */
object PinPad {
	suspend fun ask(context: Context, title: String, message: String? = null, cancelLabel: String? = null): String? =
		suspendCancellableCoroutine { cont ->
			val input = EditText(context).apply {
				inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
				filters = arrayOf(InputFilter.LengthFilter(8))
				isSingleLine = true
			}
			val pad = (24 * context.resources.displayMetrics.density).toInt()
			val box = FrameLayout(context).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
			var done = false
			val dialog = AlertDialog.Builder(context)
				.setTitle(title)
				.apply { if (message != null) setMessage(message) }
				.setView(box)
				.setPositiveButton(android.R.string.ok) { _, _ -> if (!done) { done = true; cont.resume(input.text.toString()) } }
				.setNegativeButton(cancelLabel ?: context.getString(android.R.string.cancel)) { _, _ -> if (!done) { done = true; cont.resume(null) } }
				.setOnCancelListener { if (!done) { done = true; cont.resume(null) } }
				.create()
			input.setOnEditorActionListener { _, _, _ -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.performClick(); true }
			dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
			cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
			dialog.show()
			input.requestFocus()
		}
}
