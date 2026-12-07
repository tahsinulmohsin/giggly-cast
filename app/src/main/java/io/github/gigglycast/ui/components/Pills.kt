package io.github.gigglycast.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Glow
import androidx.tv.material3.Text
import io.github.gigglycast.ui.theme.Gg

/*
 * One focus language for every control on the TV: whatever has D-pad focus becomes a white pill
 * with ink text and grows 5%. It is the brightest thing on a dark screen, readable from the couch,
 * and needs no colour knowledge to find. Scale animation timing comes from tv-material's focus
 * transition, which already uses a short ease-out.
 */

private val Pill = RoundedCornerShape(percent = 50)
private val PillPadding = PaddingValues(horizontal = 30.dp, vertical = 13.dp)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun PrimaryPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = ButtonDefaults.shape(Pill),
        contentPadding = PillPadding,
        scale = ButtonDefaults.scale(focusedScale = 1.05f, pressedScale = 0.97f),
        glow = ButtonDefaults.glow(focusedGlow = Glow(elevationColor = Gg.Red.copy(alpha = 0.45f), elevation = 12.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Gg.Red,
            contentColor = androidx.compose.ui.graphics.Color.White,
            focusedContainerColor = Gg.Ink,
            focusedContentColor = Gg.InkOnLight,
            pressedContainerColor = Gg.Text,
            pressedContentColor = Gg.InkOnLight,
        ),
    ) { Text(text) }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SecondaryPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = ButtonDefaults.shape(Pill),
        contentPadding = PillPadding,
        scale = ButtonDefaults.scale(focusedScale = 1.05f, pressedScale = 0.97f),
        border = ButtonDefaults.border(
            border = Border(BorderStroke(2.dp, Gg.Line2), shape = Pill),
            focusedBorder = Border(BorderStroke(2.dp, Gg.Ink), shape = Pill),
        ),
        colors = ButtonDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = Gg.Ink,
            focusedContainerColor = Gg.Ink,
            focusedContentColor = Gg.InkOnLight,
            pressedContainerColor = Gg.Text,
            pressedContentColor = Gg.InkOnLight,
        ),
    ) { Text(text) }
}
