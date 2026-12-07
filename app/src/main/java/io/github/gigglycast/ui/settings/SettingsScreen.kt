package io.github.gigglycast.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ListItem
import androidx.tv.material3.ListItemDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.RadioButton
import androidx.tv.material3.RadioButtonDefaults
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import io.github.gigglycast.BuildConfig
import io.github.gigglycast.R
import io.github.gigglycast.data.ReceiverSettings
import io.github.gigglycast.data.SettingsRepository
import io.github.gigglycast.data.VideoCap
import io.github.gigglycast.nativebridge.NativeBridge
import io.github.gigglycast.ui.components.GigglyMark
import io.github.gigglycast.ui.components.enterStagger
import io.github.gigglycast.ui.theme.Gg
import kotlinx.coroutines.launch

/**
 * Settings, as one focusable list. Every row follows the home screen's focus language: the
 * focused row turns into a white tile with ink text. Text values (name, passcode) are edited
 * in place: OK on the row swaps it for a field and opens the TV keyboard; Done saves.
 */
@Composable
fun SettingsScreen(settingsRepo: SettingsRepository) {
    val settings by settingsRepo.settings.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val s = settings ?: return
    val engine = remember { NativeBridge.load().fold({ it }, { "—" }) }
    SettingsContent(
        s = s,
        engine = engine,
        onName = { scope.launch { settingsRepo.setDeviceName(it) } },
        onStartOnBoot = { scope.launch { settingsRepo.setStartOnBoot(it) } },
        onPasscode = { scope.launch { settingsRepo.setPasscode(it) } },
        onVideoCap = { scope.launch { settingsRepo.setVideoCap(it) } },
    )
}

/** Stateless settings layout (rendered by screenshot tests). */
@Composable
fun SettingsContent(
    s: ReceiverSettings,
    engine: String,
    onName: (String) -> Unit,
    onStartOnBoot: (Boolean) -> Unit,
    onPasscode: (String) -> Unit,
    onVideoCap: (VideoCap) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf<EditTarget?>(null) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstFocus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Gg.Bg),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(64.dp),
        ) {
            // Left rail: where you are.
            Column(Modifier.width(240.dp).enterStagger(0)) {
                GigglyMark(30.dp)
                Spacer(Modifier.height(28.dp))
                Text(
                    stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.displaySmall,
                    color = Gg.Ink,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.settings_apply_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Gg.Muted,
                )
            }

            // Right: the list.
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .enterStagger(1),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Section(stringResource(R.string.section_receiver))

                if (editing == EditTarget.Name) {
                    InlineField(
                        label = stringResource(R.string.label_name),
                        initial = s.deviceName,
                        keyboardType = KeyboardType.Text,
                        secret = false,
                        onDone = { value ->
                            onName(value)
                            editing = null
                        },
                    )
                } else {
                    SettingRow(
                        headline = stringResource(R.string.label_name),
                        supporting = s.deviceName,
                        onClick = { editing = EditTarget.Name },
                        modifier = Modifier.focusRequester(firstFocus),
                    )
                }

                SettingRow(
                    headline = stringResource(R.string.label_start_on_boot),
                    supporting = stringResource(R.string.start_on_boot_desc),
                    onClick = { onStartOnBoot(!s.startOnBoot) },
                    trailing = {
                        Switch(
                            checked = s.startOnBoot,
                            onCheckedChange = null,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                                checkedTrackColor = Gg.Red,
                                uncheckedThumbColor = Gg.Muted,
                                uncheckedTrackColor = Gg.Surface2,
                                uncheckedBorderColor = Gg.Line2,
                            ),
                        )
                    },
                )

                if (editing == EditTarget.Passcode) {
                    InlineField(
                        label = stringResource(R.string.label_passcode),
                        initial = s.passcode,
                        keyboardType = KeyboardType.NumberPassword,
                        secret = true,
                        onDone = { value ->
                            onPasscode(value)
                            editing = null
                        },
                    )
                } else {
                    SettingRow(
                        headline = stringResource(R.string.label_passcode),
                        supporting = if (s.passcode.isEmpty()) {
                            stringResource(R.string.passcode_off)
                        } else {
                            stringResource(R.string.passcode_on, s.passcode.length)
                        },
                        onClick = { editing = EditTarget.Passcode },
                    )
                }

                Section(stringResource(R.string.section_video))
                VideoCap.entries.forEach { cap ->
                    SettingRow(
                        headline = cap.label,
                        supporting = stringResource(
                            if (cap == VideoCap.P1080_60) R.string.cap_1080_desc else R.string.cap_720_desc,
                        ),
                        onClick = { onVideoCap(cap) },
                        leading = {
                            RadioButton(
                                selected = s.videoCap == cap,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = Gg.Red,
                                    unselectedColor = Gg.Line2,
                                ),
                            )
                        },
                    )
                }

                Section(stringResource(R.string.section_about))
                SettingRow(
                    headline = stringResource(R.string.app_name),
                    supporting = stringResource(R.string.about_version, BuildConfig.VERSION_NAME, engine),
                    onClick = {},
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.byline),
                    style = MaterialTheme.typography.labelSmall,
                    color = Gg.Muted,
                    modifier = Modifier.padding(start = 16.dp, bottom = 24.dp),
                )
            }
        }
    }
}

private enum class EditTarget { Name, Passcode }

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = Gg.RedInk,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun SettingRow(
    headline: String,
    supporting: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(Gg.R)
    ListItem(
        selected = false,
        onClick = onClick,
        modifier = modifier,
        headlineContent = { Text(headline, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(supporting, style = MaterialTheme.typography.bodySmall, maxLines = 2) },
        leadingContent = leading?.let { l -> { l() } },
        trailingContent = trailing?.let { t -> { t() } },
        shape = ListItemDefaults.shape(shape),
        scale = ListItemDefaults.scale(focusedScale = 1.02f),
        colors = ListItemDefaults.colors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = Gg.Ink,
            focusedContainerColor = Gg.Ink,
            focusedContentColor = Gg.InkOnLight,
            pressedContainerColor = Gg.Text,
            pressedContentColor = Gg.InkOnLight,
        ),
        border = ListItemDefaults.border(
            border = Border(BorderStroke(1.dp, Gg.Line), shape = shape),
            focusedBorder = Border.None,
        ),
    )
}

/** In-place text editor. Gets focus and the keyboard immediately; Done or Back-out saves. */
@Composable
private fun InlineField(
    label: String,
    initial: String,
    keyboardType: KeyboardType,
    secret: Boolean,
    onDone: (String) -> Unit,
) {
    var value by rememberSaveable { mutableStateOf(initial) }
    var hadFocus by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val shape = RoundedCornerShape(Gg.R)

    Column(
        Modifier
            .fillMaxWidth()
            .background(Gg.Surface, shape)
            .border(2.dp, Gg.Ink, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Gg.Muted)
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = Gg.Ink),
            cursorBrush = SolidColor(Gg.Red),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = ImeAction.Done,
                showKeyboardOnFocus = true,
            ),
            keyboardActions = KeyboardActions(onDone = { onDone(value) }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .onFocusChanged {
                    if (it.isFocused) hadFocus = true
                    else if (hadFocus) onDone(value) // D-pad moved away: keep what was typed
                },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.field_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Gg.Muted,
            )
        }
    }
}
