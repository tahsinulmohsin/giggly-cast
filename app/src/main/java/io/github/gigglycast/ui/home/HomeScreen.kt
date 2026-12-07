package io.github.gigglycast.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.gigglycast.R
import io.github.gigglycast.data.ReceiverSettings
import io.github.gigglycast.data.SettingsRepository
import io.github.gigglycast.service.ReceiverService
import io.github.gigglycast.service.ReceiverState
import io.github.gigglycast.service.ReceiverStatus
import io.github.gigglycast.ui.MirrorActivity
import io.github.gigglycast.ui.components.GigglyLockup
import io.github.gigglycast.ui.components.PrimaryPill
import io.github.gigglycast.ui.components.SecondaryPill
import io.github.gigglycast.ui.components.enterStagger
import io.github.gigglycast.ui.theme.Gg
import io.github.gigglycast.ui.theme.LocalReducedMotion
import io.github.gigglycast.ui.theme.Motion
import io.github.gigglycast.util.NetworkInfo
import io.github.gigglycast.util.OverlayPermission

/**
 * Home: one glance tells the couch whether the TV is ready, and what to do on the iPhone.
 *
 * Left: the status headline (the site's hero voice: white Poppins with the key word in red),
 * the one-line instruction, and the two actions. Right: the facts panel. The red arc in the
 * corner is the gigglygadgetsbd.com hero signature.
 */
@Composable
fun HomeScreen(
    settingsRepo: SettingsRepository,
    onOpenSettings: () -> Unit,
    focusSettingsFirst: Boolean,
) {
    val context = LocalContext.current
    val status by ReceiverState.status.collectAsStateWithLifecycle()
    val settings by settingsRepo.settings.collectAsStateWithLifecycle(initialValue = null)

    // Re-read on resume: the user may have granted the overlay permission or switched networks.
    var ip by remember { mutableStateOf(NetworkInfo.localIpv4(context)) }
    var overlayGranted by remember { mutableStateOf(OverlayPermission.isGranted(context)) }
    var showAdbHint by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ip = NetworkInfo.localIpv4(context)
        overlayGranted = OverlayPermission.isGranted(context)
        if (overlayGranted) showAdbHint = false
    }

    HomeContent(
        status = status,
        settings = settings,
        ip = ip,
        overlayGranted = overlayGranted,
        showAdbHint = showAdbHint,
        onToggleReceiver = { running ->
            if (running) ReceiverService.stop(context) else ReceiverService.start(context)
        },
        onOpenSettings = onOpenSettings,
        onFixOverlay = { showAdbHint = !OverlayPermission.openSettings(context) },
        focusSettingsFirst = focusSettingsFirst,
        onShowPicture = { MirrorActivity.launch(context) },
    )
}

/** Stateless home layout: everything it shows comes in as parameters (rendered by screenshot tests). */
@Composable
fun HomeContent(
    status: ReceiverStatus,
    settings: ReceiverSettings?,
    ip: String?,
    overlayGranted: Boolean,
    showAdbHint: Boolean,
    onToggleReceiver: (running: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onFixOverlay: () -> Unit,
    focusSettingsFirst: Boolean = false,
    onShowPicture: () -> Unit = {},
) {
    val primaryFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { (if (focusSettingsFirst) settingsFocus else primaryFocus).requestFocus() }
    }

    val running = status !is ReceiverStatus.Stopped && status !is ReceiverStatus.Error

    Box(
        Modifier
            .fillMaxSize()
            .background(Gg.Bg)
            .clipToBounds(),
    ) {
        SignatureArc(Modifier.align(Alignment.TopEnd))

        Column(
            Modifier
                .fillMaxSize()
                // TV overscan-safe area: 5% of 960x540 dp.
                .padding(horizontal = 48.dp, vertical = 28.dp),
        ) {
            GigglyLockup(Modifier.enterStagger(0))

            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    StatusHeadline(status, Modifier.enterStagger(1))
                    Spacer(Modifier.height(14.dp))
                    StatusLine(status, ip, Modifier.enterStagger(1))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        instruction(status, settings),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Gg.Text,
                        modifier = Modifier
                            .widthIn(max = 440.dp)
                            .enterStagger(2),
                    )
                    Spacer(Modifier.height(32.dp))
                    Row(
                        Modifier.enterStagger(3),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (status is ReceiverStatus.Mirroring) {
                            // Mid-session the picture is the point; stopping is the secondary action.
                            PrimaryPill(
                                text = stringResource(R.string.action_show_picture),
                                onClick = onShowPicture,
                                modifier = Modifier.focusRequester(primaryFocus),
                            )
                            SecondaryPill(
                                text = stringResource(R.string.action_stop),
                                onClick = { onToggleReceiver(true) },
                            )
                        } else {
                            PrimaryPill(
                                text = stringResource(if (running) R.string.action_stop else R.string.action_start),
                                onClick = { onToggleReceiver(running) },
                                modifier = Modifier.focusRequester(primaryFocus),
                            )
                        }
                        // Hidden mid-session: every setting restarts the engine, ending the mirror.
                        if (status !is ReceiverStatus.Mirroring) {
                            SecondaryPill(
                                text = stringResource(R.string.action_settings),
                                onClick = onOpenSettings,
                                modifier = Modifier.focusRequester(settingsFocus),
                            )
                        }
                    }
                }

                FactsPanel(
                    settings = settings,
                    ip = ip,
                    overlayGranted = overlayGranted,
                    showAdbHint = showAdbHint,
                    onFixOverlay = onFixOverlay,
                    modifier = Modifier
                        .width(360.dp)
                        .enterStagger(2),
                )
            }

            Text(
                stringResource(R.string.byline),
                style = MaterialTheme.typography.labelSmall,
                color = Gg.Muted,
                modifier = Modifier.enterStagger(4),
            )
        }
    }
}

// -------------------------------------------------------------------------------------------------
// Status
// -------------------------------------------------------------------------------------------------

private enum class StatusKey { Stopped, Idle, Mirroring, Error }

private fun ReceiverStatus.key() = when (this) {
    ReceiverStatus.Stopped -> StatusKey.Stopped
    ReceiverStatus.Starting, ReceiverStatus.Idle -> StatusKey.Idle
    is ReceiverStatus.Mirroring -> StatusKey.Mirroring
    is ReceiverStatus.Error -> StatusKey.Error
}

/**
 * The one authored motion moment on this screen: when the receiver changes state, the old
 * headline leaves quickly (120 ms fade) and the new one rises in on the brand ease (260 ms).
 * Exit is faster than enter so the change feels immediate.
 */
@Composable
private fun StatusHeadline(status: ReceiverStatus, modifier: Modifier = Modifier) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        targetState = status,
        contentKey = { it.key() },
        transitionSpec = {
            val enter = fadeIn(tween(Motion.Dur3, easing = Motion.Ease))
            val rise = if (reduced) enter else enter + slideInVertically(tween(Motion.Dur3, easing = Motion.Ease)) { it / 5 }
            rise togetherWith fadeOut(tween(Motion.Dur1))
        },
        modifier = modifier,
        label = "status-headline",
    ) { s ->
        val (lead, accent) = when (s) {
            ReceiverStatus.Stopped -> stringResource(R.string.head_stopped_lead) to stringResource(R.string.head_stopped_accent)
            ReceiverStatus.Starting, ReceiverStatus.Idle -> stringResource(R.string.head_idle_lead) to stringResource(R.string.head_idle_accent)
            is ReceiverStatus.Mirroring -> stringResource(R.string.head_mirroring_lead) to "${s.peerName}."
            is ReceiverStatus.Error -> stringResource(R.string.head_error_lead) to stringResource(R.string.head_error_accent)
        }
        Text(
            buildAnnotatedString {
                append(lead)
                append('\n')
                withStyle(SpanStyle(color = Gg.Red)) { append(accent) }
            },
            style = MaterialTheme.typography.displayMedium,
            color = Gg.Ink,
            maxLines = 2,
            // Long device names ("Tahsin's iPhone 16 Pro Max") end in an ellipsis, not a 3rd line.
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

/** Dot + plain-language state. The dot never carries meaning alone; the words do. */
@Composable
private fun StatusLine(status: ReceiverStatus, ip: String?, modifier: Modifier = Modifier) {
    val (color, label) = when (status) {
        ReceiverStatus.Stopped -> Gg.Muted to stringResource(R.string.status_stopped)
        ReceiverStatus.Starting -> Gg.Muted to stringResource(R.string.status_starting)
        ReceiverStatus.Idle -> Gg.GreenInk to
            if (ip != null) stringResource(R.string.status_idle_ip, ip) else stringResource(R.string.status_idle)
        is ReceiverStatus.Mirroring -> Gg.GreenInk to stringResource(R.string.status_mirroring)
        is ReceiverStatus.Error -> Gg.RedInk to stringResource(R.string.status_error)
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color = color, listening = status is ReceiverStatus.Idle)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, color = color)
    }
}

/**
 * While idle the dot sends out a slow ring, like a beacon: the receiver is listening.
 * Only the idle state pulses; with animations off it is a still dot.
 */
@Composable
private fun StatusDot(color: Color, listening: Boolean) {
    val pulse = listening && !LocalReducedMotion.current
    val t = if (pulse) {
        val transition = rememberInfiniteTransition(label = "beacon")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart),
            label = "beacon-t",
        ).value
    } else 0f
    // Laid out as a 12 dp dot so it lines up with the headline's left edge; the beacon ring
    // draws past those bounds.
    Canvas(Modifier.size(12.dp)) {
        val ringMax = 14.dp.toPx()
        val c = Offset(size.width / 2, size.height / 2)
        val dot = 6.dp.toPx()
        if (pulse) {
            // Ease the ring's growth with the brand curve so it decelerates as it fades.
            val e = Motion.Ease.transform(t)
            drawCircle(
                color = color.copy(alpha = 0.55f * (1f - e)),
                radius = dot + (ringMax - dot) * e,
                center = c,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
        drawCircle(color = color, radius = dot, center = c)
    }
}

@Composable
private fun instruction(status: ReceiverStatus, settings: ReceiverSettings?): String {
    val name = settings?.deviceName ?: "…"
    return when (status) {
        ReceiverStatus.Stopped -> stringResource(R.string.body_stopped)
        ReceiverStatus.Starting, ReceiverStatus.Idle -> stringResource(R.string.body_idle, name)
        is ReceiverStatus.Mirroring -> stringResource(R.string.body_mirroring)
        is ReceiverStatus.Error -> status.message
    }
}

// -------------------------------------------------------------------------------------------------
// Facts panel
// -------------------------------------------------------------------------------------------------

@Composable
private fun FactsPanel(
    settings: ReceiverSettings?,
    ip: String?,
    overlayGranted: Boolean,
    showAdbHint: Boolean,
    onFixOverlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Gg.RLg)
    Column(
        modifier
            .background(Gg.Card, shape)
            .border(1.dp, Gg.Line, shape)
            .padding(horizontal = 24.dp, vertical = 8.dp),
    ) {
        Fact(stringResource(R.string.label_name), settings?.deviceName ?: "…")
        Divider()
        Fact(stringResource(R.string.label_network), ip ?: stringResource(R.string.value_no_network))
        Divider()
        // Quality also lives in Settings; give its room to the computer command when that shows.
        if (!showAdbHint || overlayGranted) {
            Fact(stringResource(R.string.label_quality), settings?.videoCap?.label ?: "…")
            Divider()
        }
        // Auto-open: the one fact that can need action, so its fix sits on the same row.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Fact(
                    label = stringResource(R.string.label_overlay),
                    value = stringResource(if (overlayGranted) R.string.value_granted else R.string.value_not_granted),
                    valueColor = if (overlayGranted) Gg.GreenInk else Gg.RedInk,
                )
            }
            if (!overlayGranted) {
                SecondaryPill(stringResource(R.string.action_grant_overlay), onClick = onFixOverlay)
            }
        }
        if (!overlayGranted) {
            if (showAdbHint) {
                // Google TV hid the settings page: hand over the one-time computer command instead.
                Text(
                    stringResource(R.string.overlay_adb_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Gg.Text,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    OverlayPermission.adbGrantCommand(LocalContext.current),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = Gg.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Gg.Surface, RoundedCornerShape(Gg.RSm))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            } else {
                Text(
                    stringResource(R.string.overlay_explainer),
                    style = MaterialTheme.typography.bodySmall,
                    color = Gg.Muted,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun Fact(label: String, value: String, valueColor: Color = Gg.Ink) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Gg.Muted)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.titleMedium, color = valueColor, maxLines = 1)
    }
}

@Composable
private fun Divider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Gg.Line),
    )
}

/** The red quarter-ring from the gigglygadgetsbd.com hero, bleeding off the top-right corner. */
@Composable
private fun SignatureArc(modifier: Modifier = Modifier) {
    Canvas(modifier.size(260.dp)) {
        val stroke = 34.dp.toPx()
        drawCircle(
            color = Gg.Red,
            radius = size.width * 0.62f,
            center = Offset(size.width * 1.02f, -size.height * 0.06f),
            style = Stroke(width = stroke),
        )
    }
}
