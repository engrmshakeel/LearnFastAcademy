package site.learnfastacademy.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import site.learnfastacademy.app.core.storage.ThemeMode
import site.learnfastacademy.app.ui.AppViewModel
import site.learnfastacademy.app.ui.navigation.LfaNavHost
import site.learnfastacademy.app.ui.theme.LfaTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private var appVm: AppViewModel? = null

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        appVm?.openLink(intent.getStringExtra(site.learnfastacademy.app.data.work.Notifications.EXTRA_LINK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val app: AppViewModel = hiltViewModel()
            appVm = app
            LaunchedEffect(Unit) { app.openLink(intent?.getStringExtra(site.learnfastacademy.app.data.work.Notifications.EXTRA_LINK)) }
            val settings by app.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            LfaTheme(darkTheme = dark, dynamicColor = settings.dynamicColor) {
                // v1.2 keyboard fix: with edge-to-edge drawing the window no longer resizes for the
                // keyboard, so every screen is padded by the keyboard height here (minus the
                // navigation bar, which screens already pad for). Fields and buttons stay visible.
                Box(
                    Modifier.fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
                ) { LfaNavHost(app) }
            }
        }
    }
}
