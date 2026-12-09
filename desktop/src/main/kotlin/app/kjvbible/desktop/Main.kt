package app.kjvbible.desktop

import android.desktop.Toasts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import app.kjvbible.BibleApp
import app.kjvbible.ui.AppRoot
import app.kjvbible.ui.screens.MapSupport
import app.kjvbible.ui.theme.KjvTheme
import kotlinx.coroutines.delay
import org.maplibre.compose.desktop.ProvideMapPresentationHost
import org.maplibre.compose.desktop.rememberAwtComposeMapPresentationHost

fun main(args: Array<String>) {
    // --route read/43/3 (or any app route) opens there; used for screenshots.
    val route = args.indexOf("--route").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) } ?: System.getProperty("kjv.route")
    val app = BibleApp()
    app.onCreate()
    // The assistant tries the GPU first on Android; on computers the CPU path is the dependable one.
    // KJV_AI_GPU=1 tries the GPU first instead.
    app.getSharedPreferences("ai", 0).edit().putBoolean("cpu", System.getenv("KJV_AI_GPU") != "1").apply()
    val icon = runCatching {
        BibleApp::class.java.classLoader.getResourceAsStream("icons/icon.png")!!.use {
            BitmapPainter(org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap())
        }
    }.getOrNull()

    Thread({ MapSupport.checkVulkan() }, "vulkan-check").apply { isDaemon = true }.start()

    application {
        val state = rememberWindowState(size = DpSize(1180.dp, 860.dp), position = WindowPosition(Alignment.Center))
        Window(onCloseRequest = ::exitApplication, state = state, title = "KJV Bible", icon = icon) {
            window.minimumSize = java.awt.Dimension(380, 560)
            DisposableEffect(window) { onDispose(MouseBack.install(window)) }
            LaunchedEffect(Unit) { Screenshot.maybeCapture(window) }
            LaunchedEffect(window) {
                // Known once the window has drawn; software rendering means no GPU context for the map.
                repeat(3) {
                    withFrameNanos { }
                    MapSupport.gpu = !window.renderApi.name.startsWith("SOFTWARE")
                    delay(500)
                }
            }
            val settings by app.reader.collectAsState()
            CompositionLocalProvider(LocalContext provides app) {
                val content: @Composable () -> Unit = {
                    KjvTheme(settings) {
                        Box(Modifier.fillMaxSize()) {
                            DesktopLayout { AppRoot(app, route) }
                            CrashReport(app)
                            ToastHost(Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
                if (MapSupport.available) {
                    ProvideMapPresentationHost(rememberAwtComposeMapPresentationHost(window), content)
                } else {
                    content()
                }
            }
        }
    }
}

/** Shows "Copied" style messages for a moment, like an Android toast. */
@Composable
private fun ToastHost(modifier: Modifier) {
    val current = Toasts.messages.lastOrNull()
    LaunchedEffect(current) {
        if (current != null) {
            delay(2200)
            Toasts.messages.remove(current)
        }
    }
    AnimatedVisibility(
        current != null,
        modifier = modifier.padding(bottom = 104.dp),
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
    ) {
        var last by remember { mutableStateOf("") }
        if (current != null) last = current.second
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
        ) {
            Text(last, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** If the app crashed last time, shows the details once so they can be copied and sent. */
@Composable
private fun CrashReport(app: BibleApp) {
    var report by remember { mutableStateOf(runCatching { app.crashFile.takeIf { it.exists() }?.readText() }.getOrNull()) }
    @Suppress("DEPRECATION")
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
