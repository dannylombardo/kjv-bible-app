package app.kjvbible.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.ReaderSettings
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.components.LabeledSlider
import app.kjvbible.ui.components.SectionTitle
import app.kjvbible.ui.theme.Fonts
import app.kjvbible.ui.theme.readerTextStyle

private val Sample = listOf(
    1 to "In the beginning was the Word, and the Word was with God, and the Word was God.",
    2 to "The same was in the beginning with God.",
    3 to "All things were made by him; and without him was not any thing made that was made.",
)

/** A full page for choosing and tuning the reading typeface, with the sample always visible above. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontScreen() {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val s by app.reader.collectAsStateWithLifecycle()
    val d = ReaderSettings()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Font") },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = {
                        app.updateReader {
                            it.copy(font = d.font, fontSize = d.fontSize, fontWeight = d.fontWeight, lineHeight = d.lineHeight, letterSpacing = d.letterSpacing)
                        }
                    }) { Icon(Icons.Rounded.RestartAlt, "Reset font settings") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            // Reference sample, pinned above everything you can change.
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.background,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).animateContentSize(spring(stiffness = 500f)),
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text(
                        "JOHN 1  ·  ${Fonts.options.firstOrNull { it.key == s.font }?.label ?: ""}  ·  ${s.fontSize.toInt()} sp",
                        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.sp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        buildAnnotatedString {
                            Sample.forEach { (n, t) ->
                                withStyle(SpanStyle(fontSize = 0.62.em, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, baselineShift = BaselineShift(0.35f))) {
                                    append("$n")
                                }
                                append(" ")
                                if (n == 3) {
                                    append("All things were made by him; and without him was not any thing made that ")
                                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("was") }
                                    append(" made. ")
                                } else {
                                    append(t)
                                    append(" ")
                                }
                            }
                        },
                        style = readerTextStyle(s).copy(
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = if (s.justify) TextAlign.Justify else TextAlign.Start,
                        ),
                        maxLines = 7,
                    )
                }
            }
            LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    SectionTitle("Size & spacing")
                    LabeledSlider("Text size", s.fontSize, "${s.fontSize.toInt()} sp", 12f..40f) { v -> app.updateReader { it.copy(fontSize = v) } }
                    LabeledSlider("Weight", s.fontWeight.toFloat(), weightLabel(s.fontWeight), 300f..700f, steps = 3) { v ->
                        app.updateReader { it.copy(fontWeight = Math.round(v / 100f) * 100) }
                    }
                    LabeledSlider("Line spacing", s.lineHeight, "%.2f×".format(s.lineHeight), 1.1f..2.4f) { v -> app.updateReader { it.copy(lineHeight = v) } }
                    LabeledSlider("Letter spacing", s.letterSpacing, "%+.2f".format(s.letterSpacing), -0.03f..0.12f) { v ->
                        app.updateReader { it.copy(letterSpacing = v) }
                    }
                    SectionTitle("Typeface")
                }
                items(Fonts.options, key = { it.key }) { f ->
                    val selected = s.font == f.key
                    val bg by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        label = "fontCard",
                    )
                    Surface(
                        onClick = { app.updateReader { it.copy(font = f.key) } },
                        shape = RoundedCornerShape(20.dp),
                        color = bg,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(f.label, fontFamily = Fonts.family(f.key), fontSize = 22.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "And God said, Let there be light: and there was light.",
                                    fontFamily = Fonts.family(f.key),
                                    fontSize = 16.sp,
                                    lineHeight = 23.sp,
                                )
                                Text(f.description, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selected) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(5.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun weightLabel(w: Int) = when (w) {
    300 -> "Light"
    400 -> "Regular"
    500 -> "Medium"
    600 -> "Semibold"
    else -> "Bold"
}
