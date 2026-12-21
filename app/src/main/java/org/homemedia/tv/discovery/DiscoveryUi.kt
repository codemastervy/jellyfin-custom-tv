package org.homemedia.tv.discovery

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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.Text
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.UUID

/** A pill button in the Spotlight style (white when focused). */
@Composable
fun DiscoveryPill(
	label: String,
	modifier: Modifier = Modifier,
	background: Color = Color(0x33FFFFFF),
	content: Color = Color.White,
	enabled: Boolean = true,
	onClick: () -> Unit,
) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(50)
	Box(
		modifier.clip(shape).background(if (focused) Color.White else background)
			.border(1.dp, if (focused) Color.Transparent else Color(0x40FFFFFF), shape)
			.clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
			.focusable(interactionSource = interaction)
			.padding(horizontal = 20.dp, vertical = 10.dp),
	) { Text(label, color = if (focused) Color.Black else if (enabled) content else Color(0x99FFFFFF), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** Small text chips ("IMDb 7.8", "RT 91%"). No brand logos. */
@Composable
fun RatingChips(chips: List<String>, modifier: Modifier = Modifier) {
	if (chips.isEmpty()) return
	Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		chips.take(5).forEach { chip ->
			Box(
				Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x26FFFFFF))
					.border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(6.dp))
					.padding(horizontal = 8.dp, vertical = 3.dp),
			) { Text(chip, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
		}
	}
}

/** Ratings for a library item, loaded through the plugin. Shows nothing when ratings are off or unknown. */
@Composable
fun ItemRatingChips(itemId: UUID, modifier: Modifier = Modifier) {
	val discovery = koinInject<DiscoveryClient>()
	var chips by remember(itemId) { mutableStateOf<List<String>>(emptyList()) }
	LaunchedEffect(itemId) {
		chips = runCatching {
			discovery.refresh()
			discovery.ratings(itemId)
		}.onFailure { Timber.w(it, "Ratings") }.getOrDefault(emptyList())
	}
	RatingChips(chips, modifier)
}

/** "Rate" pill plus the rating dialog. Hidden when personal ratings are off. */
@Composable
fun RateButton(itemId: UUID) {
	val discovery = koinInject<DiscoveryClient>()
	val scope = rememberCoroutineScope()
	var enabled by remember { mutableStateOf(false) }
	var mine by remember(itemId) { mutableStateOf<MyRating?>(null) }
	var open by remember { mutableStateOf(false) }
	LaunchedEffect(itemId) {
		enabled = runCatching { discovery.refresh().personalRatings }.getOrDefault(false)
		if (enabled) mine = runCatching { discovery.myRating(itemId) }.getOrNull()
	}
	if (!enabled) return
	DiscoveryPill(DiscoveryLogic.myRatingLabel(mine)) { open = true }
	if (open) {
		RatingDialog(
			scale = discovery.scale,
			current = mine,
			onPick = { value ->
				open = false
				scope.launch { discovery.setMyRating(itemId, value)?.let { mine = it } }
			},
			onClear = {
				open = false
				scope.launch { if (discovery.clearMyRating(itemId)) mine = null }
			},
			onDismiss = { open = false },
		)
	}
}

@Composable
private fun RatingDialog(scale: RatingScale, current: MyRating?, onPick: (Double) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
	val first = remember { FocusRequester() }
	Dialog(onDismissRequest = onDismiss) {
		Column(
			Modifier.width(360.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xF2181818)).padding(20.dp),
			verticalArrangement = Arrangement.spacedBy(10.dp),
		) {
			Text("Your rating", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
			LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
				items(scale.choices) { v ->
					val selected = current != null && RatingScale.of(current.kind) == scale && current.value == v
					DiscoveryPill(
						(if (selected) "● " else "") + scale.label(v),
						modifier = Modifier.fillMaxWidth().let { if (v == scale.choices.first()) it.focusRequester(first) else it },
					) { onPick(v) }
				}
				if (current != null) item { DiscoveryPill("Remove my rating", Modifier.fillMaxWidth()) { onClear() } }
			}
		}
	}
	LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}
