package org.bhullar.tv

import org.bhullar.tv.core.BhullarHttp
import org.bhullar.tv.core.BhullarPreferences
import org.bhullar.tv.core.BhullarSession
import org.bhullar.tv.core.LayoutRepository
import org.bhullar.tv.livetv.ChannelActions
import org.bhullar.tv.livetv.ChannelRepository
import org.bhullar.tv.livetv.CountryRepository
import org.bhullar.tv.livetv.FileRecentStorage
import org.bhullar.tv.livetv.RecentChannelsStore
import org.bhullar.tv.faststart.FastStartRepository
import org.bhullar.tv.faststart.WarmManager
import org.bhullar.tv.plugin.PluginClient
import java.io.File
import org.bhullar.tv.theme.ThemeRepository
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Koin bindings for all Bhullar TV code (registered in upstream KoinInitializer). */
val bhullarModule = module {
	single { BhullarPreferences(androidContext()) }
	single { BhullarHttp() }
	single { PluginClient(get(), get()) }
	single { ThemeRepository(androidContext(), get(), get(), get(), get()) }
	single { LayoutRepository(androidContext(), get(), get()) }
	single { BhullarSession(get(), get(), get(), get()) }
	single { ChannelRepository(get()) }
	single { CountryRepository(androidContext(), get(), get(), get()) }
	single { RecentChannelsStore(FileRecentStorage(File(androidContext().filesDir, "bhullar/recent.json"))) }
	single { ChannelActions(get(), get(), get(), get(), get(), get()) }
	single { FastStartRepository(androidContext(), get(), get()) }
	single { org.bhullar.tv.update.UpdateManager(androidContext(), get(), get(), get()) }
	single { WarmManager(androidContext(), get(), get(), get(), get()) }
	single { org.bhullar.tv.core.BhullarActivityWatcher(get()) }
	single {
		val warm = get<WarmManager>()
		org.bhullar.tv.faststart.FocusPrefetcher(org.bhullar.tv.faststart.HandlerScheduler()) { id ->
			val job = warm.prefetch(id)
			org.bhullar.tv.faststart.Cancellable { job.cancel() }
		}
	}
	single { org.bhullar.tv.core.ScreensaverSync(get(), get(), get()) }
	single { org.bhullar.tv.core.BhullarBackground(androidContext(), get(), get(), get(), get(), get()) }
}
