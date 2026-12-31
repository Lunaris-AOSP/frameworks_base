package com.android.systemui.qs.panels.ui.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer

/** Draws one composed node on both swipe pages. Draws normally when progress < 0. */
@Composable
internal fun Modifier.lunarisTwoPageSlide(
    progress: () -> Float,
    pageOffset: (progress: Float, qsPage: Boolean) -> Float,
): Modifier {
    val layer = rememberGraphicsLayer()
    return drawWithContent {
        val p = progress()
        if (p < 0f) {
            drawContent()
        } else {
            layer.record { this@drawWithContent.drawContent() }
            translate(left = pageOffset(p, false)) { drawLayer(layer) }
            translate(left = pageOffset(p, true)) { drawLayer(layer) }
        }
    }
}
