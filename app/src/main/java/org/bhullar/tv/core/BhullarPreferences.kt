package org.bhullar.tv.core

import android.content.Context
import org.jellyfin.preference.booleanPreference
import org.jellyfin.preference.intPreference
import org.jellyfin.preference.longPreference
import org.jellyfin.preference.store.SharedPreferenceStore
import org.jellyfin.preference.stringPreference

/**
 * Per-TV Bhullar settings (stored on the TV). Empty strings / -1 mean "use the server layout".
 * Per-TV values only override the admin layout when the admin allows it (TvLayout.allowTvOverrides).
 */
class BhullarPreferences(context: Context) : SharedPreferenceStore(
	sharedPreferences = context.getSharedPreferences("bhullar", Context.MODE_PRIVATE)
) {
	companion object {
		const val DEFAULT_COUNTRIES_URL = "http://192.168.68.51:8080/assets/jellyfin-countries.json"

		/** "" = server default, otherwise a StartScreen name. */
		val startScreen = stringPreference("start_screen", "")
		/** -1 = server default. */
		val numberEntryDelayMs = intPreference("number_entry_delay_ms", -1)
		/** "" = server default, "on"/"off" otherwise. */
		val directPlay = stringPreference("direct_play", "")
		val showCountryRowsOnHome = booleanPreference("home_country_rows", true)
		val slideshowEnabled = booleanPreference("slideshow_enabled", true)
		val autoUpdateCheck = booleanPreference("auto_update_check", true)
		val countriesUrl = stringPreference("countries_url", DEFAULT_COUNTRIES_URL)

		// Internal state
		val themeFetchedAt = longPreference("theme_fetched_at", 0)
		val countriesFetchedAt = longPreference("countries_fetched_at", 0)
		val lastUpdateCheck = longPreference("last_update_check", 0)
		val layoutFetchedAt = longPreference("layout_fetched_at", 0)
		val screensaverApplied = longPreference("screensaver_applied_ms", 0)
	}
}
