package dev.localdiary.app

import android.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import dev.localdiary.app.ui.components.LocalAssetStore
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.localdiary.app.navigation.DiaryNavHost
import dev.localdiary.app.ui.theme.DiaryTheme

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
            DiaryTheme {
                CompositionLocalProvider(LocalAssetStore provides container.images) {
                    DiaryNavHost(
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
