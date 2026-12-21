package org.homemedia.tv.livetv

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.plugin.PluginClient
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.toolbar.HomeMediaTopBar
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.koin.compose.koinInject
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.time.ZoneId

/**
 * Recordings manager: recordings grouped by series with size and date (multi-select delete for users allowed to
 * manage Live TV), scheduled recordings (cancel) and series recordings (cancel). Upstream's recordings browsing stays.
 */
class RecordingsManagerFragment : Fragment() {
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply { setContent { RecordingsManagerScreen() } }

	companion object {
		const val SECTION = "recordings_manage"
		fun destination() = fragmentDestination<RecordingsManagerFragment>()

		/** Dashboard switch and this TV's switch. */
		fun on(server: Boolean?, local: Boolean) = server == true && local

		@JvmStatic
		fun on(): Boolean {
			val koin = GlobalContext.getOrNull() ?: return false
			if (koin.getOrNull<PluginClient>()?.isPresent != true) return false
			return on(koin.getOrNull<LayoutRepository>()?.cached()?.player?.recordingsManager, koin.get<HomeMediaPreferences>()[HomeMediaPreferences.recordingsManagerOnTv])
		}
	}
}

private data class ManagerData(val groups: List<RecordingGroup>, val timers: List<TimerInfoDto>, val series: List<SeriesTimerInfoDto>)

private fun BaseItemDto.toRow(zone: ZoneId) = RecordingRow(
	id = id.toString(),
	series = seriesName?.takeIf { it.isNotBlank() } ?: name.orEmpty(),
	title = listOfNotNull(episodeTitle?.takeIf { it.isNotBlank() && it != seriesName }, name?.takeIf { seriesName != null && it != seriesName }).firstOrNull() ?: name.orEmpty(),
	dateMs = (startDate ?: dateCreated)?.atZone(ZoneId.of("UTC"))?.withZoneSameInstant(zone)?.toInstant()?.toEpochMilli(),
	sizeBytes = mediaSources?.firstOrNull()?.size,
)

private suspend fun load(api: ApiClient): ManagerData = withContext(Dispatchers.IO) {
	val zone = ZoneId.systemDefault()
	val recordings = runCatching { api.liveTvApi.getRecordings(fields = ItemRepository.itemFields, enableImages = false).content.items }
		.onFailure { Timber.w(it, "Recordings manager: recordings") }.getOrDefault(emptyList())
	val timers = runCatching { api.liveTvApi.getTimers().content.items }.getOrDefault(emptyList())
	val series = runCatching { api.liveTvApi.getSeriesTimers().content.items }.getOrDefault(emptyList())
	ManagerData(RecordingsLogic.group(recordings.map { it.toRow(zone) }), timers.sortedBy { it.startDate }, series.sortedBy { it.name.orEmpty().lowercase() })
}

/** Keep up to, start early, end late, or stop. Calls back with the changed timer, or null to stop the series. */
private fun seriesMenu(context: Context, st: SeriesTimerInfoDto, onChange: (SeriesTimerInfoDto?) -> Unit) {
	val keep = RecordingsLogic.keepChoices
	val early = RecordingsLogic.paddingChoices
	val late = RecordingsLogic.paddingChoices
	val items = arrayOf(
		"Keep: " + (st.keepUpTo?.takeIf { it > 0 }?.let { "up to $it" } ?: "all"),
		"Start early: " + RecordingsLogic.minutes(st.prePaddingSeconds),
		"End late: " + RecordingsLogic.minutes(st.postPaddingSeconds),
		"Stop this series recording",
	)
	AlertDialog.Builder(context)
		.setTitle(st.name.orEmpty())
		.setItems(items) { _, which ->
			when (which) {
				0 -> pick(context, "Keep how many?", keep.map { if (it == 0) "All" else "Up to $it" }) { onChange(st.copy(keepUpTo = keep[it])) }
				1 -> pick(context, "Start early", early.map { RecordingsLogic.minutes(it) }) { onChange(st.copy(prePaddingSeconds = early[it])) }
				2 -> pick(context, "End late", late.map { RecordingsLogic.minutes(it) }) { onChange(st.copy(postPaddingSeconds = late[it])) }
				else -> confirm(context, "Stop recording ${st.name.orEmpty()}? Recordings already made stay.", "Stop series") { onChange(null) }
			}
		}
		.setNegativeButton(android.R.string.cancel, null)
		.show()
}

private fun pick(context: Context, title: String, labels: List<String>, onPick: (Int) -> Unit) {
	AlertDialog.Builder(context)
		.setTitle(title)
		.setItems(labels.toTypedArray()) { _, which -> onPick(which) }
		.setNegativeButton(android.R.string.cancel, null)
		.show()
}

private fun confirm(context: Context, message: String, action: String, onYes: () -> Unit) {
	AlertDialog.Builder(context)
		.setMessage(message)
		.setPositiveButton(action) { _, _ -> onYes() }
		.setNegativeButton(android.R.string.cancel, null)
		.show()
}

@Composable
private fun RecordingsManagerScreen() {
	val api = koinInject<ApiClient>()
	val users = koinInject<UserRepository>()
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val canManage = remember { Utils.canManageRecordings(users.currentUser.value) }
	var data by remember { mutableStateOf<ManagerData?>(null) }
	var selected by remember { mutableStateOf(emptySet<String>()) }
	var reload by remember { mutableIntStateOf(0) }
	var busy by remember { mutableStateOf(false) }
	val first = remember { FocusRequester() }
	LaunchedEffect(reload) { data = load(api); selected = selected.filter { id -> data?.groups?.any { g -> g.rows.any { it.id == id } } == true }.toSet() }

	fun deleteSelected() {
		val ids = selected.toList()
		confirm(context, "Delete ${ids.size} recording${if (ids.size == 1) "" else "s"}? This removes the files from the server.", "Delete") {
			busy = true
			scope.launch {
				withContext(Dispatchers.IO) {
					for (id in ids) runCatching { api.libraryApi.deleteItem(java.util.UUID.fromString(id)) }.onFailure { Timber.w(it, "Delete recording") }
				}
				selected = emptySet(); busy = false; reload++
			}
		}
	}

	val t = HomeMediaTheme.current
	Column(Modifier.fillMaxSize().background(HomeMediaTheme.c(t.bg1))) {
		HomeMediaTopBar(RecordingsManagerFragment.SECTION)
		val d = data
		if (d == null) return@Column
		LazyColumn(Modifier.fillMaxSize().padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
			item(key = "title") {
				Text("Manage recordings", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
			}
			if (canManage && d.groups.isNotEmpty()) item(key = "delete") {
				val label = if (selected.isEmpty()) "Pick recordings below to delete them" else if (busy) "Deleting…" else "Delete ${selected.size} selected"
				ManagerRow(label, null, null, Modifier.focusRequester(first), highlight = selected.isNotEmpty()) { if (selected.isNotEmpty() && !busy) deleteSelected() }
			}
			item(key = "h-rec") { Header("Recordings") }
			if (d.groups.isEmpty()) item(key = "no-rec") { Note("No recordings yet.") }
			d.groups.forEach { group ->
				item(key = "g-" + group.name) {
					Text("${group.name}  ·  ${group.rows.size}  ${RecordingsLogic.size(group.sizeBytes)}", color = Color(0xCCFFFFFF), fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
				}
				items(group.rows, key = { "r-" + it.id }) { row ->
					val date = row.dateMs?.let { DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH) }.orEmpty()
					val mark = if (!canManage) null else if (row.id in selected) "Selected" else ""
					ManagerRow(row.title, listOf(date, RecordingsLogic.size(row.sizeBytes)).filter { it.isNotEmpty() }.joinToString("  ·  "), mark, Modifier, highlight = row.id in selected) {
						if (canManage) selected = RecordingsLogic.toggle(selected, row.id)
					}
				}
			}
			item(key = "h-timers") { Header("Scheduled") }
			if (d.timers.isEmpty()) item(key = "no-timers") { Note("Nothing scheduled.") }
			items(d.timers, key = { "t-" + it.id }) { timer ->
				val start = timer.startDate?.atZone(ZoneId.of("UTC"))?.toInstant()?.toEpochMilli()
				val date = start?.let { DateUtils.formatDateTime(context, it, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH) }.orEmpty()
				ManagerRow(timer.name.orEmpty(), listOfNotNull(date.takeIf { it.isNotEmpty() }, timer.channelName).joinToString("  ·  "), if (canManage) "Cancel" else null, Modifier) {
					val id = timer.id ?: return@ManagerRow
					if (canManage) confirm(context, "Cancel the recording of ${timer.name.orEmpty()}?", "Cancel recording") {
						scope.launch { withContext(Dispatchers.IO) { runCatching { api.liveTvApi.cancelTimer(id) } }; reload++ }
					}
				}
			}
			item(key = "h-series") { Header("Series recordings") }
			if (d.series.isEmpty()) item(key = "no-series") { Note("No series recordings.") }
			items(d.series, key = { "s-" + it.id }) { st ->
				val keep = st.keepUpTo?.takeIf { it > 0 }?.let { "Keeps $it" } ?: "Keeps all"
				val padding = RecordingsLogic.padding(st.prePaddingSeconds, st.postPaddingSeconds)
				ManagerRow(st.name.orEmpty(), listOfNotNull(st.channelName?.takeIf { st.recordAnyChannel != true }, if (st.recordAnyChannel == true) "Any channel" else null, keep, padding).joinToString("  ·  "), if (canManage) "Change" else null, Modifier) {
					val id = st.id ?: return@ManagerRow
					if (!canManage) return@ManagerRow
					seriesMenu(context, st) { change ->
						scope.launch {
							withContext(Dispatchers.IO) {
								runCatching {
									when (change) {
										null -> api.liveTvApi.cancelSeriesTimer(id)
										else -> api.liveTvApi.updateSeriesTimer(id, change)
									}
								}.onFailure { Timber.w(it, "Series recording change") }
							}
							reload++
						}
					}
				}
			}
		}
	}
	LaunchedEffect(data) { if (data != null) runCatching { first.requestFocus() } }
}

@Composable
private fun Header(text: String) =
	Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))

@Composable
private fun Note(text: String) = Text(text, color = Color(0xB3FFFFFF), fontSize = 15.sp)

@Composable
private fun ManagerRow(title: String, subtitle: String?, mark: String?, modifier: Modifier, highlight: Boolean = false, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(12.dp)
	Row(
		modifier.fillMaxWidth().clip(shape)
			.background(if (focused) Color(0x40FFFFFF) else if (highlight) Color(0x26FFFFFF) else Color(0x14FFFFFF))
			.border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 18.dp, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Column(Modifier.weight(1f)) {
			Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (!subtitle.isNullOrEmpty()) Text(subtitle, color = Color(0xB3FFFFFF), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		if (!mark.isNullOrEmpty()) Text(mark, color = Color.White, fontSize = 13.sp)
	}
}
