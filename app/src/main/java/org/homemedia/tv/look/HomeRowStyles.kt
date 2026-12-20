package org.homemedia.tv.look

import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ObjectAdapter
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.leanback.widget.SinglePresenterSelector
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import org.homemedia.tv.core.HomeMediaPreferences
import org.homemedia.tv.core.LayoutRepository
import org.homemedia.tv.livetv.HomeMediaListRow
import org.homemedia.tv.plugin.HomeMediaJson
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.constant.ImageType
import org.koin.core.context.GlobalContext

enum class RowStyle(val label: String) { Classic("Classic"), Modern("Modern"), Carousel("Carousel") }

/** Per-row card styles, keyed by the row title ("Continue watching", "Latest Movies"…). Pure parts unit-tested. */
object HomeRowStyles {
	private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

	fun decode(json: String): Map<String, String> = runCatching { HomeMediaJson.decodeFromString(mapSerializer, json) }.getOrDefault(emptyMap())
	fun encode(map: Map<String, String>): String = HomeMediaJson.encodeToString(mapSerializer, map)

	/** The style for a row: this TV's choice, else the dashboard default; Classic when row styles are off. */
	fun styleFor(title: String, choices: Map<String, String>, settings: LookSettings): RowStyle {
		if (!settings.rowStyles) return RowStyle.Classic
		val name = choices[title] ?: choices["*"] ?: settings.defaultRowStyle
		return RowStyle.entries.firstOrNull { it.name.equals(name, true) } ?: RowStyle.Classic
	}

	private val modern by lazy { CardPresenter(true, ImageType.THUMB, 130) }
	private val carousel by lazy { CardPresenter(true, ImageType.POSTER, 230) }

	fun presenter(style: RowStyle, classic: Presenter): Presenter = when (style) {
		RowStyle.Classic -> classic
		RowStyle.Modern -> modern
		RowStyle.Carousel -> carousel
	}

	/** Watch the Home rows and give every upstream item row its style (rows arrive asynchronously). */
	fun install(rows: MutableObjectAdapter<Row>, classic: Presenter) {
		val koin = runCatching { GlobalContext.get() }.getOrNull() ?: return
		val prefs = koin.get<HomeMediaPreferences>()
		val settings = koin.get<LayoutRepository>().cached().look
		val apply = {
			val choices = decode(prefs[HomeMediaPreferences.rowStyles])
			val seen = prefs[HomeMediaPreferences.rowStyleTitles].split('\n').filter { it.isNotBlank() }.toMutableList()
			for (i in 0 until rows.size()) {
				val row = rows.get(i) as? ListRow ?: continue
				if (row is HomeMediaListRow) continue
				val adapter = row.adapter as? ItemRowAdapter ?: continue
				val title = row.headerItem?.name ?: continue
				if (title !in seen) seen += title
				val p = presenter(styleFor(title, choices, settings), classic)
				if (adapter.presenterSelector?.getPresenter(null) !== p) adapter.presenterSelector = SinglePresenterSelector(p)
			}
			prefs[HomeMediaPreferences.rowStyleTitles] = seen.takeLast(30).joinToString("\n")
		}
		apply()
		rows.registerObserver(object : ObjectAdapter.DataObserver() {
			override fun onChanged() = apply()
			override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = apply()
		})
	}
}
