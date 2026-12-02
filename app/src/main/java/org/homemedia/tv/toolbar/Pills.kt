package org.homemedia.tv.toolbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.homemedia.tv.theme.HomeMediaTheme
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text

data class PillItem(val key: String, val label: String, val icon: Int? = null)

/**
 * Glass pill: translucent fill + 1dp light border; focused = solid accent with dark text and a slight
 * scale; selected (current section) keeps a brighter fill.
 */
@Composable
fun Pill(
	item: PillItem,
	selected: Boolean,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val interaction = remember { MutableInteractionSource() }
	val focused by interaction.collectIsFocusedAsState()
	PillFace(
		item,
		focused = focused,
		selected = selected,
		modifier = modifier
			.clickable(interactionSource = interaction, indication = null, onClick = onClick)
			.focusable(interactionSource = interaction),
	)
}

/** How a pill looks; focus and clicks are handled by the caller (Compose focus, or a Leanback row's View). */
@Composable
fun PillFace(item: PillItem, focused: Boolean, selected: Boolean, modifier: Modifier = Modifier) {
	val t = HomeMediaTheme.current
	val shape = RoundedCornerShape(50)
	val background = when {
		focused -> HomeMediaTheme.c(t.color("pillFocusedBackground"))
		selected -> HomeMediaTheme.c(t.color("pillSelectedBackground"))
		else -> HomeMediaTheme.c(t.color("pillBackground"))
	}
	val content = if (focused) HomeMediaTheme.c(t.color("pillFocusedText")) else HomeMediaTheme.c(t.text)
	Box(
		modifier = Modifier
			.scale(if (focused) 1.04f else 1f)
			.then(modifier)
			.clip(shape)
			.background(background)
			.border(1.dp, if (focused) Color.Transparent else HomeMediaTheme.c(t.color("pillBorder")), shape)
			.padding(horizontal = if (item.icon != null) 18.dp else 14.dp, vertical = if (item.icon != null) 8.dp else 7.dp),
		contentAlignment = Alignment.Center,
	) {
		if (item.icon != null) {
			Column(horizontalAlignment = Alignment.CenterHorizontally) {
				Icon(ImageVector.vectorResource(item.icon), contentDescription = null, tint = content, modifier = Modifier.size(22.dp))
				Text(item.label, color = content, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
			}
		} else {
			Text(item.label, color = content, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
		}
	}
}

/**
 * Horizontal pill row: left/right moves along, focus is restored to the last pill on re-entry, and the
 * first time it is entered focus goes to the selected pill (or the first one).
 */
@Composable
fun PillRow(
	items: List<PillItem>,
	selectedKey: String?,
	onClick: (PillItem) -> Unit,
	modifier: Modifier = Modifier,
	contentPadding: PaddingValues = PaddingValues(0.dp),
) {
	val entry = remember { FocusRequester() }
	val entryKey = items.firstOrNull { it.key == selectedKey }?.key ?: items.firstOrNull()?.key
	LazyRow(
		modifier = modifier.focusRestorer(entry),
		horizontalArrangement = Arrangement.spacedBy(8.dp),
		contentPadding = contentPadding,
		verticalAlignment = Alignment.CenterVertically,
	) {
		items(items, key = { it.key }) { item ->
			Pill(
				item,
				selected = item.key == selectedKey,
				onClick = { onClick(item) },
				modifier = if (item.key == entryKey) Modifier.focusRequester(entry) else Modifier,
			)
		}
	}
}

@Composable
fun PillRowStatic(items: List<PillItem>, selectedKey: String?, onClick: (PillItem) -> Unit, modifier: Modifier = Modifier) {
	Row(modifier = modifier.focusRestorer(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
		for (item in items) Pill(item, selected = item.key == selectedKey, onClick = { onClick(item) })
	}
}
