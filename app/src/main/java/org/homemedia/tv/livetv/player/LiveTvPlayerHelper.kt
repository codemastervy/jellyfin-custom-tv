package org.homemedia.tv.livetv.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.livetv.ChannelNavigator
import org.homemedia.tv.livetv.ChannelRepository
import org.homemedia.tv.livetv.LiveChannel
import org.homemedia.tv.livetv.NumberEntry
import org.homemedia.tv.livetv.RecentChannelsStore
import org.jellyfin.androidtv.ui.livetv.TvManager
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.time.LocalDateTime
import java.util.UUID

/** Observable state for the overlays drawn by [LiveTvOverlays]. */
class LiveTvOverlayState {
	var number by mutableStateOf<String?>(null)
	var numberPreview by mutableStateOf<LiveChannel?>(null)
	var miniGuide by mutableStateOf<MiniGuideState?>(null)
	var starting by mutableStateOf<StartingState?>(null)
}

data class MiniGuideState(
	val channels: List<LiveChannel>,
	val selected: Int,
	val currentId: String,
	val upNext: Map<String, BaseItemDto> = emptyMap(),
)

data class StartingState(val channel: LiveChannel?, val startedAt: Long, val elapsedSeconds: Int = 0)

/**
 * HomeMedia Live TV controls inside the upstream player (CustomPlaybackOverlayFragment):
 * number entry, CH+/CH-, up/down zapping, last-channel recall, the mini guide and the
 * "Starting channel…" screen. Upstream calls [onKey] first and [consumeBackPress] in its back handler.
 */
class LiveTvPlayerHelper(
	private val fragment: Fragment,
	root: ViewGroup,
	private val switchChannel: (UUID) -> Unit,
	private val currentChannelId: () -> UUID?,
	private val isPlaying: () -> Boolean,
	private val showControls: () -> Unit,
) : KoinComponent {
	private val channelRepository by inject<ChannelRepository>()
	private val recentStore by inject<RecentChannelsStore>()
	private val layoutRepository by inject<LayoutRepository>()
	private val api by inject<ApiClient>()

	val state = LiveTvOverlayState()
	private val handler = Handler(Looper.getMainLooper())
	private var numberEntry = NumberEntry(layoutRepository.effective.numberEntryDelayMs)
	private var swallowBackUp = false
	private var miniGuideJob: Job? = null

	init {
		val overlay = ComposeView(root.context).apply {
			setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
			isFocusable = false
			setContent { LiveTvOverlays(state) }
		}
		root.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		fragment.lifecycleScope.launch { channelRepository.get() }
	}

	private fun sortedChannels() = channelRepository.cached().sortedWith(compareBy(org.homemedia.tv.livetv.ChannelGrouper.byNumber) { it.summary() })

	/** @return true if the key was handled here. */
	fun onKey(event: KeyEvent, controlsVisible: Boolean, upstreamPanelVisible: Boolean): Boolean {
		if (event.action != KeyEvent.ACTION_DOWN) return false
		if (org.homemedia.tv.livetv.timeshift.LiveTvExtras.onKey(event)) return true
		val action = LiveTvKeyMap.map(
			event.keyCode,
			event.repeatCount,
			LiveKeyState(
				controlsVisible = controlsVisible,
				upstreamPanelVisible = upstreamPanelVisible,
				miniGuideVisible = state.miniGuide != null,
				numberActive = numberEntry.isActive,
				miniGuideEnabled = layoutRepository.effective.layout.miniGuideEnabled,
			),
		) ?: return false
		handle(action)
		return true
	}

	/** Upstream back handler asks this first; true = swallow (after a long-press recall or closing an overlay). */
	fun consumeBackPress(): Boolean {
		if (swallowBackUp) {
			swallowBackUp = false
			return true
		}
		return false
	}

	private fun handle(action: LiveKeyAction) {
		when (action) {
			is LiveKeyAction.Digit -> {
				val now = SystemClock.uptimeMillis()
				numberEntry = NumberEntry(layoutRepository.effective.numberEntryDelayMs).takeIf { !numberEntry.isActive } ?: numberEntry
				val text = numberEntry.append(action.digit, now)
				state.number = text
				state.numberPreview = ChannelNavigator.findByNumber(sortedChannels().map { it.summary() }, text)
					?.let { channelRepository.byId(it.id) }
				scheduleCommit()
			}

			LiveKeyAction.Backspace -> {
				val text = numberEntry.backspace(SystemClock.uptimeMillis()).ifEmpty { null }
				state.number = text
				if (text == null) handler.removeCallbacks(commitTask) else scheduleCommit()
				swallowBackUp = true
			}

			LiveKeyAction.CommitNumber -> commitNumber()
			is LiveKeyAction.Step -> step(action.delta)
			LiveKeyAction.Recall -> {
				swallowBackUp = true
				recall()
			}

			LiveKeyAction.OpenMiniGuide -> openMiniGuide()
			is LiveKeyAction.MiniGuideMove -> state.miniGuide?.let { g ->
				val index = (g.selected + action.delta).coerceIn(0, g.channels.lastIndex)
				state.miniGuide = g.copy(selected = index)
			}

			LiveKeyAction.MiniGuideTune -> state.miniGuide?.let { g ->
				state.miniGuide = null
				g.channels.getOrNull(g.selected)?.let { tune(it.id) }
			}

			LiveKeyAction.MiniGuideClose -> {
				state.miniGuide = null
				swallowBackUp = true
			}

			LiveKeyAction.MiniGuideToControls -> {
				state.miniGuide = null
				showControls()
			}

			LiveKeyAction.Consume -> Unit
		}
	}

	private val commitTask = Runnable { commitNumber() }

	private fun scheduleCommit() {
		handler.removeCallbacks(commitTask)
		handler.postAtTime(commitTask, numberEntry.dueAt())
	}

	private fun commitNumber() {
		handler.removeCallbacks(commitTask)
		val text = numberEntry.commit()
		state.number = null
		state.numberPreview = null
		if (text == null) return
		val match = ChannelNavigator.findByNumber(sortedChannels().map { it.summary() }, text) ?: return
		tune(UUID.fromString(normalizeUuid(match.id)))
	}

	private fun step(delta: Int) {
		val current = currentChannelId()?.toString() ?: return
		val next = ChannelNavigator.step(sortedChannels().map { it.summary() }, current, delta) ?: return
		tune(UUID.fromString(normalizeUuid(next.id)))
	}

	private fun recall() {
		val current = currentChannelId()
		val previous = TvManager.getPrevLiveTvChannel()?.takeIf { it != current }
			?: recentStore.ids().firstOrNull { current == null || !RecentChannelsStore.sameId(it, current.toString()) }
				?.let { UUID.fromString(normalizeUuid(it)) }
		previous?.let(::tune)
	}

	private fun openMiniGuide() {
		val channels = sortedChannels()
		if (channels.isEmpty()) return
		val current = currentChannelId()?.toString().orEmpty()
		val index = channels.indexOfFirst { RecentChannelsStore.sameId(it.id.toString(), current) }.coerceAtLeast(0)
		state.miniGuide = MiniGuideState(channels, index, current)
		miniGuideJob?.cancel()
		miniGuideJob = fragment.lifecycleScope.launch {
			// "Next" programme for nearby channels (one programs request)
			val nearby = ChannelNavigator.nearby(channels.map { it.summary() }, current, radius = 6)
			val ids = nearby.map { UUID.fromString(normalizeUuid(it.id)) }
			val next = runCatching {
				withContext(Dispatchers.IO) {
					api.liveTvApi.getLiveTvPrograms(
						channelIds = ids,
						minStartDate = LocalDateTime.now(),
						maxStartDate = LocalDateTime.now().plusHours(4),
						sortBy = setOf(ItemSortBy.START_DATE),
						enableImages = false,
					).content.items
				}
			}.onFailure { Timber.w(it, "Mini guide programs") }.getOrNull().orEmpty()
			val upNext = next.groupBy { it.channelId.toString() }.mapValues { it.value.first() }
			state.miniGuide = state.miniGuide?.copy(upNext = upNext.mapKeys { RecentChannelsStore.key(it.key) })
		}
	}

	private fun tune(id: UUID) {
		if (id == currentChannelId()) return
		switchChannel(id) // upstream calls back into onUpstreamSwitch
	}

	/** Every channel change in the player (ours or the upstream guide) goes through here. */
	fun onUpstreamSwitch(id: UUID) {
		recentStore.record(id.toString())
		TvManager.setLastLiveTvChannel(id)
		onChannelStarting(id)
	}

	/** Show "Starting channel…" until the player is actually playing. */
	private var startedAt = 0L

	fun onChannelStarting(id: UUID?) {
		startedAt = SystemClock.uptimeMillis()
		val channel = id?.let { channelRepository.byId(it.toString()) }
		state.starting = if (layoutRepository.effective.layout.showStartingScreen) StartingState(channel, startedAt) else null
		handler.removeCallbacks(startingTick)
		handler.postDelayed(startingTick, 100)
	}

	/** Polls until the player is really playing: hides the starting screen and marks the first frame. */
	private val startingTick = object : Runnable {
		override fun run() {
			if (isPlaying()) {
				state.starting = null
				org.homemedia.tv.faststart.HomeMediaLiveStart.onPlaying()
				return
			}
			val elapsed = ((SystemClock.uptimeMillis() - startedAt) / 1000).toInt()
			state.starting?.let { s -> if (elapsed != s.elapsedSeconds) state.starting = s.copy(elapsedSeconds = elapsed) }
			if (elapsed < 120) handler.postDelayed(this, 100) else state.starting = null
		}
	}

	fun destroy() {
		handler.removeCallbacksAndMessages(null)
		miniGuideJob?.cancel()
	}

	companion object {
		/** Channel ids from the API may come without dashes. */
		fun normalizeUuid(id: String): String {
			val hex = id.replace("-", "")
			if (hex.length != 32) return id
			return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
		}
	}
}
