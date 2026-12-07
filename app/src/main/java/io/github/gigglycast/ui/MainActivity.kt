package io.github.gigglycast.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.gigglycast.GigglyCastApp
import io.github.gigglycast.ui.home.HomeScreen
import io.github.gigglycast.ui.settings.SettingsScreen
import io.github.gigglycast.ui.theme.Gg
import io.github.gigglycast.ui.theme.GigglyCastTheme
import io.github.gigglycast.ui.theme.LocalReducedMotion
import io.github.gigglycast.ui.theme.Motion

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = (application as GigglyCastApp).settings
        setContent {
            GigglyCastTheme {
                var inSettings by rememberSaveable { mutableStateOf(false) }
                var cameBack by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = inSettings) {
                    inSettings = false
                    cameBack = true
                }
                val reduced = LocalReducedMotion.current
                AnimatedContent(
                    targetState = inSettings,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Gg.Bg),
                    transitionSpec = {
                        // Forward slides in from the right, back from the left; exits are faster.
                        val dir = if (targetState) 1 else -1
                        val fade = fadeIn(tween(Motion.Dur3, easing = Motion.Ease))
                        val enter = if (reduced) fade else fade + slideInHorizontally(tween(Motion.Dur3, easing = Motion.Ease)) { dir * it / 12 }
                        enter togetherWith fadeOut(tween(Motion.Dur1))
                    },
                    label = "screens",
                ) { settingsOpen ->
                    if (settingsOpen) {
                        SettingsScreen(settingsRepo = settings)
                    } else {
                        HomeScreen(
                            settingsRepo = settings,
                            onOpenSettings = { inSettings = true },
                            focusSettingsFirst = cameBack,
                        )
                    }
                }
            }
        }
    }
}
