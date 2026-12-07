package io.github.gigglycast.ui

import androidx.compose.runtime.CompositionLocalProvider
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import io.github.gigglycast.data.ReceiverSettings
import io.github.gigglycast.data.VideoCap
import io.github.gigglycast.service.ReceiverStatus
import io.github.gigglycast.ui.home.HomeContent
import io.github.gigglycast.ui.theme.GigglyCastTheme
import io.github.gigglycast.ui.theme.LocalReducedMotion
import org.junit.Rule
import org.junit.Test

/** Home in the Bangla locale: Hind Siliguri, taller line height, translated strings. */
class BanglaScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
            density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE,
            softButtons = false, locale = "bn",
        ),
        theme = "android:Theme.Material.NoActionBar",
        showSystemUi = false,
    )

    @Test fun home_idle_bn() = paparazzi.snapshot {
        GigglyCastTheme {
            CompositionLocalProvider(LocalReducedMotion provides true) {
                HomeContent(
                    status = ReceiverStatus.Idle,
                    settings = ReceiverSettings("বসার ঘরের টিভি", true, VideoCap.P1080_60, ""),
                    ip = "192.168.0.42",
                    overlayGranted = false,
                    showAdbHint = false,
                    onToggleReceiver = {}, onOpenSettings = {}, onFixOverlay = {},
                )
            }
        }
    }
}
