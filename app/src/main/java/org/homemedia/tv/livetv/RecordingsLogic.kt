package org.homemedia.tv.livetv

import java.util.Locale

/** One recording as the manager lists it. */
data class RecordingRow(val id: String, val series: String, val title: String, val dateMs: Long?, val sizeBytes: Long?)

/** Recordings of one series (or one film), newest first. */
data class RecordingGroup(val name: String, val rows: List<RecordingRow>) {
	val sizeBytes: Long get() = rows.sumOf { it.sizeBytes ?: 0L }
}

/** Pure helpers for the recordings manager, so they're tested. */
object RecordingsLogic {
	/** Groups by series name (case-insensitive), groups A to Z, recordings newest first. */
	fun group(rows: List<RecordingRow>): List<RecordingGroup> = rows
		.groupBy { it.series.trim().lowercase(Locale.ROOT) }
		.map { (_, list) -> RecordingGroup(list.first().series.trim(), list.sortedWith(compareByDescending<RecordingRow> { it.dateMs ?: Long.MIN_VALUE }.thenBy { it.title })) }
		.sortedBy { it.name.lowercase(Locale.ROOT) }

	/** "1.4 GB", "820 MB", or "" when unknown. */
	fun size(bytes: Long?): String {
		if (bytes == null || bytes <= 0) return ""
		val mb = bytes / (1024.0 * 1024.0)
		return if (mb >= 1024) String.format(Locale.ROOT, "%.1f GB", mb / 1024) else String.format(Locale.ROOT, "%.0f MB", mb)
	}

	/** Toggles one id in a selection. */
	fun toggle(selected: Set<String>, id: String): Set<String> = if (id in selected) selected - id else selected + id
}
