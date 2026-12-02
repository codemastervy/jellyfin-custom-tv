package org.homemedia.tv.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/** Compose wrapper around [PageBackgroundDrawable] (static, no animation, no blur). */
@Composable
fun HomeMediaPageBackground(tokens: ThemeTokens, modifier: Modifier = Modifier.fillMaxSize()) {
	val drawable = remember(tokens) { PageBackgroundDrawable(tokens) }
	Canvas(modifier) {
		drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
		drawIntoCanvas { drawable.draw(it.nativeCanvas) }
	}
}
