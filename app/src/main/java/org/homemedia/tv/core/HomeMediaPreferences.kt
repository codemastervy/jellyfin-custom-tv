package org.homemedia.tv.core

import android.content.Context
import org.jellyfin.preference.booleanPreference
import org.jellyfin.preference.intPreference
import org.jellyfin.preference.longPreference
import org.jellyfin.preference.store.SharedPreferenceStore
import org.jellyfin.preference.stringPreference

/**
 * Per-TV HomeMedia settings (stored on the TV). Empty strings / -1 mean "use the server layout".
 * Per-TV values only override the admin layout when the admin allows it (TvLayout.allowTvOverrides).
 */
class HomeMediaPreferences(context: Context) : SharedPreferenceStore(
	sharedPreferences = context.getSharedPreferences("homemedia", Context.MODE_PRIVATE)
) {
	companion object {
		const val DEFAULT_COUNTRIES_URL = "" // optional; empty = plugin or built-in table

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
		/** Look: "" = the dashboard default. */
		val mediaBarLayout = stringPreference("media_bar_layout", "")
		val mediaBarSource = stringPreference("media_bar_source", "")
		/** "" = dashboard default, "on"/"off". */
		val oled = stringPreference("oled", "")
		/** "" = follow the dashboard, "off" = never on this TV. */
		val trailerPreview = stringPreference("trailer_preview", "")
		val setupDoneFor = stringPreference("setup_done_for", "")
		/** JSON map row title → RowStyle name; missing = dashboard default. */
		val rowStyles = stringPreference("row_styles", "{}")
		/** Home row titles seen on this TV (newline separated), for the settings list. */
		val rowStyleTitles = stringPreference("row_style_titles", "")
		/** "" = dashboard default, else DetailStyle name. */
		val detailStyle = stringPreference("detail_style", "")
		/** Ratings and discovery: this TV's own switches (the dashboard switch must be on too). */
		val ratingsOnTv = booleanPreference("ratings_on_tv", true)
		val chartRowsOnTv = booleanPreference("chart_rows_on_tv", true)
		val smartSearchOnTv = booleanPreference("smart_search_on_tv", true)
		/** like, stars5 or ten. */
		val ratingScale = stringPreference("rating_scale", "stars5")
		/** "" = dashboard default, else SkipStyle name. */
		val skipButtonStyle = stringPreference("skip_button_style", "")
		/** "" = follow the dashboard, "off" = never on this TV. */
		val cinemaMode = stringPreference("cinema_mode", "")
		/** Player and Live TV: this TV's own switches (the dashboard switch must be on too). */
		val dualSubsOnTv = booleanPreference("dual_subs_on_tv", true)
		val recordingsManagerOnTv = booleanPreference("recordings_manager_on_tv", true)
		val timeshiftOnTv = booleanPreference("timeshift_on_tv", true)
		val stallRecoveryOnTv = booleanPreference("stall_recovery_on_tv", true)
		/** Second subtitle look: size (Small/Medium/Large), colour (White/Yellow/Cyan), place (Top/AboveFirst). */
		val dualSubsSize = stringPreference("dual_subs_size", "Medium")
		val dualSubsColour = stringPreference("dual_subs_colour", "White")
		val dualSubsPlace = stringPreference("dual_subs_place", "Top")
		/** Family: Kids Mode on this TV, and the local PIN hash that unlocks it (works offline). */
		val kidsMode = booleanPreference("kids_mode", false)
		val kidsPinHash = stringPreference("kids_pin_hash", "")
		val kidsFails = intPreference("kids_fails", 0)
		val kidsLockouts = intPreference("kids_lockouts", 0)
		val kidsLockUntil = longPreference("kids_lock_until", 0)
		/** Settings sync: write to (and read first from) the "tv" profile instead of "all". */
		val syncUseTvProfile = booleanPreference("sync_use_tv_profile", false)
		/** Settings sync state: last synced value and time per key (JSON), last applied push. */
		val syncSnapshot = stringPreference("sync_snapshot", "{}")
		val syncPushVersion = intPreference("sync_push_version", 0)
		/** Whose values the snapshot holds, and the last applied push of the other users of this TV (JSON). */
		val syncOwner = stringPreference("sync_owner", "")
		val syncPushVersions = stringPreference("sync_push_versions", "{}")

		// Internal state
		val themeFetchedAt = longPreference("theme_fetched_at", 0)
		val countriesFetchedAt = longPreference("countries_fetched_at", 0)
		val lastUpdateCheck = longPreference("last_update_check", 0)
		val layoutFetchedAt = longPreference("layout_fetched_at", 0)
		val screensaverApplied = longPreference("screensaver_applied_ms", 0)
	}
}
