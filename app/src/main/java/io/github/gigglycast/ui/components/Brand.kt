package io.github.gigglycast.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gigglycast.ui.theme.Gg
import io.github.gigglycast.ui.theme.Poppins

/**
 * The Giggly mark: a heavy red ring standing on a red bar, drawn from the gigglygadgetsbd.com
 * logo's proportions (ring ≈ 1.0 w, stroke ≈ 0.2 w, bar ≈ 0.2 h below a small gap).
 */
@Composable
fun GigglyMark(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(width = size, height = size * 1.28f)) {
        val w = this.size.width
        val stroke = w * 0.2f
        val r = (w - stroke) / 2f
        drawCircle(
            color = Gg.Red,
            radius = r,
            center = Offset(w / 2f, w / 2f),
            style = Stroke(width = stroke),
        )
        val barTop = w + w * 0.08f
        drawRoundRect(
            color = Gg.Red,
            topLeft = Offset(0f, barTop),
            size = Size(w, this.size.height - barTop),
            cornerRadius = CornerRadius(w * 0.02f),
        )
    }
}

/** Mark + stacked heavy wordmark, as on the site header, with "CAST" in place of "GADGETS". */
@Composable
fun GigglyLockup(modifier: Modifier = Modifier, markSize: Dp = 34.dp) {
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = "Giggly Cast" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GigglyMark(markSize)
        Column(verticalArrangement = Arrangement.spacedBy((-6).dp)) {
            val style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = Poppins, // a logo never changes typeface with the locale
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                lineHeight = 22.sp,
                letterSpacing = (-0.01).em,
            )
            Text("GIGGLY", style = style, color = Gg.Ink)
            Text("CAST", style = style, color = Gg.Ink)
        }
    }
}
