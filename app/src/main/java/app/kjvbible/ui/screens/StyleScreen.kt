package app.kjvbible.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.FormatAlignJustify
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.data.ReaderSettings
import app.kjvbible.data.VerseLayout
import app.kjvbible.ui.LocalApp
import app.kjvbible.ui.LocalNavigator
import app.kjvbible.ui.Routes
import app.kjvbible.ui.components.FontPicker
import app.kjvbible.ui.components.LabeledSlider
import app.kjvbible.ui.components.PalettePicker
import app.kjvbible.ui.components.SectionTitle
import app.kjvbible.ui.components.ThemeModePicker
import app.kjvbible.ui.theme.Fonts
import app.kjvbible.ui.theme.readerTextStyle
import androidx.compose.ui.unit.sp

private val PreviewVerses = listOf(
    1 to "In the beginning God created the heaven and the earth.",
    2 to "And the earth was without form, and void; and darkness was upon the face of the deep. And the Spirit of God moved upon the face of the waters.",
    3 to "And God said, Let there be light: and there was light.",
)

@Composable
fun StyleScreen() {
    val app = LocalApp.current
    val nav = LocalNavigator.current
    val s by app.reader.collectAsStateWithLifecycle()
    fun set(f: (ReaderSettings) -> ReaderSettings) = app.updateReader(f)
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 110.dp

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Reading style", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { set { ReaderSettings() } }) { Icon(Icons.Rounded.RestartAlt, "Reset to defaults") }
            IconButton(onClick = { nav.go(Routes.ABOUT) }) { Icon(Icons.Rounded.Info, "About") }
        }
        // Live preview stays pinned while you adjust everything below.
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 0.dp,
            shadowElevation = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).animateContentSize(spring(stiffness = 400f)),
        ) {
            Preview(s)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = bottom)) {
            SectionTitle("Colors & theme")
            PalettePicker(s) { k -> set { it.copy(palette = k) } }
            Spacer(Modifier.height(16.dp))
            ThemeModePicker(s) { m -> set { it.copy(themeMode = m) } }
            Toggle("Pure black in dark mode", "Saves battery on OLED screens", s.pureBlack) { v -> set { it.copy(pureBlack = v) } }

            SectionTitle("Text")
            ListItem(
                headlineContent = { Text("Font") },
                supportingContent = {
                    Text("${Fonts.options.firstOrNull { it.key == s.font }?.label ?: ""} · ${s.fontSize.toInt()} sp · ${weightName(s.fontWeight)}")
                },
                leadingContent = {
                    Text("Aa", fontFamily = Fonts.family(s.font), fontSize = 26.sp, color = MaterialTheme.colorScheme.primary)
                },
                trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                modifier = Modifier.padding(horizontal = 4.dp).clickable { nav.go(Routes.FONTS) },
            )
            Toggle("Italic supplied words", "KJV words added by the translators, as printed", s.showItalics) { v -> set { it.copy(showItalics = v) } }
            Toggle("Words of Christ in red", "Red-letter edition: Jesus' words in red", s.redLetters) { v -> set { it.copy(redLetters = v) } }
            Toggle("Strong's numbers", "Show the Hebrew/Greek number by each word; tap a word to study it", s.showStrongs) { v ->
                set { it.copy(showStrongs = v) }
            }

            SectionTitle("Layout")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                SegmentedButton(
                    selected = s.layout == VerseLayout.VERSE_PER_LINE,
                    onClick = { set { it.copy(layout = VerseLayout.VERSE_PER_LINE) } },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Rounded.ViewAgenda, null) },
                ) { Text("Verse by verse") }
                SegmentedButton(
                    selected = s.layout == VerseLayout.PARAGRAPH,
                    onClick = { set { it.copy(layout = VerseLayout.PARAGRAPH) } },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.AutoMirrored.Rounded.WrapText, null) },
                ) { Text("Paragraph") }
            }
            Spacer(Modifier.height(12.dp))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                SegmentedButton(
                    selected = !s.justify,
                    onClick = { set { it.copy(justify = false) } },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.AutoMirrored.Rounded.FormatAlignLeft, null) },
                ) { Text("Left") }
                SegmentedButton(
                    selected = s.justify,
                    onClick = { set { it.copy(justify = true) } },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Rounded.FormatAlignJustify, null) },
                ) { Text("Justified") }
            }
            Spacer(Modifier.height(8.dp))
            LabeledSlider("Page margins", s.margin, "${s.margin.toInt()} dp", 8f..48f) { v -> set { it.copy(margin = v) } }
            LabeledSlider("Space between verses", s.verseSpacing, "${s.verseSpacing.toInt()} dp", 0f..24f) { v ->
                set { it.copy(verseSpacing = v) }
            }
            Toggle("Verse numbers", null, s.showVerseNumbers) { v -> set { it.copy(showVerseNumbers = v) } }
            Toggle("Large first letter", "Decorative drop cap at the start of each chapter", s.dropCap) { v -> set { it.copy(dropCap = v) } }

            SectionTitle("Hebrew & Greek")
            LabeledSlider("Original text size", s.originalScale, "%.0f%%".format(s.originalScale * 100), 0.8f..2f) { v ->
                set { it.copy(originalScale = v) }
            }
            Toggle("Show pronunciation", "Transliteration under each word", s.showTranslit) { v -> set { it.copy(showTranslit = v) } }
        }
    }
}

private fun weightName(w: Int) = when (w) {
    300 -> "Light"
    400 -> "Regular"
    500 -> "Medium"
    600 -> "Semibold"
    else -> "Bold"
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { t -> @Composable { Text(t) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun Preview(s: ReaderSettings) {
    val colors = MaterialTheme.colorScheme
    val style = readerTextStyle(s).copy(
        color = colors.onBackground,
        textAlign = if (s.justify) TextAlign.Justify else TextAlign.Start,
    )
    Column(
        Modifier.padding(horizontal = s.margin.dp.coerceAtMost(32.dp), vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy((s.verseSpacing).dp),
    ) {
        Text("GENESIS 1", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        val verses = if (s.layout == VerseLayout.PARAGRAPH) listOf(PreviewVerses) else PreviewVerses.map { listOf(it) }
        verses.forEach { group ->
            Text(
                buildAnnotatedString {
                    group.forEach { (n, t) ->
                        if (n == 1 && s.dropCap) {
                            withStyle(SpanStyle(fontSize = 2.1.em, fontWeight = FontWeight.SemiBold, color = colors.primary)) { append(t.take(1)) }
                            append(t.drop(1))
                        } else {
                            if (s.showVerseNumbers) {
                                withStyle(SpanStyle(fontSize = 0.62.em, fontWeight = FontWeight.Bold, color = colors.primary, baselineShift = BaselineShift(0.35f))) {
                                    append("$n")
                                }
                                append(" ")
                            }
                            append(t)
                        }
                        append(" ")
                    }
                },
                style = style,
                maxLines = if (s.layout == VerseLayout.PARAGRAPH) 6 else 3,
            )
        }
    }
}
