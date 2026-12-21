package org.homemedia.tv.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.discovery.DiscoveryLogic
import org.homemedia.tv.plugin.PluginClient
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.context.GlobalContext
import timber.log.Timber

@Serializable
data class Preroll(val id: String = "", val name: String = "")

/** GET /HomeMediaTv/Cinema/Plan/{itemId} */
@Serializable
data class CinemaPlan(val prerolls: List<Preroll> = emptyList(), val trailers: List<String> = emptyList())

/**
 * Cinema Mode: pre-rolls from a server folder and trailers of unwatched movies before a movie that starts from the
 * beginning. Off by default. When it is on, upstream's own server intros are skipped so nothing plays twice.
 */
object HomeMediaCinema {
	/** Pre-rolls waiting to play before the next video launch (taken once). */
	@Volatile private var pending: List<Preroll> = emptyList()

	/** Whether Cinema Mode applies on this TV: the dashboard switch, and this TV hasn't switched it off. Pure. */
	fun on(server: PlayerSettings, local: String) = server.cinemaMode && local != "off"

	@JvmStatic
	fun on(): Boolean {
		val koin = GlobalContext.getOrNull() ?: return false
		val layout = koin.getOrNull<LayoutRepository>()?.cached() ?: return false
		val plugin = koin.getOrNull<PluginClient>() ?: return false
		return plugin.isPresent && on(layout.player, koin.get<HomeMediaPreferences>()[HomeMediaPreferences.cinemaMode])
	}

	/**
	 * The intros for a movie: library trailers (marked as trailers, like upstream's intros) and, held back for the
	 * launcher, the pre-rolls. Empty when Cinema Mode is off or the plan can't be loaded.
	 */
	suspend fun intros(movie: BaseItemDto): List<BaseItemDto> {
		pending = emptyList()
		if (!on() || movie.type != BaseItemKind.MOVIE) return emptyList()
		return runCatching {
			val koin = GlobalContext.get()
			val n = movie.id.toString().replace("-", "")
			val plan = koin.get<PluginClient>().get("Cinema/Plan/$n", CinemaPlan.serializer()) ?: return emptyList()
			pending = plan.prerolls
			val ids = plan.trailers.mapNotNull(DiscoveryLogic::uuid)
			if (ids.isEmpty()) return emptyList()
			val api = koin.get<ApiClient>()
			withContext(Dispatchers.IO) {
				api.itemsApi.getItems(ids = ids, fields = ItemRepository.itemFields).content.items
			}.sortedBy { ids.indexOf(it.id) }.map { it.copy(type = BaseItemKind.TRAILER) }
		}.onFailure { Timber.w(it, "Cinema Mode plan") }.getOrDefault(emptyList())
	}

	/** The pre-rolls for this launch, once. */
	@JvmStatic
	fun takePrerolls(): List<Preroll> = pending.also { pending = emptyList() }

	/** Plugin URL of a pre-roll file. */
	fun url(base: String, id: String) = base.trimEnd('/') + "/HomeMediaTv/Cinema/File/" + id
}
