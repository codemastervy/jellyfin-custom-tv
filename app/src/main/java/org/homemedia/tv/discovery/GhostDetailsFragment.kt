package org.homemedia.tv.discovery

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.fragmentDestination
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.compose.koinInject

/**
 * Details of a chart title that isn't in the library: overview, ratings and, when allowed, "Add to Radarr/Sonarr"
 * (only puts it on the list; searching stays off) or a Seerr request.
 */
class GhostDetailsFragment : Fragment() {
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ComposeView(requireContext()).apply {
			val kind = requireArguments().getString(ARG_KIND) ?: "movie"
			val tmdbId = requireArguments().getString(ARG_TMDB).orEmpty()
			setContent { GhostScreen(kind, tmdbId) }
		}

	companion object {
		private const val ARG_KIND = "kind"
		private const val ARG_TMDB = "tmdbId"
		fun destination(kind: String, tmdbId: String) = fragmentDestination<GhostDetailsFragment> {
			putAll(bundleOf(ARG_KIND to kind, ARG_TMDB to tmdbId))
		}
	}
}

@Composable
private fun GhostScreen(kind: String, tmdbId: String) {
	val discovery = koinInject<DiscoveryClient>()
	val api = koinInject<ApiClient>()
	val scope = rememberCoroutineScope()
	var details by remember { mutableStateOf<GhostDetails?>(null) }
	var failed by remember { mutableStateOf(false) }
	var message by remember { mutableStateOf<String?>(null) }
	var busy by remember { mutableStateOf(false) }
	val focus = remember { FocusRequester() }
	LaunchedEffect(kind, tmdbId) {
		discovery.refresh()
		details = runCatching { discovery.title(kind, tmdbId) }.getOrNull()
		failed = details == null
	}
	val t = HomeMediaTheme.current
	Box(Modifier.fillMaxSize().background(Color.Black)) {
		val d = details
		if (d == null) {
			if (failed) Text("This title couldn't be loaded.", color = Color.White, fontSize = 18.sp, modifier = Modifier.align(Alignment.Center))
			return@Box
		}
		AsyncImage(model = DiscoveryLogic.imageUrl(api.baseUrl, d.title.backdropUrl), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
		Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF2000000), 0.6f to Color(0x99000000), 1f to Color(0x33000000))))
		Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
			AsyncImage(
				model = DiscoveryLogic.imageUrl(api.baseUrl, d.title.posterUrl), contentDescription = null, contentScale = ContentScale.Crop,
				modifier = Modifier.fillMaxHeight(0.75f).aspectRatio(2f / 3f).clip(RoundedCornerShape(t.cardRadius.dp)).align(Alignment.CenterVertically),
			)
			Column(Modifier.widthIn(max = 640.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
				Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF)).padding(horizontal = 12.dp, vertical = 4.dp)) {
					Text("Not in your library", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
				}
				Text(d.title.title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
				val meta = listOfNotNull(d.title.year?.toString(), if (d.title.kind == "show") "Series" else "Movie").joinToString(" · ")
				Text(meta, color = HomeMediaTheme.c(t.text2), fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
				RatingChips(d.chips, Modifier.padding(top = 8.dp))
				d.title.overview?.let { Text(it, color = HomeMediaTheme.c(t.text), fontSize = 15.sp, maxLines = 7, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp)) }
				Spacer(Modifier.height(18.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					val seerr = d.seerr
					if (d.canAdd) {
						val target = if (kind == "show") "Sonarr" else "Radarr"
						DiscoveryPill("+  Add to $target", Modifier.focusRequester(focus), enabled = !busy) {
							busy = true
							scope.launch {
								message = discovery.addToArr(kind, tmdbId).message
								busy = false
							}
						}
					}
					if (seerr != null) {
						val m = if (d.canAdd) Modifier else Modifier.focusRequester(focus)
						if (seerr.canRequest) {
							DiscoveryPill("Request", m, enabled = !busy) {
								busy = true
								scope.launch {
									val result = discovery.requestInSeerr(kind, tmdbId)
									message = result.message
									if (result.ok) details = d.copy(seerr = SeerrStatus("requested", false))
									busy = false
								}
							}
						} else {
							DiscoveryPill(seerrLabel(seerr.status), m) {}
						}
					}
				}
				message?.let { Text(it, color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(top = 14.dp)) }
				if (d.canAdd) Text("Adding only puts the title on the list. Nothing is searched or downloaded from here.", color = HomeMediaTheme.c(t.text2), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
			}
		}
	}
	LaunchedEffect(details) { if (details != null) runCatching { focus.requestFocus() } }
}

private fun seerrLabel(status: String) = when (status) {
	"pending" -> "Requested, waiting for approval"
	"processing" -> "Requested, on its way"
	"available" -> "Available"
	"requested" -> "Requested"
	else -> "Not requestable"
}
