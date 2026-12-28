package app.kjvbible.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kjvbible.audio.Narration
import app.kjvbible.audio.Narrator
import app.kjvbible.audio.Voice
import app.kjvbible.ui.LocalApp

/** The top bar's button: reads this chapter aloud, or pauses it. */
@Composable
fun ListenButton(book: Int, chapter: Int) {
    val narrator = LocalApp.current.narrator
    val state by narrator.state.collectAsStateWithLifecycle()
    val here = state?.isAt(book, chapter) == true
    val playing = here && state?.playing == true
    IconButton(onClick = { if (here) narrator.toggle() else narrator.play(book, chapter) }) {
        Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.Headphones, if (playing) "Pause the reading" else "Listen to this chapter")
    }
}

/** The small player at the foot of the reader, shown while a chapter is being read aloud. */
@Composable
fun AudioBar(visible: Boolean, onOpenChapter: (book: Int, chapter: Int) -> Unit, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val narrator = app.narrator
    val state by narrator.state.collectAsStateWithLifecycle()
    // Keeps the last chapter on screen while the bar slides away.
    var last by remember { mutableStateOf<Narration?>(null) }
    state?.let { last = it }
    AnimatedVisibility(
        visible = visible && state != null,
        enter = slideInVertically(tween(280)) { it } + fadeIn(tween(200)),
        exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(160)),
        modifier = modifier,
    ) {
        last?.let { Player(it, narrator, app.bible.refLabel(it.book, it.chapter)) { onOpenChapter(it.book, it.chapter) } }
    }
}

@Composable
private fun Player(s: Narration, narrator: Narrator, title: String, onTitle: () -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val ready = s.length > 0
    var choosing by remember { mutableStateOf(false) }
    if (choosing) VoiceSheet(narrator) { choosing = false }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(onClick = onTitle, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f)) {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                s.phase == Narration.Phase.FAILED -> s.problem.orEmpty()
                                s.phase == Narration.Phase.LOADING -> "Opening the recording…"
                                else -> "Verse ${s.verse} · ${clock(s.at)} of ${clock(s.length)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (s.phase == Narration.Phase.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!ready) VoiceButton(narrator) { choosing = true }
                if (ready) IconButton(onClick = { narrator.step(-1) }) { Icon(Icons.Rounded.SkipPrevious, "Previous verse") }
                FilledIconButton(onClick = { narrator.toggle() }) {
                    when (s.phase) {
                        Narration.Phase.LOADING -> Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        }
                        Narration.Phase.PLAYING -> Icon(Icons.Rounded.Pause, "Pause")
                        Narration.Phase.PAUSED -> Icon(Icons.Rounded.PlayArrow, "Play")
                        Narration.Phase.FAILED -> Icon(Icons.Rounded.Refresh, "Try again")
                    }
                }
                if (ready) IconButton(onClick = { narrator.step(1) }) { Icon(Icons.Rounded.SkipNext, "Next verse") }
                IconButton(onClick = { narrator.stop() }) { Icon(Icons.Rounded.Close, "Stop reading aloud") }
            }
            if (ready) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = dragged ?: s.at.toFloat().coerceIn(0f, s.length.toFloat()),
                        onValueChange = { dragged = it },
                        onValueChangeFinished = {
                            dragged?.let { narrator.seek(it.toDouble()) }
                            dragged = null
                        },
                        valueRange = 0f..s.length.toFloat(),
                        modifier = Modifier.weight(1f),
                    )
                    VoiceButton(narrator) { choosing = true }
                }
            }
        }
    }
}

@Composable
private fun VoiceButton(narrator: Narrator, onClick: () -> Unit) {
    val voice by narrator.voice.collectAsStateWithLifecycle()
    val speed by narrator.speed.collectAsStateWithLifecycle()
    TextButton(onClick, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.semantics { contentDescription = "Voice and speed: ${voice.title}, ${times(speed)}" }) {
        Text("${voice.title} ${times(speed)}")
    }
}

/** Who reads, and how fast. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VoiceSheet(narrator: Narrator, onClose: () -> Unit) {
    val voice by narrator.voice.collectAsStateWithLifecycle()
    val speed by narrator.speed.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            Text("Voice", style = MaterialTheme.typography.titleMedium)
            Column(Modifier.selectableGroup().padding(vertical = 8.dp)) {
                Voice.entries.forEach { v ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .selectable(v == voice, role = Role.RadioButton) { narrator.setVoice(v) }.padding(vertical = 10.dp),
                    ) {
                        RadioButton(v == voice, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(v.title, style = MaterialTheme.typography.bodyLarge)
                            Text(v.about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speed", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (speed != 1f) TextButton(onClick = { narrator.setSpeed(1f) }) { Text("Normal") }
                Text(times(speed), style = MaterialTheme.typography.titleMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { narrator.setSpeed(speed - 0.1f) }, enabled = speed > Narrator.SLOWEST) { Icon(Icons.Rounded.Remove, "Slower") }
                Slider(
                    value = speed,
                    onValueChange = { if (Narrator.tidy(it) != speed) narrator.setSpeed(it) },
                    valueRange = Narrator.SLOWEST..Narrator.FASTEST,
                    modifier = Modifier.weight(1f).semantics { contentDescription = "Reading speed" },
                )
                IconButton(onClick = { narrator.setSpeed(speed + 0.1f) }, enabled = speed < Narrator.FASTEST) { Icon(Icons.Rounded.Add, "Faster") }
            }
        }
    }
}

private fun times(speed: Float) = "${speed.toString().removeSuffix(".0")}×"

private fun clock(seconds: Double): String {
    val s = seconds.toInt()
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}
