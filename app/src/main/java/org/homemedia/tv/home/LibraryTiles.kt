package org.homemedia.tv.home

import android.view.ViewGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.ui.platform.findViewTreeCompositionContext
import kotlinx.coroutines.flow.MutableStateFlow
import org.homemedia.tv.livetv.focusGlow
import org.homemedia.tv.theme.HomeMediaTheme
import org.homemedia.tv.theme.PageBackgroundDrawable
import org.homemedia.tv.theme.css.BackgroundLayer
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.sdk.model.api.CollectionType

/**
 * The web theme's "My Media" tiles: each library gets the gradient the web gives the card in the same position
 * (`.section0 .card:nth-child(N)`), the web's shine on top, and a large icon for its type.
 */
object LibraryTiles {
	/** Index into the theme's tile gradients for a row position; wraps like the web would repeat its rules. */
	fun gradientIndex(position: Int, count: Int): Int? = if (count <= 0 || position < 0) null else position % count

	fun icon(type: CollectionType?): Int = when (type) {
		CollectionType.LIVETV -> R.drawable.ic_tv_play
		CollectionType.MOVIES -> R.drawable.ic_clapperboard
		CollectionType.TVSHOWS -> R.drawable.ic_tv
		CollectionType.MUSIC -> R.drawable.ic_album
		CollectionType.HOMEVIDEOS, CollectionType.PHOTOS -> R.drawable.ic_photos
		else -> R.drawable.ic_folder
	}

	/**
	 * Upstream hook (ui/home/HomeFragmentViewsRow.kt): the tile presenter while the HomeMedia theme is active,
	 * else null (upstream cards). [positionOf] gives an item's position in the row.
	 */
	fun presenterOrNull(small: Boolean): LibraryTilePresenter? =
		if (HomeMediaTheme.active != null) LibraryTilePresenter(small) else null
}

class LibraryTilePresenter(private val small: Boolean) : Presenter() {
	var positionOf: (Any) -> Int = { -1 }

	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true
			if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
			// the focused tile grows and glows past its bounds (same as the channel cards)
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
		val holder = viewHolder as Holder
		val row = item as? BaseRowItem
		holder.state.value = row?.let { TileState(it.getCardName(holder.view.context).orEmpty(), it.baseItem?.collectionType, positionOf(it)) }
		holder.focused.value = holder.view.isFocused
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		(viewHolder as Holder).state.value = null
	}

	data class TileState(val name: String, val type: CollectionType?, val position: Int)

	private inner class Holder(view: ComposeView) : ViewHolder(view) {
		val state = MutableStateFlow<TileState?>(null)
		val focused = MutableStateFlow(false)

		init {
			view.setContent {
				val s by state.collectAsState()
				val f by focused.collectAsState()
				s?.let { LibraryTile(it, f, small) }
			}
			view.onFocusChangeListener = android.view.View.OnFocusChangeListener { _, has -> focused.value = has }
		}
	}
}

@Composable
private fun LibraryTile(state: LibraryTilePresenter.TileState, focused: Boolean, small: Boolean) {
	val tokens = HomeMediaTheme.current
	val width = if (small) 133.dp else 224.dp
	val height = if (small) 75.dp else 126.dp
	val radius = tokens.cardRadius.toFloat().dp
	val shape = RoundedCornerShape(radius)
	val tiles = tokens.libraryTiles
	val gradient = LibraryTiles.gradientIndex(state.position, tiles.size)?.let { tiles[it] }
	val layers: List<BackgroundLayer> = tokens.backgrounds["libraryTileShine"].orEmpty() + gradient.orEmpty()
	val fallback = HomeMediaTheme.c(tokens.color("cardBackground"))

	Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(width).padding(vertical = 6.dp)) {
		Box(
			contentAlignment = Alignment.Center,
			modifier = Modifier
				.width(width)
				.height(height)
				.scale(if (focused) tokens.focusScale.toFloat() else 1f)
				.then(if (focused) Modifier.focusGlow(radius) else Modifier.shadow(10.dp, shape))
				.clip(shape)
				.drawBehind {
					drawRect(fallback)
					// CSS paints the first background layer on top: draw in reverse
					for (layer in layers.asReversed()) {
						drawRect(ShaderBrush(PageBackgroundDrawable.shader(layer, size.width, size.height)))
					}
				}
				.border(if (focused) 2.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.18f), shape),
		) {
			Icon(
				ImageVector.vectorResource(LibraryTiles.icon(state.type)),
				contentDescription = null,
				tint = Color.White.copy(alpha = 0.92f),
				modifier = Modifier.size(if (small) 30.dp else 50.dp),
			)
		}
		Text(
			text = state.name,
			fontSize = if (small) 13.sp else 15.sp,
			fontWeight = FontWeight.Bold,
			color = HomeMediaTheme.c(tokens.title),
			textAlign = TextAlign.Center,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(top = 8.dp),
		)
	}
}
