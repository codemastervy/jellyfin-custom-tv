package org.jellyfin.androidtv

import android.app.Application
import android.content.Context

class JellyfinApplication : Application() {
	override fun attachBaseContext(base: Context?) {
		super.attachBaseContext(base)
		// Home Media TV: crash reporting (ACRA) disabled - no analytics or tracking.
		// TelemetryService.init(this)
	}

	override fun onCreate() {
		super.onCreate()
		org.homemedia.tv.HomeMediaRuntime.onCreate(this)
	}
}
