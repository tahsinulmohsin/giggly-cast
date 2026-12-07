package io.github.gigglycast.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.github.gigglycast.data.ReceiverSettings
import io.github.gigglycast.data.VideoCap
import io.github.gigglycast.service.ReceiverStatus
import io.github.gigglycast.ui.home.HomeContent
import io.github.gigglycast.ui.settings.SettingsContent
import io.github.gigglycast.ui.theme.GigglyCastTheme
import io.github.gigglycast.ui.theme.LocalReducedMotion
import org.junit.Rule
import org.junit.Test

/**
 * Renders every Home state and the Settings screen at the Chromecast's real UI resolution:
 * 1920x1080 px at xhdpi (= 960x540 dp). Motion is pinned to "reduced" so frames show the
 * at-rest layout instead of frame 0 of the entry stagger.
 */
class ScreensScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1920,
            screenHeight = 1080,
            xdpi = 320,
            ydpi = 320,
            density = Density.XHIGH,
            orientation = ScreenOrientation.LANDSCAPE,
            softButtons = false,
        ),
        theme = "android:Theme.Material.NoActionBar",
        showSystemUi = false,
        maxPercentDifference = 0.1,
    )

    private val settings = ReceiverSettings(
        deviceName = "Living Room TV",
        startOnBoot = true,
        videoCap = VideoCap.P1080_60,
        passcode = "",
    )

    @Composable
    private fun Frame(content: @Composable () -> Unit) = GigglyCastTheme {
        CompositionLocalProvider(LocalReducedMotion provides true) { content() }
    }

    private fun home(status: ReceiverStatus, overlay: Boolean, adbHint: Boolean = false) =
        paparazzi.snapshot {
            Frame {
                HomeContent(
                    status = status,
                    settings = settings,
                    ip = "192.168.0.42",
                    overlayGranted = overlay,
                    showAdbHint = adbHint,
                    onToggleReceiver = {},
                    onOpenSettings = {},
                    onFixOverlay = {},
                )
            }
        }

    @Test fun home_idle() = home(ReceiverStatus.Idle, overlay = true)
    @Test fun home_stopped_needsOverlay() = home(ReceiverStatus.Stopped, overlay = false, adbHint = true)
    @Test fun home_idle_needsOverlay() = home(ReceiverStatus.Idle, overlay = false)
    @Test fun home_mirroring() = home(ReceiverStatus.Mirroring("Tahsin’s iPhone"), overlay = true)
    @Test fun home_error() = home(ReceiverStatus.Error("No Wi‑Fi or Ethernet connection. Connect the TV and try again."), overlay = true)

    @Test fun settings() = paparazzi.snapshot {
        Frame {
            SettingsContent(
                s = settings,
                engine = "0.1.0 (armeabi-v7a+neon)",
                onName = {}, onStartOnBoot = {}, onPasscode = {}, onVideoCap = {},
            )
        }
    }
}
