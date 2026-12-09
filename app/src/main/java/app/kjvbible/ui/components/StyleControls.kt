package app.kjvbible.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kjvbible.data.ReaderSettings
import app.kjvbible.data.ThemeMode
import app.kjvbible.ui.theme.Fonts
import app.kjvbible.ui.theme.Palettes
import app.kjvbible.ui.theme.buildScheme
import app.kjvbible.ui.theme.isDark

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.4.sp),
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 10.dp),
    )
}

@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    valueLabel: String,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(valueLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = steps)
    }
}

@Composable
fun ThemeModePicker(settings: ReaderSettings, onChange: (ThemeMode) -> Unit) {
    val options = listOf(
        Triple(ThemeMode.LIGHT, "Light", Icons.Rounded.LightMode),
        Triple(ThemeMode.SYSTEM, "Auto", Icons.Rounded.BrightnessAuto),
        Triple(ThemeMode.DARK, "Dark", Icons.Rounded.DarkMode),
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        options.forEachIndexed { i, (mode, label, icon) ->
            SegmentedButton(
                selected = settings.themeMode == mode,
                onClick = { onChange(mode) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = { Icon(icon, null, Modifier.size(18.dp)) },
            ) { Text(label) }
        }
    }
}

/** Swatch cards showing each palette's page, text and accent colors. */
@Composable
fun PalettePicker(settings: ReaderSettings, onChange: (String) -> Unit) {
    val dark = isDark(settings)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(Palettes, key = { it.key }) { p ->
            val scheme = buildScheme(p, dark, settings.pureBlack)
            val selected = settings.palette == p.key
            val border by animateDpAsState(if (selected) 3.dp else 1.dp, spring(), label = "border")
            val borderColor by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                label = "borderColor",
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(width = 76.dp, height = 96.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(border, borderColor, RoundedCornerShape(18.dp))
                        .background(
                            if (p.key == "dynamic") {
                                Brush.linearGradient(listOf(Color(0xFFB3A0FF), Color(0xFF7FD6C2), Color(0xFFFFC2A8)))
                            } else {
                                Brush.verticalGradient(listOf(scheme.background, scheme.surfaceContainerHigh))
                            },
                        )
                        .clickable { onChange(p.key) }
                        .padding(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Aa", color = scheme.onBackground, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = Fonts.lora)
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(scheme.onBackground.copy(alpha = 0.35f)))
                        Box(Modifier.fillMaxWidth(0.7f).height(4.dp).clip(CircleShape).background(scheme.onBackground.copy(alpha = 0.35f)))
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(12.dp).clip(CircleShape).background(scheme.primary))
                            Box(Modifier.size(12.dp).clip(CircleShape).background(scheme.tertiary))
                        }
                    }
                    if (selected) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).size(20.dp),
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(3.dp))
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(p.label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Font cards rendered in their own typeface. */
@Composable
fun FontPicker(settings: ReaderSettings, onChange: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(Fonts.options, key = { it.key }) { f ->
            val selected = settings.font == f.key
            val bg by animateColorAsState(
                if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                label = "fontBg",
            )
            Column(
                Modifier
                    .width(132.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(bg)
                    .clickable { onChange(f.key) }
                    .padding(14.dp),
            ) {
                Text("In the beginning", fontFamily = Fonts.family(f.key), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(f.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    f.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    minLines = 2,
                )
            }
        }
    }
}
