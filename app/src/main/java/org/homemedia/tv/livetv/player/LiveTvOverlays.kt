package org.homemedia.tv.livetv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.homemedia.tv.livetv.LiveChannel
import org.homemedia.tv.livetv.RecentChannelsStore
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.ImageHelper
import org.koin.compose.koinInject
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("h:mm a")

@Composable
fun LiveTvOverlays(state: LiveTvOverlayState) {
	Box(Modifier.fillMaxSize()) {
		state.starting?.let { StartingScreen(it) }
		state.miniGuide?.let { MiniGuide(it, Modifier.align(Alignment.BottomCenter)) }
		state.number?.let { NumberBox(it, state.numberPreview, Modifier.align(Alignment.TopEnd)) }
	}
}

private fun glass() = Color(0xE6101418)

@Composable
private fun NumberBox(number: String, preview: LiveChannel?, modifier: Modifier) {
	val t = HomeMediaTheme.current
	Column(
		modifier = modifier
			.padding(top = 40.dp, end = 48.dp)
			.clip(RoundedCornerShape(t.cardRadius.toFloat().dp))
			.background(glass())
			.border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(t.cardRadius.toFloat().dp))
			.padding(horizontal = 28.dp, vertical = 16.dp),
		horizontalAlignment = Alignment.End,
	) {
		Text(number, fontSize = 56.sp, fontWeight = FontWeight.Bold, color = Color.White)
		if (preview != null) {
			Text(preview.name, fontSize = 16.sp, color = HomeMediaTheme.c(t.text2), maxLines = 1)
		}
	}
}

@Composable
private fun ChannelLogo(channel: LiveChannel, modifier: Modifier) {
	val imageHelper = koinInject<ImageHelper>()
	val url = if (channel.hasLogo) imageHelper.getPrimaryImageUrl(channel.item, width = 300) else null
	if (url != null) AsyncImage(model = url, contentDescription = channel.name, contentScale = ContentScale.Fit, modifier = modifier)
	else Box(modifier, contentAlignment = Alignment.Center) {
		Text(channel.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
private fun StartingScreen(s: StartingState) {
	val t = HomeMediaTheme.current
	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(Brush.verticalGradient(listOf(HomeMediaTheme.c(t.bg3), HomeMediaTheme.c(t.bg1)))),
		contentAlignment = Alignment.Center,
	) {
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
			s.channel?.let { ChannelLogo(it, Modifier.width(260.dp).height(120.dp)) }
			s.channel?.let { c ->
				Text(listOfNotNull(c.number, c.name).joinToString("  "), fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
				c.currentProgram?.name?.let { Text(it, fontSize = 18.sp, color = HomeMediaTheme.c(t.text2)) }
			}
			Spinner(s.elapsedSeconds)
			Text(
				stringResource(R.string.homemedia_starting_channel) + "  ${s.elapsedSeconds}s",
				fontSize = 16.sp,
				color = HomeMediaTheme.c(t.text3),
			)
		}
	}
}

/** Static (non-animated) progress dots that advance each second – no animation cost on slow TVs. */
@Composable
private fun Spinner(tick: Int) {
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		repeat(3) { i ->
			Box(
				Modifier
					.size(10.dp)
					.clip(RoundedCornerShape(50))
					.background(Color.White.copy(alpha = if (tick % 3 == i) 1f else 0.3f)),
			)
		}
	}
}

@Composable
private fun MiniGuide(g: MiniGuideState, modifier: Modifier) {
	val t = HomeMediaTheme.current
	val listState = rememberLazyListState()
	LaunchedEffect(g.selected) { listState.animateScrollToItem((g.selected - 2).coerceAtLeast(0)) }
	val selected = g.channels.getOrNull(g.selected)
	Column(
		modifier = modifier
			.fillMaxWidth()
			.background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0050A0F))))
			.padding(start = 48.dp, end = 48.dp, top = 60.dp, bottom = 32.dp),
	) {
		if (selected != null) {
			Text(
				listOfNotNull(selected.number, selected.name).joinToString("  "),
				fontSize = 26.sp,
				fontWeight = FontWeight.Bold,
				color = Color.White,
			)
			val now = selected.currentProgram
			Text(
				text = now?.let { p -> listOfNotNull(p.name, p.endDate?.let { "until " + it.format(timeFormat) }).joinToString("  ·  ") }
					?: stringResource(R.string.homemedia_no_program),
				fontSize = 18.sp,
				color = HomeMediaTheme.c(t.text),
				maxLines = 1,
			)
			g.upNext[RecentChannelsStore.key(selected.id.toString())]?.let { next ->
				Text(
					"Next: ${next.name.orEmpty()}" + (next.startDate?.let { "  ·  " + it.format(timeFormat) } ?: ""),
					fontSize = 15.sp,
					color = HomeMediaTheme.c(t.text2),
					maxLines = 1,
				)
			}
			Spacer(Modifier.height(14.dp))
		}
		LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
			itemsIndexed(g.channels, key = { _, c -> c.id }) { index, channel ->
				val focused = index == g.selected
				val playing = RecentChannelsStore.sameId(channel.id.toString(), g.currentId)
				val shape = RoundedCornerShape(t.cardRadius.toFloat().dp)
				Column(Modifier.width(180.dp)) {
					Box(
						Modifier
							.width(180.dp)
							.height(101.dp)
							.clip(shape)
							.background(HomeMediaTheme.c(t.color("cardBackground")))
							.border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.12f), shape),
					) {
						ChannelLogo(channel, Modifier.fillMaxSize().padding(16.dp))
						channel.number?.let {
							Text(
								it,
								fontSize = 11.sp,
								fontWeight = FontWeight.Bold,
								color = HomeMediaTheme.c(t.color("badgeText")),
								modifier = Modifier
									.align(Alignment.TopStart)
									.padding(6.dp)
									.clip(RoundedCornerShape(50))
									.background(HomeMediaTheme.c(t.color("badgeBackground")))
									.padding(horizontal = 6.dp, vertical = 1.dp),
							)
						}
						if (playing) Box(
							Modifier
								.align(Alignment.BottomStart)
								.fillMaxWidth()
								.height(3.dp)
								.background(HomeMediaTheme.c(t.color("progress"))),
						)
					}
					Text(
						channel.currentProgram?.name ?: channel.name,
						fontSize = 13.sp,
						color = if (focused) Color.White else HomeMediaTheme.c(t.text2),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.padding(top = 6.dp),
					)
				}
			}
		}
	}
}
