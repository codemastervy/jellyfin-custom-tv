package org.homemedia.tv.look

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.plugin.PluginClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class LabelsRequest(val ids: List<String>)

/** 4K / DV / HDR / Atmos labels from the plugin (POST /HomeMediaTv/Labels), cached in memory. */
class PosterLabels(private val plugin: PluginClient) {
	private val cache = ConcurrentHashMap<String, List<String>>()

	fun cached(id: UUID): List<String>? = cache[key(id)]

	/** Fetch labels for the ids not cached yet (max 200 per call). Items without labels get an empty list. */
	suspend fun load(ids: Collection<UUID>) {
		if (!EffectiveLook.current().posterLabels) return
		val missing = ids.map(::key).filter { !cache.containsKey(it) }.distinct()
		for (chunk in missing.chunked(200)) {
			val reply = plugin.postFor("Labels", LabelsRequest.serializer(), LabelsRequest(chunk),
				MapSerializer(String.serializer(), ListSerializer(String.serializer()))) ?: return
			for (id in chunk) cache[id] = reply[id].orEmpty()
		}
	}

	private fun key(id: UUID) = id.toString().replace("-", "")
}
