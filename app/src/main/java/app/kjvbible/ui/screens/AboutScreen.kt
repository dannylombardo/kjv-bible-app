package app.kjvbible.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kjvbible.ui.LocalNavigator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen() {
    val nav = LocalNavigator.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = { IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("KJV Bible", style = MaterialTheme.typography.headlineMedium)
            Text("Everything works offline except map tiles, which are cached after you view them, and downloading a voice or an assistant model.", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(20.dp))
            Credit("King James Version", "Public domain.")
            Credit(
                "Hebrew Old Testament, Greek New Testament, word-by-word translation, lexicons and Bible places",
                "STEP Bible (STEPBible.org), data by Tyndale House Cambridge. Licensed CC BY 4.0. " +
                    "github.com/STEPBible/STEPBible-Data. The Greek shown is the Textus Receptus wording that underlies the KJV.",
            )
            Credit("Cross references", "OpenBible.info cross references, CC BY.")
            Credit("Strong's numbers on KJV words", "Public domain KJV Strong's tagging, aligned from github.com/kaiserlik/kjv.")
            Credit("Words of Christ in red", "Public domain KJV red-letter markup from the eBible.org KJV, via github.com/seven1m/open-bibles.")
            Credit("Comparison versions", "Berean Standard Bible (2023) and American Standard Version (1901), both public domain.")
            Credit("Timeline", "Dated events, reigns and lifetimes from Theographic Bible Metadata by Robert Rouse (theographic.netlify.app), CC BY-SA 4.0, following Ussher's chronology. Eras, prophets, book dates and journeys compiled for this app.")
            Credit("Webster's 1828 dictionary", "Noah Webster's American Dictionary of the English Language (1828), public domain. Parsed edition from github.com/kayson-argyle/websters_1828.")
            Credit("Study assistant", "Google LiteRT-LM (Apache 2.0) running Qwen models by Alibaba (Apache 2.0), downloaded from Hugging Face.")
            Credit("Place locations", "Based on OpenBible.info geocoding, via STEPBible TIPNR (CC BY 4.0).")
            Credit("Audio", "Chapters read by the voices Heart, Michael and George of the Kokoro speech model (Apache 2.0), downloaded in the app.")
            Credit("Map tiles", "OpenFreeMap vector maps, © OpenMapTiles, © OpenStreetMap contributors. Drawn with MapLibre Native (BSD 2-Clause).")
            Credit(
                "Fonts",
                "IM Fell English, Texturina, Literata, Lora, EB Garamond, Crimson Pro, Nunito, Inter and Atkinson Hyperlegible, all under the SIL Open Font License.",
            )
        }
    }
}

@Composable
private fun Credit(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    Text(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 16.dp))
}
