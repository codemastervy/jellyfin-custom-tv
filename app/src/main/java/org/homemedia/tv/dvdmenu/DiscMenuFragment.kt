package org.homemedia.tv.dvdmenu

import android.graphics.BitmapFactory
import android.media.MediaCodecList
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import org.jellyfin.androidtv.ui.base.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.homemedia.tv.core.HomeMediaHttp
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.Locale
import java.util.UUID

/**
 * The disc's own menu on the TV: the menu clip in ExoPlayer, the disc's highlights drawn over it, the remote's
 * D-pad sent to the server (where libdvdnav runs). Titles play in the app's normal player; when the player closes,
 * the result goes back to the server and the menu continues.
 */
@OptIn(UnstableApi::class)
class DiscMenuFragment : Fragment() {
	private val client by inject<DvdMenuClient>()
	private val playback by inject<DvdMenuPlayback>()
	private val api by inject<ApiClient>()
	private val http by inject<HomeMediaHttp>()
	private val navigation by inject<NavigationRepository>()
	private val videoQueueManager by inject<VideoQueueManager>()

	private var player: ExoPlayer? = null
	private var sessionId: String? = null
	private var state by mutableStateOf<DvdState?>(null)
	private var highlighted by mutableIntStateOf(0)
	private var flash by mutableIntStateOf(0)
	private var message by mutableStateOf<String?>("Loading the disc menu…")
	private val images = mutableStateMapOf<String, ImageBitmap>()
	private var loadedClip: String? = null
	private var tickSentFor = -1L
	private var stillJob: Job? = null
	private var pollJob: Job? = null
	private var backDownAt = 0L
	private var backLong = false
	private var launching = false
	private val inputLock = Mutex()

	private val itemId get() = requireArguments().getString(ARG_ITEM)!!

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply {
			isFocusable = true
			isFocusableInTouchMode = true
			setOnKeyListener { _, keyCode, event -> onKey(keyCode, event) }
			setContent { Screen() }
		}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		player = ExoPlayer.Builder(requireContext()).build().apply {
			repeatMode = Player.REPEAT_MODE_OFF
			addListener(object : Player.Listener {
				override fun onPlaybackStateChanged(s: Int) {
					if (s == Player.STATE_ENDED) onClipEnded()
				}
			})
		}
		lifecycleScope.launch { start() }
		lifecycleScope.launch {
			while (isActive) {
				delay(100)
				checkTick()
			}
		}
	}

	override fun onResume() {
		super.onResume()
		view?.requestFocus()
		launching = false
		// back from a title: tell the server how it ended (or show where the disc went by itself)
		val id = sessionId ?: return
		if (playback.playing == null) return
		val event = playback.resultEvent()
		val moved = playback.latest
		playback.finish()
		lifecycleScope.launch {
			val st = if (event != null) guarded { client.sync(id, event) } else moved
			if (st != null) apply(st)
			startPolling()
		}
	}

	override fun onPause() {
		super.onPause()
		player?.pause()
		stillJob?.cancel()
		pollJob?.cancel()
	}

	override fun onDestroyView() {
		super.onDestroyView()
		player?.release()
		player = null
		if (!launching) {
			sessionId?.let { id -> playback.end(); playback.closeQuietly(id) }
		}
	}

	private suspend fun start() {
		val lang = Locale.getDefault().language.take(2).lowercase()
		val st = guarded { client.create(DvdCreate(itemId, "tv", lang, lang, lang)) }
		if (st == null) {
			fail("The disc menu could not be opened. Normal Play still works.")
			return
		}
		sessionId = st.sessionId
		apply(st)
		startPolling()
	}

	private fun startPolling() {
		pollJob?.cancel()
		pollJob = lifecycleScope.launch {
			while (isActive && sessionId != null) {
				val id = sessionId ?: break
				val st = guarded { client.poll(id, state?.version ?: -1) }
				if (st == null) delay(2000) else apply(st)
			}
		}
	}

	/** A call that ends the screen when the session is gone. */
	private suspend fun <T> guarded(block: suspend () -> T?): T? = try {
		block()
	} catch (e: DvdMenuClient.Gone) {
		fail("The disc menu closed (it was idle too long).")
		null
	}

	private fun fail(text: String) {
		if (!isAdded) return
		Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show()
		sessionId = null
		navigation.goBack()
	}

	private fun apply(st: DvdState) {
		val old = state
		if (old != null && st.version <= old.version) return
		state = st
		stillJob?.cancel()
		when (st.mode) {
			"menu" -> st.menu?.let { showMenu(it, old?.menu) }
			"play" -> st.play?.let { launchTitle(it) }
			"ended" -> { sessionId?.let { id -> lifecycleScope.launch { runCatching { client.close(id) } } }; sessionId = null; navigation.goBack() }
			"error" -> fail("The disc menu stopped (${st.error ?: "error"}). Normal Play still works.")
		}
	}

	private fun preferMpeg2(): Boolean = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
		!info.isEncoder && isHardware(info) && info.supportedTypes.any { it.equals("video/mpeg2", true) }
	}

	// isHardwareAccelerated is Android 10+; older systems name their software decoders OMX.google.* / c2.android.*
	private fun isHardware(info: android.media.MediaCodecInfo): Boolean =
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated
		else !info.name.startsWith("OMX.google.", true) && !info.name.startsWith("c2.android.", true)

	private fun showMenu(m: DvdMenu, old: DvdMenu?) {
		message = null
		highlighted = m.highlighted
		val p = player ?: return
		val clip = if (m.mpeg2 != null && preferMpeg2()) m.mpeg2 else m.h264
		val ms = m.time / 90
		if (clip != null && clip != loadedClip) {
			loadedClip = clip
			val factory = OkHttpDataSource.Factory(http.client).setDefaultRequestProperties(client.authHeaders())
			p.setMediaSource(ProgressiveMediaSource.Factory(factory).createMediaSource(MediaItem.fromUri(client.assetUrl(clip))), ms)
			p.prepare()
		} else if (m.restart || old?.clipId != m.clipId || kotlin.math.abs(p.currentPosition - ms) > 500 || m.still >= 0) {
			if (kotlin.math.abs(p.currentPosition - ms) > 40) p.seekTo(ms)
		}
		tickSentFor = -1
		if (m.still >= 0) {
			p.playWhenReady = false
			if (m.still < 255) stillJob = lifecycleScope.launch {
				delay(m.still * 1000L)
				send(DvdInput(stillDone = true))
			}
		} else {
			p.playWhenReady = true
		}
		// highlight images (small PNGs) from the server
		listOfNotNull(m.base, *m.buttons.flatMap { listOf(it.select, it.action) }.toTypedArray()).filter { it !in images }.forEach { path ->
			lifecycleScope.launch {
				client.bytes(path)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.let { images[path] = it.asImageBitmap() } }
			}
		}
	}

	private fun clipTime(): Long = (player?.currentPosition ?: 0) * 90

	private fun checkTick() {
		val st = state ?: return
		val m = st.menu ?: return
		if (st.mode != "menu" || m.still >= 0 || m.nextSync == null || tickSentFor == st.version) return
		val ct = clipTime()
		if (ct + 1500 >= m.nextSync) {
			tickSentFor = st.version
			lifecycleScope.launch { sync(DvdSync("tick", clipTime = maxOf(ct, m.nextSync))) }
		}
	}

	private fun onClipEnded() {
		val st = state ?: return
		val m = st.menu ?: return
		if (st.mode != "menu" || m.still >= 0 || tickSentFor == st.version) return
		tickSentFor = st.version
		lifecycleScope.launch { sync(DvdSync("tick", clipTime = m.clipDuration)) }
	}

	private suspend fun send(input: DvdInput) {
		val id = sessionId ?: return
		inputLock.withLock { guarded { client.input(id, input) }?.let(::apply) }
	}

	private suspend fun sync(s: DvdSync) {
		val id = sessionId ?: return
		inputLock.withLock { guarded { client.sync(id, s) }?.let(::apply) }
	}

	private fun launchTitle(play: DvdPlay) {
		val id = sessionId ?: return
		if (launching) return
		launching = true
		player?.pause()
		lifecycleScope.launch {
			val item = runCatching { api.userLibraryApi.getItem(itemId = UUID.fromString(normalizeUuid(play.itemId))).content }.getOrNull()
			if (item == null) {
				launching = false
				fail("This part of the disc is not in your library.")
				return@launch
			}
			videoQueueManager.setCurrentVideoQueue(listOf(item))
			videoQueueManager.setCurrentMediaPosition(0)
			playback.begin(id, play)
			pollJob?.cancel()
			// always the app's own player: it reports the exact position the disc needs
			navigation.navigate(Destinations.videoPlayer((play.startTicks / 10_000).toInt()))
		}
	}

	private fun onKey(keyCode: Int, event: KeyEvent): Boolean {
		val st = state
		if (DvdMenuKeyMap.isBack(keyCode)) {
			if (event.action == KeyEvent.ACTION_DOWN) {
				if (event.repeatCount == 0) { backDownAt = event.downTime; backLong = false }
				if (event.repeatCount == 1) { backLong = true; lifecycleScope.launch { send(DvdInput(menu = "root")) } }
			} else if (event.action == KeyEvent.ACTION_UP && DvdMenuKeyMap.onBackUp(backLong) == DvdKeyAction.Exit) {
				exit()
			}
			return true
		}
		if (event.action != KeyEvent.ACTION_DOWN) return false
		val action = DvdMenuKeyMap.map(keyCode, event.repeatCount) ?: return false
		if (st?.mode != "menu") return true
		val m = st.menu
		when (action) {
			is DvdKeyAction.Move -> {
				if (m != null) highlighted = DvdMenuKeyMap.nextButton(m.buttons, highlighted, action.dir)
				lifecycleScope.launch { send(DvdInput(key = action.dir, clipTime = clipTime())) }
			}
			DvdKeyAction.Activate -> {
				flash = highlighted
				lifecycleScope.launch {
					send(DvdInput(key = "enter", clipTime = clipTime()))
					delay(250)
					flash = 0
				}
			}
			is DvdKeyAction.DiscMenu -> lifecycleScope.launch { send(DvdInput(menu = action.which)) }
			DvdKeyAction.Resume -> lifecycleScope.launch { send(DvdInput(menu = "resume")) }
			DvdKeyAction.Exit -> exit()
		}
		return true
	}

	private fun exit() {
		val id = sessionId
		sessionId = null
		playback.end()
		if (id != null) playback.closeQuietly(id)
		navigation.goBack()
	}

	@Composable
	private fun Screen() {
		BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
			val density = LocalDensity.current
			val m = state?.menu
			val stage = with(density) { DvdStage.fit(maxWidth.toPx(), maxHeight.toPx(), m?.aspect ?: "4:3") }
			fun Modifier.at(r: DvdStage) = with(density) { this@at.offset(r.left.toDp(), r.top.toDp()).size(r.width.toDp(), r.height.toDp()) }
			AndroidView(
				factory = { ctx ->
					PlayerView(ctx).apply {
						useController = false
						resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
						isFocusable = false
						player = this@DiscMenuFragment.player
					}
				},
				update = { it.player = player },
				modifier = Modifier.at(stage),
			)
			if (m != null && state?.mode == "menu") {
				m.base?.let { images[it] }?.let { Image(it, null, Modifier.at(stage), contentScale = ContentScale.FillBounds) }
				for (b in m.buttons) {
					val path = if (flash == b.n) b.action else if (highlighted == b.n) b.select else null
					val img = path?.let { images[it] } ?: continue
					Image(img, null, Modifier.at(stage.map(m.frameWidth, m.frameHeight, b.x0, b.y0, b.x1, b.y1)), contentScale = ContentScale.FillBounds)
				}
			}
			message?.let { Text(it, color = Color.White, modifier = Modifier.align(Alignment.Center).offset(y = 0.dp)) }
		}
	}

	companion object {
		private const val ARG_ITEM = "item"

		fun normalizeUuid(id: String): String =
			if (id.length == 32) "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}" else id

		fun destination(itemId: UUID) = fragmentDestination<DiscMenuFragment> { putAll(bundleOf(ARG_ITEM to itemId.toString())) }
	}
}
