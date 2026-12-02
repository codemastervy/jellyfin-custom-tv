package org.homemedia.tv.livetv

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.ImageHelper
import org.koin.compose.koinInject
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.res.stringResource

/** Item in a HomeMedia channel row. */
sealed interface ChannelRowItem {
	data class Channel(val channel: LiveChannel) : ChannelRowItem
	data class SeeAll(val title: String, val count: Int) : ChannelRowItem
}

const val CHANNEL_CARD_WIDTH_DP = 176
const val CHANNEL_CARD_HEIGHT_DP = 99

/** 16:9 card: logo (or name), number badge, now playing, progress. Focus: scale + 2dp white ring + glow. */
@Composable
fun ChannelCardContent(item: ChannelRowItem?, focused: Boolean) {
	val tokens = HomeMediaTheme.current
	val radius = tokens.cardRadius.toFloat().dp
	val shape = RoundedCornerShape(radius)
	val accent = HomeMediaTheme.c(tokens.accent)
	val scale = if (focused) tokens.focusScale.toFloat() else 1f

	Column(modifier = Modifier.width(CHANNEL_CARD_WIDTH_DP.dp).padding(vertical = 6.dp)) {
		Box(
			modifier = Modifier
				.width(CHANNEL_CARD_WIDTH_DP.dp)
				.height(CHANNEL_CARD_HEIGHT_DP.dp)
				.scale(scale)
				.then(if (focused) Modifier.focusGlow(radius) else Modifier)
				.clip(shape)
				.background(HomeMediaTheme.c(tokens.color("cardBackground")))
				.border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.12f), shape),
		) {
			when (item) {
				is ChannelRowItem.Channel -> ChannelCardBody(item.channel, accent)
				is ChannelRowItem.SeeAll -> Text(
					text = stringResource(R.string.homemedia_see_all) + " (${item.count})",
					fontSize = 18.sp,
					fontWeight = FontWeight.SemiBold,
					color = Color.White,
					modifier = Modifier.align(Alignment.Center),
				)
				null -> Unit
			}
		}
		val program = (item as? ChannelRowItem.Channel)?.channel
		if (program != null) {
			Text(
				text = program.currentProgram?.name ?: stringResource(R.string.homemedia_no_program),
				fontSize = 14.sp,
				fontWeight = FontWeight.Medium,
				color = HomeMediaTheme.c(tokens.text),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(top = 8.dp, start = 2.dp),
			)
			Text(
				text = program.name,
				fontSize = 12.sp,
				color = HomeMediaTheme.c(tokens.text2),
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(start = 2.dp),
			)
		}
	}
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ChannelCardBody(channel: LiveChannel, accent: Color) {
	val imageHelper = koinInject<ImageHelper>()
	val logo = if (channel.hasLogo) imageHelper.getPrimaryImageUrl(channel.item, width = 360) else null
	if (logo != null) {
		AsyncImage(
			model = logo,
			contentDescription = channel.name,
			contentScale = ContentScale.Fit,
			modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp),
		)
	} else {
		Text(
			text = channel.name,
			fontSize = 20.sp,
			fontWeight = FontWeight.Bold,
			color = Color.White,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
		)
	}
	channel.number?.let { number ->
		Box(
			modifier = Modifier
				.align(Alignment.TopStart)
				.padding(8.dp)
				.clip(RoundedCornerShape(50))
				.background(HomeMediaTheme.c(HomeMediaTheme.current.color("badgeBackground")))
				.padding(horizontal = 8.dp, vertical = 2.dp),
		) {
			Text(text = number, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = HomeMediaTheme.c(HomeMediaTheme.current.color("badgeText")))
		}
	}
	if (channel.isFavorite) {
		Text("★", fontSize = 14.sp, color = accent, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
	}
	channel.progress()?.let { progress ->
		Box(
			modifier = Modifier
				.align(Alignment.BottomStart)
				.fillMaxWidth()
				.height(4.dp)
				.background(HomeMediaTheme.c(HomeMediaTheme.current.color("progressTrack"))),
		) {
			Box(
				modifier = Modifier
					.fillMaxHeight()
					.fillMaxWidth(progress)
					.background(HomeMediaTheme.c(HomeMediaTheme.current.color("progress"))),
			)
		}
	}
}

/** Soft glow without blur: a few widening, fading rounded outlines around the card. */
fun Modifier.focusGlow(radius: Dp, color: Color = Color.White): Modifier = drawBehind {
	val steps = 5
	for (i in 1..steps) {
		val spread = (i * 2).dp.toPx()
		drawRoundRect(
			color = color.copy(alpha = 0.16f * (1f - (i - 1f) / steps)),
			topLeft = Offset(-spread, -spread),
			size = Size(size.width + spread * 2, size.height + spread * 2),
			cornerRadius = CornerRadius(radius.toPx() + spread),
			style = Stroke(width = 2.dp.toPx()),
		)
	}
}

/** Leanback presenter that hosts [ChannelCardContent] in a ComposeView (same pattern as upstream CardPresenter). */
class ChannelCardPresenter(
	private val onLongPress: (ChannelRowItem) -> Unit,
) : Presenter() {
	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true
			// the card draws its own rounded focus ring: no grey square system focus highlight
			if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
			// the focused card grows and glows past its bounds: don't clip it here, in Leanback's item
			// wrapper (ShadowOverlayContainer clips to a small-radius outline) or in the row's grid
			clipChildren = false
			addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
				override fun onViewAttachedToWindow(v: android.view.View) {
					val wrapper = v.parent as? androidx.leanback.widget.ShadowOverlayContainer
					wrapper?.clipToOutline = false
					wrapper?.clipChildren = false
					((wrapper ?: v).parent as? ViewGroup)?.clipChildren = false
				}

				override fun onViewDetachedFromWindow(v: android.view.View) = Unit
			})
		}
		return Holder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
		(viewHolder as Holder).bind(item as? ChannelRowItem)
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		(viewHolder as Holder).bind(null)
	}

	private inner class Holder(view: ComposeView) : ViewHolder(view) {
		private val item = MutableStateFlow<ChannelRowItem?>(null)
		private val focused = MutableStateFlow(false)

		init {
			view.setContent {
				val current by item.collectAsState()
				val isFocused by focused.collectAsState()
				ChannelCardContent(current, isFocused)
			}
			view.onFocusChangeListener = android.view.View.OnFocusChangeListener { _, has ->
				focused.value = has
				val id = (item.value as? ChannelRowItem.Channel)?.channel?.id?.toString()
				val prefetcher = org.koin.core.context.GlobalContext.getOrNull()?.getOrNull<org.homemedia.tv.faststart.FocusPrefetcher>()
				if (id != null && prefetcher != null) {
					if (has) prefetcher.onFocus(id) else if (prefetcher.focusedId == id) prefetcher.onFocusLost()
				}
			}
			view.setOnLongClickListener {
				item.value?.let(onLongPress)
				item.value != null
			}
		}

		fun bind(value: ChannelRowItem?) {
			item.value = value
			focused.value = view.isFocused
		}
	}
}
