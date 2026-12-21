package org.homemedia.tv.discovery

import android.os.Bundle
import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.toolbar.HomeMediaTopBar
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.koin.compose.koinInject
import java.time.LocalDate
import java.time.ZoneId

/** Upcoming Radarr and Sonarr releases, grouped by day. Titles already in the library open their details. */
class CalendarFragment : Fragment() {
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply { setContent { CalendarScreen() } }

	companion object {
		const val SECTION = "calendar"
		fun destination() = fragmentDestination<CalendarFragment>()
	}
}

@Composable
private fun CalendarScreen() {
	val discovery = koinInject<DiscoveryClient>()
	val navigation = koinInject<NavigationRepository>()
	val context = LocalContext.current
	var days by remember { mutableStateOf<List<DiscoveryLogic.Day>?>(null) }
	val zone = remember { ZoneId.systemDefault() }
	val use24h = remember { DateFormat.is24HourFormat(context) }
	val first = remember { FocusRequester() }
	LaunchedEffect(Unit) {
		discovery.refresh()
		days = runCatching { DiscoveryLogic.groupByDay(discovery.calendar(), zone, LocalDate.now(zone)) }.getOrDefault(emptyList())
	}
	val t = HomeMediaTheme.current
	Column(Modifier.fillMaxSize().background(HomeMediaTheme.c(t.bg1))) {
		HomeMediaTopBar(CalendarFragment.SECTION)
		val list = days
		when {
			list == null -> Unit
			list.isEmpty() -> Text("Nothing coming up in Radarr or Sonarr.", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(48.dp))
			else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
				val firstEntry = list.first().entries.first()
				list.forEach { day ->
					item(key = "h" + day.date) {
						Text(day.label, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
					}
					items(day.entries, key = { e -> day.date.toString() + e.kind + e.title + e.subtitle + e.at }) { e ->
						val m = if (e === firstEntry) Modifier.focusRequester(first) else Modifier
						CalendarRow(e, DiscoveryLogic.timeLabel(e, zone, use24h), m) {
							DiscoveryLogic.uuid(e.itemId)?.let { navigation.navigate(Destinations.itemDetails(it)) }
						}
					}
				}
			}
		}
	}
	LaunchedEffect(days) { if (!days.isNullOrEmpty()) runCatching { first.requestFocus() } }
}

@Composable
private fun CalendarRow(e: CalendarEntry, time: String?, modifier: Modifier, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(12.dp)
	Row(
		modifier.fillMaxWidth().clip(shape)
			.background(if (focused) Color(0x40FFFFFF) else Color(0x14FFFFFF))
			.border(if (focused) 2.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 18.dp, vertical = 10.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Text(time ?: if (e.kind == "movie") "Movie" else "", color = Color(0xCCFFFFFF), fontSize = 14.sp, modifier = Modifier.width(80.dp))
		Column(Modifier.weight(1f)) {
			Text(e.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Text(e.subtitle, color = Color(0xB3FFFFFF), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
		val badge = when {
			e.hasFile -> "Downloaded"
			e.itemId != null -> "In library"
			else -> null
		}
		if (badge != null) {
			Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).padding(horizontal = 10.dp, vertical = 3.dp)) {
				Text(badge, color = Color.White, fontSize = 12.sp)
			}
		}
	}
}
