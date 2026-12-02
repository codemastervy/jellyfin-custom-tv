package org.homemedia.tv

import android.app.Application
import androidx.lifecycle.lifecycleScope
import org.homemedia.tv.core.HomeMediaSession
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.theme.ThemeRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.AppTheme
import org.koin.core.context.GlobalContext
import timber.log.Timber

/** Entry point called from upstream JellyfinApplication.onCreate (after Koin is started). */
object HomeMediaRuntime {
	fun onCreate(app: Application) {
		try {
			val koin = GlobalContext.get()
			HomeMediaTheme.enabled = koin.get<UserPreferences>()[UserPreferences.appTheme] == AppTheme.HOMEMEDIA
			val layout = koin.get<LayoutRepository>().cached()
			HomeMediaTheme.tokens = ThemeRepository.applyOverrides(koin.get<ThemeRepository>().loadInitial(), layout.theme)
			koin.get<org.homemedia.tv.core.HomeMediaBackground>().install()
			koin.get<org.homemedia.tv.core.HomeMediaActivityWatcher>().install(app)
			koin.get<org.homemedia.tv.core.ScreensaverSync>().install(androidx.lifecycle.ProcessLifecycleOwner.get().lifecycleScope)
			koin.get<HomeMediaSession>().start()
		} catch (e: Exception) {
			// Never block app start; upstream behaviour continues without HomeMedia extras.
			Timber.e(e, "HomeMedia runtime failed to start")
		}
	}
}
