package org.homemedia.tv.theme

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import org.homemedia.tv.theme.css.BackgroundLayer
import org.homemedia.tv.theme.css.GradientStop
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Static (never animated, never blurred) drawing of the web page background: bg-1 fill, the
 * page gradient layers, then the overlay layers at their CSS opacity.
 */
class PageBackgroundDrawable(private val tokens: ThemeTokens) : Drawable() {
	private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
	private var cache: List<Pair<Shader, Int>> = emptyList()

	override fun onBoundsChange(bounds: Rect) {
		super.onBoundsChange(bounds)
		val w = bounds.width().toFloat().coerceAtLeast(1f)
		val h = bounds.height().toFloat().coerceAtLeast(1f)
		val overlayAlpha = (tokens.overlayOpacity.coerceIn(0.0, 1.0) * 255).toInt()
		cache = tokens.pageBackground.asReversed().map { shader(it, w, h) to 255 } +
			tokens.pageOverlay.asReversed().map { shader(it, w, h) to overlayAlpha }
	}

	override fun draw(canvas: Canvas) {
		val b = bounds
		canvas.save()
		canvas.translate(b.left.toFloat(), b.top.toFloat())
		paint.shader = null
		paint.alpha = 255
		paint.color = tokens.bg1.toInt()
		canvas.drawRect(0f, 0f, b.width().toFloat(), b.height().toFloat(), paint)
		for ((shader, alpha) in cache) {
			paint.shader = shader
			paint.alpha = alpha
			canvas.drawRect(0f, 0f, b.width().toFloat(), b.height().toFloat(), paint)
		}
		canvas.restore()
	}

	override fun setAlpha(alpha: Int) = Unit
	override fun setColorFilter(colorFilter: ColorFilter?) = Unit

	@Deprecated("Deprecated in Java")
	override fun getOpacity(): Int = PixelFormat.OPAQUE

	companion object {
		fun shader(layer: BackgroundLayer, w: Float, h: Float): Shader = when (layer) {
			is BackgroundLayer.Solid -> LinearGradient(0f, 0f, 0f, h, layer.color.value.toInt(), layer.color.value.toInt(), Shader.TileMode.CLAMP)
			is BackgroundLayer.Linear -> {
				// CSS angle: 0deg = to top, clockwise. Gradient line length per CSS spec.
				val rad = Math.toRadians(layer.angle)
				val dx = sin(rad).toFloat()
				val dy = -cos(rad).toFloat()
				val len = abs(w * dx) + abs(h * dy)
				val cx = w / 2
				val cy = h / 2
				val (colors, positions) = stopArrays(layer.stops)
				LinearGradient(cx - dx * len / 2, cy - dy * len / 2, cx + dx * len / 2, cy + dy * len / 2, colors, positions, Shader.TileMode.CLAMP)
			}
			is BackgroundLayer.Radial -> {
				val cx = (layer.cx * w).toFloat()
				val cy = (layer.cy * h).toFloat()
				val rx = (layer.rx * w).toFloat().coerceAtLeast(1f)
				val ry = (layer.ry * h).toFloat().coerceAtLeast(1f)
				val (colors, positions) = stopArrays(layer.stops)
				RadialGradient(cx, cy, rx, colors, positions, Shader.TileMode.CLAMP).apply {
					setLocalMatrix(Matrix().apply { setScale(1f, ry / rx, cx, cy) })
				}
			}
		}

		/** CSS stop positions; missing positions are spread evenly between known ones. */
		fun stopArrays(stops: List<GradientStop>): Pair<IntArray, FloatArray> {
			val list = if (stops.size == 1) listOf(stops[0], stops[0]) else stops
			val pos = DoubleArray(list.size) { list[it].position ?: Double.NaN }
			if (pos.first().isNaN()) pos[0] = 0.0
			if (pos.last().isNaN()) pos[pos.size - 1] = 1.0
			var i = 0
			while (i < pos.size) {
				if (pos[i].isNaN()) {
					val start = i - 1
					var end = i
					while (pos[end].isNaN()) end++
					for (k in i until end) pos[k] = pos[start] + (pos[end] - pos[start]) * (k - start) / (end - start)
					i = end
				}
				i++
			}
			for (k in 1 until pos.size) if (pos[k] < pos[k - 1]) pos[k] = pos[k - 1]
			return IntArray(list.size) { list[it].color.value.toInt() } to FloatArray(list.size) { pos[it].toFloat().coerceIn(0f, 1f) }
		}
	}
}

/** View-side drawables matching the web theme (pills, focus ring, glass buttons). */
object ThemeDrawables {
	fun dp(px: Double, density: Float) = (px * density).toFloat()

	/** Card focus: 2dp white ring + translucent fill, rounded to the card radius. */
	fun focusRing(t: ThemeTokens, density: Float, radius: Double = t.cardRadius): Drawable = GradientDrawable().apply {
		cornerRadius = dp(radius, density)
		setStroke((t.ringWidth * density).toInt().coerceAtLeast(1), t.ringColor.toInt())
		setColor(0)
	}

	fun rounded(color: Long, radius: Float, strokeColor: Long? = null, strokePx: Int = 0): GradientDrawable = GradientDrawable().apply {
		cornerRadius = radius
		setColor(color.toInt())
		if (strokeColor != null && strokePx > 0) setStroke(strokePx, strokeColor.toInt())
	}

	/** Glass pill: translucent with a thin light border; focused = solid accent. */
	fun pill(t: ThemeTokens, density: Float): StateListDrawable = StateListDrawable().apply {
		val r = 999f * density
		val border = (1 * density).toInt().coerceAtLeast(1)
		addState(intArrayOf(android.R.attr.state_focused), rounded(t.color("pillFocusedBackground"), r))
		addState(intArrayOf(android.R.attr.state_selected), rounded(t.color("pillSelectedBackground"), r, t.color("pillBorder"), border))
		addState(intArrayOf(), rounded(t.color("pillBackground"), r, t.color("pillBorder"), border))
	}
}
