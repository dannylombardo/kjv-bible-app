package app.kjvbible.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class VerseLayout { VERSE_PER_LINE, PARAGRAPH }

@Immutable
data class ReaderSettings(
    val font: String = "literata",
    val fontSize: Float = 19f,
    val lineHeight: Float = 1.65f,
    val letterSpacing: Float = 0f,
    val fontWeight: Int = 400,
    val justify: Boolean = false,
    val layout: VerseLayout = VerseLayout.VERSE_PER_LINE,
    val showVerseNumbers: Boolean = true,
    val verseSpacing: Float = 6f,
    val margin: Float = 20f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val palette: String = "parchment",
    val pureBlack: Boolean = false,
    val originalScale: Float = 1.25f,
    val showTranslit: Boolean = true,
    val dropCap: Boolean = true,
    val showStrongs: Boolean = false,
    val showItalics: Boolean = true,
    val redLetters: Boolean = true,
)

@Immutable
data class LastRead(val book: Int = 43, val chapter: Int = 1, val verse: Int = 1)

class SettingsRepository(private val context: Context) {
    private object K {
        val font = stringPreferencesKey("font")
        val fontSize = floatPreferencesKey("font_size")
        val lineHeight = floatPreferencesKey("line_height")
        val letterSpacing = floatPreferencesKey("letter_spacing")
        val fontWeight = intPreferencesKey("font_weight")
        val justify = booleanPreferencesKey("justify")
        val layout = stringPreferencesKey("layout")
        val showVerseNumbers = booleanPreferencesKey("verse_numbers")
        val verseSpacing = floatPreferencesKey("verse_spacing")
        val margin = floatPreferencesKey("margin")
        val themeMode = stringPreferencesKey("theme_mode")
        val palette = stringPreferencesKey("palette")
        val pureBlack = booleanPreferencesKey("pure_black")
        val originalScale = floatPreferencesKey("original_scale")
        val showTranslit = booleanPreferencesKey("show_translit")
        val dropCap = booleanPreferencesKey("drop_cap")
        val showStrongs = booleanPreferencesKey("show_strongs")
        val showItalics = booleanPreferencesKey("show_italics")
        val redLetters = booleanPreferencesKey("red_letters")
        val lastBook = intPreferencesKey("last_book")
        val lastChapter = intPreferencesKey("last_chapter")
        val lastVerse = intPreferencesKey("last_verse")
    }

    val settings: Flow<ReaderSettings> = context.dataStore.data.map { p ->
        val d = ReaderSettings()
        ReaderSettings(
            font = p[K.font] ?: d.font,
            fontSize = p[K.fontSize] ?: d.fontSize,
            lineHeight = p[K.lineHeight] ?: d.lineHeight,
            letterSpacing = p[K.letterSpacing] ?: d.letterSpacing,
            fontWeight = p[K.fontWeight] ?: d.fontWeight,
            justify = p[K.justify] ?: d.justify,
            layout = p[K.layout]?.let { runCatching { VerseLayout.valueOf(it) }.getOrNull() } ?: d.layout,
            showVerseNumbers = p[K.showVerseNumbers] ?: d.showVerseNumbers,
            verseSpacing = p[K.verseSpacing] ?: d.verseSpacing,
            margin = p[K.margin] ?: d.margin,
            themeMode = p[K.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            palette = p[K.palette] ?: d.palette,
            pureBlack = p[K.pureBlack] ?: d.pureBlack,
            originalScale = p[K.originalScale] ?: d.originalScale,
            showTranslit = p[K.showTranslit] ?: d.showTranslit,
            dropCap = p[K.dropCap] ?: d.dropCap,
            showStrongs = p[K.showStrongs] ?: d.showStrongs,
            showItalics = p[K.showItalics] ?: d.showItalics,
            redLetters = p[K.redLetters] ?: d.redLetters,
        )
    }

    val lastRead: Flow<LastRead> = context.dataStore.data.map { p ->
        LastRead(p[K.lastBook] ?: 43, p[K.lastChapter] ?: 1, p[K.lastVerse] ?: 1)
    }

    suspend fun update(transform: (ReaderSettings) -> ReaderSettings) {
        context.dataStore.edit { p ->
            val d = ReaderSettings()
            val cur = ReaderSettings(
                font = p[K.font] ?: d.font,
                fontSize = p[K.fontSize] ?: d.fontSize,
                lineHeight = p[K.lineHeight] ?: d.lineHeight,
                letterSpacing = p[K.letterSpacing] ?: d.letterSpacing,
                fontWeight = p[K.fontWeight] ?: d.fontWeight,
                justify = p[K.justify] ?: d.justify,
                layout = p[K.layout]?.let { runCatching { VerseLayout.valueOf(it) }.getOrNull() } ?: d.layout,
                showVerseNumbers = p[K.showVerseNumbers] ?: d.showVerseNumbers,
                verseSpacing = p[K.verseSpacing] ?: d.verseSpacing,
                margin = p[K.margin] ?: d.margin,
                themeMode = p[K.themeMode]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
                palette = p[K.palette] ?: d.palette,
                pureBlack = p[K.pureBlack] ?: d.pureBlack,
                originalScale = p[K.originalScale] ?: d.originalScale,
                showTranslit = p[K.showTranslit] ?: d.showTranslit,
                dropCap = p[K.dropCap] ?: d.dropCap,
                showStrongs = p[K.showStrongs] ?: d.showStrongs,
                showItalics = p[K.showItalics] ?: d.showItalics,
                redLetters = p[K.redLetters] ?: d.redLetters,
            redLetters = p[K.redLetters] ?: d.redLetters,
            )
            val n = transform(cur)
            p[K.font] = n.font
            p[K.fontSize] = n.fontSize
            p[K.lineHeight] = n.lineHeight
            p[K.letterSpacing] = n.letterSpacing
            p[K.fontWeight] = n.fontWeight
            p[K.justify] = n.justify
            p[K.layout] = n.layout.name
            p[K.showVerseNumbers] = n.showVerseNumbers
            p[K.verseSpacing] = n.verseSpacing
            p[K.margin] = n.margin
            p[K.themeMode] = n.themeMode.name
            p[K.palette] = n.palette
            p[K.pureBlack] = n.pureBlack
            p[K.originalScale] = n.originalScale
            p[K.showTranslit] = n.showTranslit
            p[K.dropCap] = n.dropCap
            p[K.showStrongs] = n.showStrongs
            p[K.showItalics] = n.showItalics
            p[K.redLetters] = n.redLetters
        }
    }

    suspend fun reset() {
        update { ReaderSettings() }
    }

    suspend fun setLastRead(book: Int, chapter: Int, verse: Int = 1) {
        context.dataStore.edit { p ->
            p[K.lastBook] = book
            p[K.lastChapter] = chapter
            p[K.lastVerse] = verse
        }
    }
}
