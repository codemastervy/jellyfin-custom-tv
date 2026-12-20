package org.homemedia.tv.look

import android.app.ActivityManager
import android.content.Context
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

/** Rules for the media bar trailer preview. Pure; unit-tested. */
object TrailerPreviewRule {
	const val DELAY_MS = 4_000L
	fun shouldPlay(enabled: Boolean, focused: Boolean, localTrailers: Int, lowRam: Boolean) = enabled && focused && localTrailers > 0 && !lowRam
}

/**
 * Muted, looping preview of an item's local trailer over the media bar backdrop, after 4 s of focus. One player only,
 * released the moment focus leaves or the item changes. Never on low-RAM devices. Local trailers only (no YouTube).
 */
@OptIn(UnstableApi::class)
@Composable
fun TrailerPreview(item: BaseItemDto, focused: Boolean, modifier: Modifier = Modifier) {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val look = remember { EffectiveLook.current() }
	val lowRam = remember { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice }
	var url by remember(item.id) { mutableStateOf<String?>(null) }
	LaunchedEffect(item.id, focused) {
		url = null
		if (!TrailerPreviewRule.shouldPlay(look.trailerPreview, focused, item.localTrailerCount ?: 0, lowRam)) return@LaunchedEffect
		delay(TrailerPreviewRule.DELAY_MS)
		url = runCatching {
			withContext(Dispatchers.IO) {
				val trailer = api.userLibraryApi.getLocalTrailers(itemId = item.id).content.firstOrNull() ?: return@withContext null
				api.videosApi.getVideoStreamUrl(itemId = trailer.id, static = true)
			}
		}.getOrNull()
	}
	val src = url ?: return
	val player = remember(src) {
		ExoPlayer.Builder(context).build().apply {
			volume = 0f
			repeatMode = Player.REPEAT_MODE_ONE
			setMediaItem(MediaItem.fromUri(src))
			prepare()
			playWhenReady = true
		}
	}
	DisposableEffect(player) { onDispose { player.release() } }
	AndroidView(
		factory = { ctx ->
			PlayerView(ctx).apply {
				useController = false
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
				layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
				this.player = player
			}
		},
		modifier = modifier.fillMaxSize(),
	)
}
