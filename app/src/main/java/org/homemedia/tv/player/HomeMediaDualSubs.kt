package org.homemedia.tv.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.plugin.PluginClient
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.koin.core.context.GlobalContext
import timber.log.Timber

/**
 * A second subtitle track on top of the normal one: a text track fetched from Jellyfin as WebVTT and drawn at the
 * top of the screen, kept in step with the player position. The normal subtitle path is untouched.
 */
object HomeMediaDualSubs {
	const val MENU_ID = -2

	private val handler by lazy { Handler(Looper.getMainLooper()) }
	private var view: TextView? = null
	private var cues: List<VttCue> = emptyList()
	private var itemId: String? = null
	private var controller: PlaybackController? = null
	private var job: Job? = null

	/** The stream index showing as the second track, or -1. */
	var index: Int = -1
		private set

	/** Dashboard switch and this TV's switch. Pure version for tests. */
	fun on(server: PlayerSettings?, local: Boolean) = server?.dualSubtitles == true && local

	@JvmStatic
	fun on(): Boolean {
		val koin = GlobalContext.getOrNull() ?: return false
		if (koin.getOrNull<PluginClient>()?.isPresent != true) return false
		return on(koin.getOrNull<LayoutRepository>()?.cached()?.player, koin.get<HomeMediaPreferences>()[HomeMediaPreferences.dualSubsOnTv])
	}

	/** The second subtitle's look: text size in sp, colour, and whether it sits at the top or just above the first. Pure. */
	data class Look(val sizeSp: Float, val colour: Int, val top: Boolean)

	val sizes = listOf("Small", "Medium", "Large")
	val colours = listOf("White", "Yellow", "Cyan")
	val places = listOf("Top", "AboveFirst")

	fun look(size: String, colour: String, place: String) = Look(
		sizeSp = when (size) { "Small" -> 18f; "Large" -> 28f; else -> 22f },
		colour = when (colour) { "Yellow" -> 0xFFFFEB3B.toInt(); "Cyan" -> 0xFF80DEEA.toInt(); else -> Color.WHITE },
		top = place != "AboveFirst",
	)

	/** Text subtitle streams of the source (bitmap subtitles such as PGS can't be the second track). */
	fun textStreams(streams: List<MediaStream>?): List<MediaStream> =
		streams.orEmpty().filter { it.type == MediaStreamType.SUBTITLE && it.isTextSubtitleStream }

	private val ticker = object : Runnable {
		override fun run() {
			val c = controller
			val v = view
			if (c == null || v == null) return
			if (c.currentlyPlayingItem?.id?.toString() != itemId) { clear(); return }
			val text = WebVtt.at(cues, c.currentPosition)
			if (v.text.toString() != text) v.text = text
			v.visibility = if (text.isEmpty()) View.INVISIBLE else View.VISIBLE
			handler.postDelayed(this, 100)
		}
	}

	/** The "Second subtitle" menu, from the subtitle button. */
	@JvmStatic
	fun showMenu(context: Context, anchor: View, controller: PlaybackController) {
		val streams = textStreams(controller.currentMediaSource?.mediaStreams)
		if (streams.isEmpty()) {
			Toast.makeText(context, R.string.homemedia_dual_subs_none, Toast.LENGTH_LONG).show()
			return
		}
		PopupMenu(context, anchor, Gravity.END).apply {
			menu.add(0, -1, 0, context.getString(R.string.lbl_none)).isChecked = index == -1
			streams.forEachIndexed { n, s -> menu.add(0, s.index, n + 1, s.displayTitle ?: s.language ?: "${s.index}").isChecked = s.index == index }
			menu.setGroupCheckable(0, true, true)
			setOnMenuItemClickListener { item -> select(context, controller, item.itemId); true }
			show()
		}
	}

	private fun activityOf(context: Context): Activity? {
		var c: Context? = context
		while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
		return null
	}

	fun select(context: Context, controller: PlaybackController, streamIndex: Int) {
		clear()
		if (streamIndex < 0) return
		val activity = activityOf(context) ?: return
		val item = controller.currentlyPlayingItem ?: return
		val source = controller.currentMediaSource ?: return
		val koin = GlobalContext.get()
		val api = koin.get<ApiClient>()
		val base = api.baseUrl ?: return
		val sourceId = source.id ?: item.id.toString().replace("-", "")
		val url = HomeMediaHttp.join(base, "Videos/${item.id.toString().replace("-", "")}/$sourceId/Subtitles/$streamIndex/0/Stream.vtt")
		val owner = activity as? LifecycleOwner ?: return
		job = owner.lifecycleScope.launch {
			val result = koin.get<HomeMediaHttp>().get(url, HomeMediaHttp.authHeaders(api))
			val parsed = result.body?.takeIf { result.ok }?.let { runCatching { WebVtt.parse(it) }.getOrNull() }.orEmpty()
			if (parsed.isEmpty()) {
				Timber.w("Second subtitle: no cues (HTTP %d)", result.status)
				Toast.makeText(activity, R.string.homemedia_dual_subs_failed, Toast.LENGTH_LONG).show()
				return@launch
			}
			attach(activity)
			cues = parsed
			itemId = item.id.toString()
			this@HomeMediaDualSubs.controller = controller
			index = streamIndex
			handler.removeCallbacks(ticker)
			handler.post(ticker)
		}
	}

	private fun attach(activity: Activity) {
		val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
		val prefs = GlobalContext.get().get<HomeMediaPreferences>()
		val look = look(prefs[HomeMediaPreferences.dualSubsSize], prefs[HomeMediaPreferences.dualSubsColour], prefs[HomeMediaPreferences.dualSubsPlace])
		val tv = TextView(activity).apply {
			setTextColor(look.colour)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, look.sizeSp)
			gravity = Gravity.CENTER_HORIZONTAL
			setShadowLayer(6f, 0f, 2f, Color.BLACK)
			setBackgroundColor(Color.argb(110, 0, 0, 0))
			val pad = (8 * resources.displayMetrics.density).toInt()
			setPadding(pad * 2, pad / 2, pad * 2, pad / 2)
			visibility = View.INVISIBLE
			isFocusable = false
			addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
				override fun onViewAttachedToWindow(v: View) = Unit
				override fun onViewDetachedFromWindow(v: View) { if (view === v) reset() }
			})
		}
		val gravity = (if (look.top) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
		val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity).apply {
			val h = activity.resources.displayMetrics.heightPixels
			// above the first subtitle: clear of the bottom ~22% where the normal subtitles sit
			if (look.top) topMargin = (h * 0.05).toInt() else bottomMargin = (h * 0.22).toInt()
		}
		content.addView(tv, params)
		view = tv
	}

	private fun reset() {
		handler.removeCallbacks(ticker)
		job?.cancel()
		job = null
		view = null
		cues = emptyList()
		itemId = null
		controller = null
		index = -1
	}

	/** Remove the second track (when the player closes or another track is picked). */
	@JvmStatic
	fun clear() {
		val v = view
		reset()
		(v?.parent as? ViewGroup)?.removeView(v)
	}
}
