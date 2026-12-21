package org.homemedia.tv.player

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.homemedia.tv.core.HomeMediaHttp
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import timber.log.Timber

/**
 * Plays the Cinema Mode pre-rolls, then opens the normal player (whose queue already holds the trailers and the
 * movie). Back or OK skips them all. Any error skips straight to the movie.
 */
@OptIn(UnstableApi::class)
class CinemaPrerollFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val navigation by inject<NavigationRepository>()
	private var player: ExoPlayer? = null
	private var done = false

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ids = requireArguments().getStringArray(ARG_IDS).orEmpty()
		val base = api.baseUrl
		val view = PlayerView(requireContext()).apply {
			useController = false
			isFocusable = true
			isFocusableInTouchMode = true
			setOnKeyListener { _, keyCode, event ->
				if (event.action == KeyEvent.ACTION_UP && keyCode in SKIP_KEYS) {
					finish()
					true
				} else keyCode in SKIP_KEYS
			}
		}
		if (base == null || ids.isEmpty()) {
			view.post { finish() }
			return view
		}
		val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(HomeMediaHttp.authHeaders(api))
		player = ExoPlayer.Builder(requireContext())
			.setMediaSourceFactory(DefaultMediaSourceFactory(http))
			.build().apply {
				setMediaItems(ids.map { MediaItem.fromUri(HomeMediaCinema.url(base, it)) })
				addListener(object : Player.Listener {
					override fun onPlaybackStateChanged(state: Int) {
						if (state == Player.STATE_ENDED) finish()
					}

					override fun onPlayerError(error: PlaybackException) {
						Timber.w(error, "Cinema Mode pre-roll")
						finish()
					}
				})
				prepare()
				playWhenReady = true
			}
		view.player = player
		return view
	}

	override fun onResume() {
		super.onResume()
		view?.requestFocus()
	}

	private fun finish() {
		if (done || !isAdded) return
		done = true
		player?.release()
		player = null
		val position = requireArguments().getInt(ARG_POSITION, -1).takeIf { it >= 0 }
		navigation.navigate(Destinations.videoPlayer(position), true)
	}

	override fun onDestroyView() {
		player?.release()
		player = null
		super.onDestroyView()
	}

	companion object {
		private const val ARG_IDS = "ids"
		private const val ARG_POSITION = "position"
		private val SKIP_KEYS = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_B)

		@JvmStatic
		fun destination(prerolls: List<Preroll>, position: Int?) = fragmentDestination<CinemaPrerollFragment> {
			putAll(bundleOf(ARG_IDS to prerolls.map { it.id }.toTypedArray(), ARG_POSITION to (position ?: -1)))
		}
	}
}
