package org.homemedia.tv.look

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.home.LabelPills
import org.homemedia.tv.plugin.PluginClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject
import java.util.UUID

@Serializable
data class LabelsRequest(val ids: List<String>)

/**
 * 4K / DV / HDR / Atmos labels from the plugin (POST /HomeMediaTv/Labels), cached in memory. Card requests made within
 * 150 ms are sent as one call, so a row of cards costs one request.
 */
class PosterLabels(private val plugin: PluginClient) {
	private val _labels = MutableStateFlow<Map<String, List<String>>>(emptyMap())
	val labels: StateFlow<Map<String, List<String>>> = _labels
	private val pending = LinkedHashSet<String>()
	private var scheduled = false
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

	fun cached(id: UUID): List<String>? = _labels.value[key(id)]

	/** Ask for an item's labels; they arrive in [labels]. */
	fun request(id: UUID) {
		val k = key(id)
		if (_labels.value.containsKey(k)) return
		synchronized(pending) {
			pending += k
			if (scheduled) return
			scheduled = true
		}
		scope.launch {
			delay(150)
			val batch = synchronized(pending) { pending.toList().also { pending.clear(); scheduled = false } }
			runCatching { fetch(batch) }
		}
	}

	/** Fetch labels for the ids not cached yet (max 200 per call). Items without labels get an empty list. */
	suspend fun load(ids: Collection<UUID>) = fetch(ids.map(::key))

	private suspend fun fetch(keys: List<String>) {
		if (!EffectiveLook.current().posterLabels) return
		val missing = keys.filter { !_labels.value.containsKey(it) }.distinct()
		for (chunk in missing.chunked(200)) {
			val reply = plugin.postFor("Labels", LabelsRequest.serializer(), LabelsRequest(chunk),
				MapSerializer(String.serializer(), ListSerializer(String.serializer()))) ?: return
			_labels.update { m -> m + chunk.associateWith { reply[it].orEmpty() } }
		}
	}

	private fun key(id: UUID) = id.toString().replace("-", "")
}

/** Label pills drawn over a card (top-right): NEW plus the plugin's 4K/DV/HDR/Atmos. Hooked into upstream CardPresenter. */
@Composable
fun CardLabels(item: BaseItemDto?, modifier: Modifier = Modifier) {
	if (item == null) return
	if (item.type !in setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE, BaseItemKind.SEASON)) return
	val look = EffectiveLook.current()
	if (!look.posterLabels && !look.newLabels) return
	val repo = koinInject<PosterLabels>()
	val all by repo.labels.collectAsState()
	LaunchedEffect(item.id) { if (look.posterLabels) repo.request(item.id) }
	val tags = buildList {
		if (look.newLabels && NewLabel.isNew(item, look.settings)) add("NEW")
		if (look.posterLabels) addAll(all[item.id.toString().replace("-", "")].orEmpty().take(2))
	}
	if (tags.isEmpty()) return
	Box(modifier.padding(6.dp), contentAlignment = Alignment.TopEnd) { LabelPills(tags) }
}
