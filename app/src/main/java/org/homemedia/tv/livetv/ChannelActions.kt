package org.homemedia.tv.livetv

import android.app.AlertDialog
import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.livetv.TvManager
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber

/** Play / favourite / guide actions for a channel card. */
class ChannelActions(
	private val recent: RecentChannelsStore,
	private val channels: ChannelRepository,
	private val playbackHelper: PlaybackHelper,
	private val playbackLauncher: PlaybackLauncher,
	private val itemMutationRepository: ItemMutationRepository,
	private val navigationRepository: NavigationRepository,
) {
	/** Start a channel now (also records it in Recent and as the last channel). */
	fun play(context: Context, channel: BaseItemDto) {
		recent.record(channel.id.toString())
		TvManager.setLastLiveTvChannel(channel.id)
		playbackHelper.getItemsToPlay(context, channel, false, false, object : Response<List<BaseItemDto>>() {
			override fun onResponse(response: List<BaseItemDto>) {
				playbackLauncher.launch(context, response)
			}

			override fun onError(exception: Exception) {
				Timber.w(exception, "Could not start channel ${channel.name}")
				playbackLauncher.launch(context, listOf(channel))
			}
		})
	}

	/** Long-press menu: favourite toggle and guide. */
	fun showMenu(context: Context, channel: LiveChannel) {
		val favourite = channel.isFavorite
		val labels = arrayOf(
			context.getString(if (favourite) R.string.homemedia_remove_favourite else R.string.homemedia_add_favourite),
			context.getString(R.string.lbl_live_tv_guide),
		)
		AlertDialog.Builder(context)
			.setTitle(listOfNotNull(channel.number, channel.name).joinToString("  "))
			.setItems(labels) { _, which ->
				when (which) {
					0 -> toggleFavourite(context, channel, !favourite)
					1 -> navigationRepository.navigate(Destinations.liveTvGuide)
				}
			}
			.show()
	}

	private fun toggleFavourite(context: Context, channel: LiveChannel, favourite: Boolean) {
		val owner = context as? LifecycleOwner ?: ProcessLifecycleOwner.get()
		owner.lifecycleScope.launch {
			runCatching { itemMutationRepository.setFavorite(channel.id, favourite) }
				.onSuccess { channels.updateFavorite(channel.id, favourite) }
				.onFailure { Timber.w(it, "Favourite toggle failed") }
		}
	}
}
