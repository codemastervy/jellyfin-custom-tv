package org.bhullar.tv

import android.app.Application
import androidx.lifecycle.lifecycleScope
import org.bhullar.tv.core.BhullarSession
import org.bhullar.tv.core.LayoutRepository
import org.bhullar.tv.theme.BhullarTheme
import org.bhullar.tv.theme.ThemeRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.AppTheme
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** Entry point called from upstream JellyfinApplication.onCreate (after Koin is started). */
object BhullarRuntime {
	fun onCreate(app: Application) {
		try {
			val koin = GlobalContext.get()
			BhullarTheme.enabled = koin.get<UserPreferences>()[UserPreferences.appTheme] == AppTheme.BHULLAR
			val layout = koin.get<LayoutRepository>().cached()
			BhullarTheme.tokens = ThemeRepository.applyOverrides(koin.get<ThemeRepository>().loadInitial(), layout.theme)
			koin.get<org.bhullar.tv.core.BhullarBackground>().install()
			koin.get<org.bhullar.tv.core.BhullarActivityWatcher>().install(app)
			koin.get<org.bhullar.tv.core.ScreensaverSync>().install(androidx.lifecycle.ProcessLifecycleOwner.get().lifecycleScope)
			koin.get<BhullarSession>().start()
		} catch (e: Exception) {
			// Never block app start; upstream behaviour continues without Bhullar extras.
			Timber.e(e, "Bhullar runtime failed to start")
		}
	}
}
