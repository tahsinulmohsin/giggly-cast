package io.github.gigglycast.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.gigglycast.ui.theme.LocalReducedMotion
import io.github.gigglycast.ui.theme.Motion
import kotlinx.coroutines.delay

/**
 * Screen-entry stagger: each block rises 12 dp and fades in, 50 ms after the previous one.
 * Runs once per composition entry and never blocks focus or input (it only touches the
 * graphics layer). With animations off it renders at rest.
 */
fun Modifier.enterStagger(index: Int): Modifier = composed {
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (reduced) 1f else 0f) }
    val rise = with(LocalDensity.current) { 12.dp.toPx() }
    LaunchedEffect(Unit) {
        if (!reduced) {
            delay(index * 50L)
            progress.animateTo(1f, tween(Motion.Dur3 + 60, easing = Motion.Ease))
        }
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * rise
    }
}
