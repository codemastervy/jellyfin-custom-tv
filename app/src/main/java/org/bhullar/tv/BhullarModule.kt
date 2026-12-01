package org.bhullar.tv

import org.bhullar.tv.core.BhullarHttp
import org.bhullar.tv.core.BhullarPreferences
import org.bhullar.tv.core.BhullarSession
import org.bhullar.tv.core.LayoutRepository
import org.bhullar.tv.plugin.PluginClient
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
}
