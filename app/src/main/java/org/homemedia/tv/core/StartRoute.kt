package org.homemedia.tv.core

import android.app.Activity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.homemedia.tv.livetv.ChannelActions
import org.homemedia.tv.livetv.RecentChannelsStore
import org.homemedia.tv.livetv.player.LiveTvPlayerHelper
import org.homemedia.tv.plugin.StartScreen
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.livetv.TvManager
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.util.UUID

/** "Open straight into" (Home / Live TV / Last channel), applied when the app starts without a requested item. */
sealed interface StartRoute {
	data object Home : StartRoute
	data object LiveTv : StartRoute
	data class Channel(val id: String) : StartRoute

	companion object {
		fun plan(screen: StartScreen, hasLiveTv: Boolean, lastChannel: String?): StartRoute = when {
			!hasLiveTv || screen == StartScreen.Home -> Home
			screen == StartScreen.LastChannel && lastChannel != null -> Channel(lastChannel)
			else -> LiveTv
		}

		/** Channel to start once MainActivity is showing (consumed once). */
		@Volatile
		private var pendingChannel: String? = null

		/**
		 * Called from upstream StartupActivity: returns the destination to open (null = upstream default,
		 * Home). Never blocks start for more than ~2 s; any error means Home.
		 */
		@JvmStatic
		suspend fun destination(api: ApiClient): Destination.Fragment? = runCatching {
			val koin = GlobalContext.get()
			val settings = koin.get<LayoutRepository>().effective
			if (settings.startScreen == StartScreen.Home) return null
			withTimeoutOrNull(2_000) {
				withContext(Dispatchers.IO) {
					val views by api.userViewsApi.getUserViews()
					val liveTv = views.items.firstOrNull { it.collectionType == CollectionType.LIVETV }
					val last = koin.get<RecentChannelsStore>().ids().firstOrNull() ?: TvManager.getLastLiveTvChannel()?.toString()
					when (val route = plan(settings.startScreen, liveTv != null, last)) {
						StartRoute.Home -> null
						StartRoute.LiveTv -> ItemLauncherHelper.getUserViewDestination(liveTv!!)
						is Channel -> {
							pendingChannel = route.id
							ItemLauncherHelper.getUserViewDestination(liveTv!!)
						}
					}
				}
			}
		}.onFailure { Timber.w(it, "Start route") }.getOrNull()

		/** Called when the main activity resumes: plays the pending last channel. */
		suspend fun onMainResumed(activity: Activity) {
			val id = pendingChannel ?: return
			pendingChannel = null
			runCatching {
				val koin = GlobalContext.get()
				val api = koin.get<ApiClient>()
				val item = withContext(Dispatchers.IO) {
					api.userLibraryApi.getItem(itemId = UUID.fromString(LiveTvPlayerHelper.normalizeUuid(id))).content
				}
				koin.get<ChannelActions>().play(activity, item)
			}.onFailure { Timber.w(it, "Could not start the last channel") }
		}
	}
}
