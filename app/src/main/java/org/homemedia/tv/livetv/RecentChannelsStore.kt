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
class RecentChannelsStore(
	private val storage: RecentStorage,
	/** Where another user's list is put away, and who the current list belongs to ("owner"). */
	private val archive: ((String) -> RecentStorage)? = null,
) {
	private val _channels = MutableStateFlow(load())
	val channels: StateFlow<List<RecentChannel>> = _channels.asStateFlow()

	private fun load(): List<RecentChannel> = storage.read()?.let(::decode).orEmpty()

	private fun decode(text: String): List<RecentChannel> =
		runCatching { HomeMediaJson.decodeFromString(RecentList.serializer(), text).channels }.getOrNull()?.let(::normalize).orEmpty()

	private fun encode(list: List<RecentChannel>) = HomeMediaJson.encodeToString(RecentList.serializer(), RecentList(list))

	/**
	 * The signed-in user changed: put the current list away under its owner and bring back [userId]'s, so one
	 * person's channels don't show up in (or get sent to the server as) somebody else's.
	 */
	@Synchronized
	fun switchUser(userId: String) {
		val files = archive ?: return
		val user = key(userId)
		val owner = files(OWNER).read()?.trim().orEmpty()
		if (owner == user) return
		if (owner.isNotEmpty()) {
			files(owner).write(encode(_channels.value))
			update(files(user).read()?.let(::decode).orEmpty())
		}
		files(OWNER).write(user)
	}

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
		storage.write(encode(list))
	}

	companion object {
		const val LIMIT = 30
		const val OWNER = "owner"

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
