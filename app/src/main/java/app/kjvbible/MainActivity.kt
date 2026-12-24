package app.kjvbible

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.kjvbible.ui.AppRoot
import app.kjvbible.ui.theme.KjvTheme
import app.kjvbible.ui.theme.isDark

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as BibleApp
        intent?.getStringExtra("aiBackend")?.let { getSharedPreferences("ai", 0).edit().putBoolean("cpu", it == "cpu").apply() }
        setContent {
            val settings by app.reader.collectAsStateWithLifecycle()
            val dark = isDark(settings)
            DisposableEffect(dark) {
                val transparent = Color.Transparent.toArgb()
                val style = if (dark) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            KjvTheme(settings) {
                AppRoot(app, intent?.getStringExtra("route"), onFullScreen = ::hideStatusBar)
                CrashReport(app)
            }
        }
    }

    /** Swiping down from the top edge still shows the time for a moment. */
    private fun hideStatusBar(hide: Boolean) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hide) bars.hide(WindowInsetsCompat.Type.statusBars()) else bars.show(WindowInsetsCompat.Type.statusBars())
    }
}

/** If the app crashed last time, shows the details once so they can be copied and sent. */
@Composable
private fun CrashReport(app: BibleApp) {
    var report by remember { mutableStateOf(runCatching { app.crashFile.takeIf { it.exists() }?.readText() }.getOrNull()) }
    val clipboard = LocalClipboardManager.current
    val text = report ?: return
    fun dismiss() {
        runCatching { app.crashFile.delete() }
        report = null
    }
    AlertDialog(
        onDismissRequest = { dismiss() },
        title = { Text("The app closed unexpectedly last time") },
        text = {
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(text))
                dismiss()
            }) { Text("Copy details") }
        },
        dismissButton = { TextButton(onClick = { dismiss() }) { Text("Dismiss") } },
    )
}
