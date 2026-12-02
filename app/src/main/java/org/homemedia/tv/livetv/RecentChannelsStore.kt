package org.homemedia.tv.livetv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.homemedia.tv.plugin.HomeMediaJson
import org.homemedia.tv.plugin.RecentChannel
import org.homemedia.tv.plugin.RecentList
import java.io.File

/** Persistence for the recent list (a JSON file on the TV; in-memory in tests). */
interface RecentStorage {
	fun read(): String?
	fun write(text: String)
}

class FileRecentStorage(private val file: File) : RecentStorage {
	override fun read(): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
	override fun write(text: String) {
		runCatching {
			file.parentFile?.mkdirs()
			val tmp = File(file.parentFile, file.name + ".tmp")
			tmp.writeText(text)
			tmp.renameTo(file)
		}
	}
}

/**
 * The last [LIMIT] channels watched on this TV, most recent first, persisted across restarts and
 * merged with the per-user list from the companion plugin (/HomeMediaTv/Recent).
 */
class RecentChannelsStore(private val storage: RecentStorage) {
	private val _channels = MutableStateFlow(load())
	val channels: StateFlow<List<RecentChannel>> = _channels.asStateFlow()

	private fun load(): List<RecentChannel> = storage.read()?.let { text ->
		runCatching { HomeMediaJson.decodeFromString(RecentList.serializer(), text).channels }.getOrNull()
	}?.let(::normalize).orEmpty()

	@Synchronized
	fun record(channelId: String, now: Long = System.currentTimeMillis()) {
		update(normalize(listOf(RecentChannel(channelId, now)) + _channels.value))
	}

	@Synchronized
	fun merge(remote: List<RecentChannel>) {
		update(normalize(_channels.value + remote))
	}

	@Synchronized
	fun remove(channelId: String) {
		update(_channels.value.filterNot { sameId(it.channelId, channelId) })
	}

	fun ids(): List<String> = _channels.value.map { it.channelId }

	/** The channel watched before the most recent one ("last channel"). */
	fun previous(): String? = _channels.value.getOrNull(1)?.channelId

	private fun update(list: List<RecentChannel>) {
		_channels.value = list
		storage.write(HomeMediaJson.encodeToString(RecentList.serializer(), RecentList(list)))
	}

	companion object {
		const val LIMIT = 30

		fun key(id: String) = id.replace("-", "").lowercase()
		fun sameId(a: String, b: String) = key(a) == key(b)

		/** Newest first, one entry per channel (latest time wins), at most [LIMIT]. */
		fun normalize(list: List<RecentChannel>): List<RecentChannel> = list
			.groupBy { key(it.channelId) }
			.map { (_, entries) -> entries.maxBy { it.watchedAt } }
			.sortedByDescending { it.watchedAt }
			.take(LIMIT)
	}
}
