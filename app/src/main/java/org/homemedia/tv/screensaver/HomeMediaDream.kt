package org.homemedia.tv.screensaver

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.homemedia.tv.faststart.WarmManager
import org.homemedia.tv.theme.HomeMediaPageBackground
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.toolbar.Wordmark
import org.jellyfin.androidtv.ui.base.Text
import org.koin.compose.koinInject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Clock and date for the screensaver, always in New Zealand time. */
object NzClock {
	val zone: ZoneId = ZoneId.of("Pacific/Auckland")
	private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(zone)
	private val dateFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH).withZone(zone)

	fun time(now: Instant): String = timeFormat.format(now).lowercase(Locale.ENGLISH)
	fun date(now: Instant): String = dateFormat.format(now)
}

/** Screensaver without library backdrops: the static theme background and the wordmark (no animation). */
@Composable
fun HomeMediaDreamFallback() = Box(Modifier.fillMaxSize()) {
	HomeMediaPageBackground(HomeMediaTheme.current)
	Wordmark(Modifier.align(Alignment.Center).widthIn(max = 520.dp))
}

/**
 * Large clock + date (Pacific/Auckland) bottom-right, over backdrops or the fallback. While shown,
 * channel keep-warm is paused (condition C1).
 */
@Composable
fun HomeMediaDreamClock() {
	val warm = koinInject<WarmManager>()
	DisposableEffect(Unit) {
		warm.gate.screensaver = true
		onDispose { warm.gate.screensaver = false }
	}
	// "Show the clock" on the TV app dashboard page
	if (!koinInject<org.homemedia.tv.core.LayoutRepository>().effective.layout.screensaver.showClock) return
	var now by remember { mutableStateOf(Instant.now()) }
	LaunchedEffect(Unit) {
		while (true) {
			now = Instant.now()
			delay(1_000L - System.currentTimeMillis() % 1_000L)
		}
	}
	val shadow = Shadow(color = Color(0xAA000000), blurRadius = 12f)
	Box(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 48.dp)) {
		Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
			Text(
				NzClock.time(now),
				style = TextStyle(color = Color.White, fontSize = 84.sp, fontWeight = FontWeight.Light, shadow = shadow, textAlign = TextAlign.End),
			)
			Text(
				NzClock.date(now),
				style = TextStyle(color = Color(0xE6FFFFFF), fontSize = 26.sp, shadow = shadow, textAlign = TextAlign.End),
			)
		}
	}
}
