package org.homemedia.tv.livetv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.homemedia.tv.core.HomeMediaHttp
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.plugin.CountriesResponse
import org.homemedia.tv.plugin.PluginClient
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.io.File
import java.util.UUID

/** A channel ready for the HomeMedia rows. */
data class LiveChannel(val item: BaseItemDto) {
	val id: UUID get() = item.id
	val number: String? get() = item.number
	val name: String get() = item.name.orEmpty()
	val isFavorite: Boolean get() = item.userData?.isFavorite == true
	val currentProgram: BaseItemDto? get() = item.currentProgram
	val hasLogo: Boolean get() = item.imageTags?.containsKey(ImageType.PRIMARY) == true

	fun summary() = ChannelSummary(id.toString(), number, name, isFavorite)

	/** 0..1 progress of the current programme, null if unknown. */
	fun progress(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): Float? {
		val p = currentProgram ?: return null
		val start = p.startDate ?: return null
		val end = p.endDate ?: return null
		val total = java.time.Duration.between(start, end).toMillis().toFloat()
		if (total <= 0) return null
		return (java.time.Duration.between(start, now).toMillis() / total).coerceIn(0f, 1f)
	}
}

/**
 * All Live TV channels from one GET /LiveTv/Channels?AddCurrentProgram=true call, cached for
 * [CACHE_MS] (2 min) and refreshed when screens resume.
 */
class ChannelRepository(private val api: ApiClient) {
	private val mutex = Mutex()
	private var loadedAt = 0L
	private val _channels = MutableStateFlow<List<LiveChannel>>(emptyList())
	val channels: StateFlow<List<LiveChannel>> = _channels.asStateFlow()

	suspend fun get(force: Boolean = false): List<LiveChannel> = mutex.withLock {
		val now = System.currentTimeMillis()
		if (!force && _channels.value.isNotEmpty() && now - loadedAt < CACHE_MS) return _channels.value
		try {
			val items = withContext(Dispatchers.IO) {
				api.liveTvApi.getLiveTvChannels(
					addCurrentProgram = true,
					enableImages = true,
					enableUserData = true,
					fields = setOf(ItemFields.CHANNEL_INFO),
					sortBy = setOf(ItemSortBy.SORT_NAME),
				).content.items
			}
			_channels.value = items.map(::LiveChannel)
			loadedAt = now
		} catch (e: Exception) {
			Timber.w(e, "Failed to load Live TV channels")
		}
		_channels.value
	}

	fun cached(): List<LiveChannel> = _channels.value

	fun byId(id: String): LiveChannel? = _channels.value.firstOrNull { RecentChannelsStore.sameId(it.id.toString(), id) }

	/** Update favourite state locally after a toggle so rows refresh without a reload. */
	fun updateFavorite(id: UUID, favorite: Boolean) {
		_channels.value = _channels.value.map {
			if (it.id == id) LiveChannel(it.item.copy(userData = it.item.userData?.copy(isFavorite = favorite))) else it
		}
	}

	fun invalidate() {
		loadedAt = 0
	}

	companion object {
		const val CACHE_MS = 2 * 60 * 1000L
	}
}

/**
 * Country data: plugin /HomeMediaTv/Countries when installed, else the countries JSON URL (last good
 * copy cached on the TV), else the built-in table.
 */
class CountryRepository(
	private val context: Context,
	private val plugin: PluginClient,
	private val http: HomeMediaHttp,
	private val prefs: HomeMediaPreferences,
) {
	private val jsonCache get() = File(context.filesDir, "homemedia/countries.json")
	private var pluginData: CountriesResponse? = null
	private var pluginLoadedAt = 0L

	suspend fun resolver(): CountryResolver {
		val now = System.currentTimeMillis()
		if (plugin.isPresent && (pluginData == null || now - pluginLoadedAt > ChannelRepository.CACHE_MS)) {
			plugin.get("Countries", CountriesResponse.serializer())?.let {
				pluginData = it
				pluginLoadedAt = now
			}
		}
		val pluginResult = pluginData?.takeIf { plugin.isPresent && it.channels.isNotEmpty() }
		if (pluginResult != null) return CountryResolver(plugin = pluginResult, json = cachedJson())
		return CountryResolver(json = refreshJson())
	}

	private fun cachedJson(): CountriesJson? = runCatching {
		jsonCache.takeIf { it.exists() }?.readText()?.let(CountryResolver::parseJson)
	}.getOrNull()

	/** Fetch the countries JSON at most every 6 h; keep the last good copy. */
	private suspend fun refreshJson(): CountriesJson? {
		val cached = cachedJson()
		val now = System.currentTimeMillis()
		if (cached != null && now - prefs[HomeMediaPreferences.countriesFetchedAt] < 6 * 60 * 60 * 1000L) return cached
		val url = prefs[HomeMediaPreferences.countriesUrl].trim()
		if (url.isEmpty()) return cached
		val result = http.get(url)
		val parsed = result.body?.takeIf { result.ok }?.let(CountryResolver::parseJson)
		if (parsed != null) {
			runCatching {
				jsonCache.parentFile?.mkdirs()
				jsonCache.writeText(result.body!!)
			}
			prefs[HomeMediaPreferences.countriesFetchedAt] = now
			return parsed
		}
		prefs[HomeMediaPreferences.countriesFetchedAt] = now // don't hammer a missing URL; retry in 6 h
		return cached
	}
}
