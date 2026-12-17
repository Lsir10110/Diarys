package dev.localdiary.app

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import dev.localdiary.app.ui.components.LocalAssetStore
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.localdiary.app.core.DatabaseGateState
import dev.localdiary.app.feature.startup.StartupCheckingScreen
import dev.localdiary.app.feature.startup.StartupFailureScreen
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.theme.DiaryTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.DEBUG) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(
                scrim = Color.TRANSPARENT,
                darkScrim = Color.argb(0x80, 0x1B, 0x1B, 0x1B),
            ),
        )

        val container = (application as DiaryApp).container
        setContent {
            val gateState by container.databaseGate.state.collectAsState()
            val scope = rememberCoroutineScope()
            LaunchedEffect(Unit) { container.databaseGate.check() }
            DiaryTheme {
                CompositionLocalProvider(LocalAssetStore provides container.images) {
                    when (val state = gateState) {
                        DatabaseGateState.Checking -> StartupCheckingScreen()
                        is DatabaseGateState.Failed -> StartupFailureScreen(
                            message = state.message,
                            onRetry = { scope.launch { container.databaseGate.check() } },
                            onExit = { finish() },
                        )
                        DatabaseGateState.Ready -> DiaryNavHost(
                            repository = container.diaryRepository,
                            clockProvider = container.clockProvider,
                            sessions = container.editorSessions,
                            backupManager = container.backupManager,
                            txtManager = container.txtManager,
                            readerPreferences = container.readerPreferences,
                            assetStore = container.images,
                        )
                    }
                }
            }
        }
    }
}
