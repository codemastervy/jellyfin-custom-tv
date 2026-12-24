package org.homemedia.tv

import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.HomeMediaSession
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.livetv.ChannelActions
import org.homemedia.tv.livetv.ChannelRepository
import org.homemedia.tv.livetv.CountryRepository
import org.homemedia.tv.livetv.FileRecentStorage
import org.homemedia.tv.livetv.RecentChannelsStore
import org.homemedia.tv.faststart.FastStartRepository
import org.homemedia.tv.faststart.WarmManager
import org.homemedia.tv.plugin.PluginClient
import java.io.File
import org.homemedia.tv.theme.ThemeRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Koin bindings for all Home Media TV code (registered in upstream KoinInitializer). */
val homemediaModule = module {
	single { HomeMediaPreferences(androidContext()) }
	single { HomeMediaHttp() }
	single { PluginClient(get(), get()) }
	single { ThemeRepository(androidContext(), get(), get(), get(), get()) }
	single { LayoutRepository(androidContext(), get(), get()) }
	single { org.homemedia.tv.look.PosterLabels(get()) }
	single { org.homemedia.tv.discovery.DiscoveryClient(get(), get()) }
	single { HomeMediaSession(get(), get(), get(), get()) }
	single { ChannelRepository(get()) }
	single { CountryRepository(androidContext(), get(), get(), get()) }
	single {
		val dir = File(androidContext().filesDir, "homemedia")
		RecentChannelsStore(FileRecentStorage(File(dir, "recent.json"))) { name -> FileRecentStorage(File(dir, "recent-$name.json")) }
	}
	single { ChannelActions(get(), get(), get(), get(), get(), get()) }
	single { FastStartRepository(androidContext(), get(), get()) }
	single { org.homemedia.tv.update.UpdateManager(androidContext(), get(), get(), get()) }
	single { WarmManager(androidContext(), get(), get(), get(), get()) }
	single { org.homemedia.tv.core.HomeMediaActivityWatcher(get()) }
	single {
		val warm = get<WarmManager>()
		org.homemedia.tv.faststart.FocusPrefetcher(org.homemedia.tv.faststart.HandlerScheduler()) { id ->
			val job = warm.prefetch(id)
			org.homemedia.tv.faststart.Cancellable { job.cancel() }
		}
	}
	single { org.homemedia.tv.core.ScreensaverSync(get(), get(), get()) }
	single { org.homemedia.tv.dvdmenu.DvdMenuClient(get(), get()) }
	single { org.homemedia.tv.dvdmenu.DvdMenuPlayback(get(), get()).also { org.homemedia.tv.dvdmenu.DvdMenuPlayback.instance = it } }
	single { org.homemedia.tv.core.HomeMediaBackground(androidContext(), get(), get(), get(), get(), get()) }
}
