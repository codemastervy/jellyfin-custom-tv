package org.homemedia.tv.home

import android.content.Context
import android.view.ViewGroup
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.unit.dp
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.homemedia.tv.livetv.ChannelGridFragment
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.toolbar.PillFace
import org.homemedia.tv.toolbar.PillItem
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.core.context.GlobalContext

/**
 * Home's "Live TV" row the way the web shows it: round icon pills for Programs, Guide, Channels, Recordings,
 * Schedule and Series (upstream has only grey "Live TV guide" / "Recorded TV" buttons).
 */
object HomeLiveTvButtons {
	const val PROGRAMS = 9001
	const val CHANNELS = 9002
	const val MANAGE = 9003

	/** All six, for every user, like the web (Schedule and Series only list recordings), plus Manage when it's on. */
	fun ids(manage: Boolean = false): List<Int> = listOfNotNull(
		PROGRAMS,
		LiveTvOption.LIVE_TV_GUIDE_OPTION_ID,
		CHANNELS,
		LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID,
		MANAGE.takeIf { manage },
		LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID,
		LiveTvOption.LIVE_TV_SERIES_OPTION_ID,
	)

	private fun button(context: Context, id: Int): GridButton = when (id) {
		PROGRAMS -> GridButton(id, context.getString(R.string.homemedia_live_programs), R.drawable.ic_tv)
		LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> GridButton(id, context.getString(R.string.homemedia_live_guide), R.drawable.ic_guide)
		CHANNELS -> GridButton(id, context.getString(R.string.homemedia_live_channels), R.drawable.ic_grid)
		LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> GridButton(id, context.getString(R.string.homemedia_live_recordings), R.drawable.ic_record)
		MANAGE -> GridButton(id, context.getString(R.string.homemedia_live_manage), R.drawable.ic_settings)
		LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> GridButton(id, context.getString(R.string.homemedia_live_schedule), R.drawable.ic_calendar)
		else -> GridButton(id, context.getString(R.string.homemedia_live_series), R.drawable.ic_record_series)
	}

	/** Upstream hook (ui/home/HomeFragmentLiveTVRow.kt): the pill adapter while the HomeMedia theme is active, else null. */
	fun adapterOrNull(context: Context): ArrayObjectAdapter? {
		if (HomeMediaTheme.active == null) return null
		return ArrayObjectAdapter(PillButtonPresenter()).apply {
			for (id in ids(org.homemedia.tv.livetv.RecordingsManagerFragment.on())) add(button(context, id))
		}
	}

	/** Upstream hook (ui/home/HomeRowsFragment.kt): handles our extra buttons; upstream handles the rest. */
	fun onClick(id: Int, context: Context, scope: CoroutineScope): Boolean {
		val koin = GlobalContext.getOrNull() ?: return false
		when (id) {
			CHANNELS -> koin.get<NavigationRepository>().navigate(ChannelGridFragment.all())
			MANAGE -> koin.get<NavigationRepository>().navigate(org.homemedia.tv.livetv.RecordingsManagerFragment.destination())
			PROGRAMS -> scope.launch {
				// the Live TV section opens on its programme rows, like the web's Programs tab
				koin.get<UserViewsRepository>().views.first()
					.firstOrNull { it.collectionType == CollectionType.LIVETV }
					?.let { ItemLauncherHelper.launchUserView(context, it) }
			}

			else -> return false
		}
		return true
	}
}

/** Draws a [GridButton] as a web-style pill; Leanback's row handles focus and clicks on the View. */
private class PillButtonPresenter : Presenter() {
	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true
			if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
			clipChildren = false
			addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
				override fun onViewAttachedToWindow(v: android.view.View) {
					val wrapper = v.parent as? androidx.leanback.widget.ShadowOverlayContainer
					wrapper?.clipToOutline = false
					wrapper?.clipChildren = false
				}

				override fun onViewDetachedFromWindow(v: android.view.View) = Unit
			})
		}
		return Holder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
		val holder = viewHolder as Holder
		holder.item.value = (item as? GridButton)?.let { PillItem(it.id.toString(), it.text, it.imageRes) }
		holder.focused.value = holder.view.isFocused
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		(viewHolder as Holder).item.value = null
	}

	private class Holder(view: ComposeView) : ViewHolder(view) {
		val item = MutableStateFlow<PillItem?>(null)
		val focused = MutableStateFlow(false)

		init {
			view.setContent {
				val i by item.collectAsState()
				val f by focused.collectAsState()
				i?.let { PillFace(it, focused = f, selected = false, modifier = Modifier.padding(vertical = 6.dp).widthIn(min = 112.dp)) }
			}
			view.onFocusChangeListener = android.view.View.OnFocusChangeListener { _, has -> focused.value = has }
		}
	}
}
