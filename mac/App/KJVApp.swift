import KJVCore
import SwiftUI

@main
struct KJVApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var app = AppModel.shared

    var body: some Scene {
        WindowGroup("KJV Bible", for: Route.self) { $route in
            MainWindow(start: route).environment(app).tint(Color(nsColor: app.style.accentColor))
        }
        .defaultSize(width: 1240, height: 820)
        .windowToolbarStyle(.unified)
        .commands { Menus(app: app) }

        Settings {
            SettingsView().environment(app)
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationDidFinishLaunching(_ notification: Notification) { AppModel.shared.applyAppearance() }
}

private struct Menus: Commands {
    let app: AppModel
    @FocusedValue(\.window) private var window

    private var reading: Bool { window?.route.area == .bible }
    private var verses: [Int] { reading ? window?.selection ?? [] : [] }

    var body: some Commands {
        CommandGroup(replacing: .printItem) {
            Button("Print Chapter…") { if let window { ReaderPage.print(app, window.chapter, in: window.page?.window ?? NSApp.keyWindow) } }
                .keyboardShortcut("p").disabled(!reading)
        }
        CommandGroup(after: .newItem) {
            Button("New Note") { window?.newNote(on: verses) }.keyboardShortcut("n", modifiers: [.command, .shift]).disabled(window == nil)
        }
        CommandGroup(replacing: .textEditing) {
            Button("Find in Chapter") { find(.showFindInterface) }.keyboardShortcut("f").disabled(!reading)
            Button("Find Next") { find(.nextMatch) }.keyboardShortcut("g").disabled(!reading)
            Button("Find Previous") { find(.previousMatch) }.keyboardShortcut("g", modifiers: [.command, .shift]).disabled(!reading)
            Button("Search the Bible") { window?.searching = true }.keyboardShortcut("f", modifiers: [.command, .option]).disabled(window == nil)
        }
        SidebarCommands()
        CommandGroup(before: .sidebar) {
            Button("Larger Text") { resizeText(app, 1) }.keyboardShortcut("+")
            Button("Smaller Text") { resizeText(app, -1) }.keyboardShortcut("-")
            Button("Actual Size") { app.style.fontSize = ReaderStyle().fontSize }.keyboardShortcut("0")
            Divider()
            Toggle("Paragraphs", isOn: Binding(get: { app.style.layout == .paragraphs }, set: { app.style.layout = $0 ? .paragraphs : .verses }))
            Toggle("Strong's Numbers", isOn: Binding(get: { app.style.strongs }, set: { app.style.strongs = $0 }))
            Toggle("Words of Christ in Red", isOn: Binding(get: { app.style.redLetters }, set: { app.style.redLetters = $0 }))
            Divider()
            Button(window?.showInspector == true ? "Hide Inspector" : "Show Inspector") { window?.showInspector.toggle() }
                .keyboardShortcut("i", modifiers: [.command, .option]).disabled(window?.route.area.hasInspector != true)
        }
        CommandMenu("Go") {
            Button("Back") { window?.goBack() }.keyboardShortcut("[").disabled(window?.canGoBack != true)
            Button("Forward") { window?.goForward() }.keyboardShortcut("]").disabled(window?.canGoForward != true)
            Divider()
            Button("Go to Passage…") { window?.showPassagePicker = true }.keyboardShortcut("l").disabled(window == nil)
            Button("Listen to Chapter") { window?.listen() }.keyboardShortcut("l", modifiers: [.command, .shift]).disabled(!reading)
            Button("Next Chapter") { window?.turnPage(1) }.keyboardShortcut(.rightArrow, modifiers: [.command, .option]).disabled(!reading)
            Button("Previous Chapter") { window?.turnPage(-1) }.keyboardShortcut(.leftArrow, modifiers: [.command, .option]).disabled(!reading)
            Divider()
            ForEach(Array((Area.reading + Area.study).enumerated()), id: \.element) { i, a in
                Button(a.title) { window?.open(a) }.keyboardShortcut(KeyEquivalent(Character("\(i + 1)"))).disabled(window == nil)
            }
            Divider()
            ForEach(Area.explore + Area.mine) { a in Button(a.title) { window?.open(a) }.disabled(window == nil) }
        }
        CommandMenu("Verse") {
            Group {
                Button(!verses.isEmpty && verses.allSatisfy(app.bookmarkedVerses.contains) ? "Remove Bookmark" : "Bookmark") { app.toggleBookmarks(verses, undo: undo) }
                    .keyboardShortcut("d")
                Menu("Highlight") {
                    ForEach(Highlight.names.indices, id: \.self) { i in
                        Button(Highlight.names[i]) { app.highlight(verses, i, undo: undo) }
                            .keyboardShortcut(KeyEquivalent(Character("\(i + 1)")), modifiers: [.command, .control])
                    }
                    Divider()
                    Button("Remove Highlight") { app.highlight(verses, nil, undo: undo) }.keyboardShortcut("0", modifiers: [.command, .control])
                }
                Button("Copy with Reference") { app.copyVerses(verses) }.keyboardShortcut("c", modifiers: [.command, .shift])
                Divider()
                ForEach(InspectorTab.allCases.filter { $0 != .study }) { t in Button(t.title) { window?.inspect(t) } }
                Button("Ask About This Verse") { window?.go(.ask(verse: verses.first)) }
            }
            .disabled(verses.isEmpty)
            Divider()
            Button("Next Verse") { window?.stepVerse(1) }.keyboardShortcut(.downArrow, modifiers: [.command, .option]).disabled(!reading)
            Button("Previous Verse") { window?.stepVerse(-1) }.keyboardShortcut(.upArrow, modifiers: [.command, .option]).disabled(!reading)
        }
    }

    private var undo: UndoManager? { window?.page?.window?.undoManager }

    private func find(_ action: NSTextFinder.Action) {
        guard let page = window?.page else { return }
        page.window?.makeFirstResponder(page)
        let item = NSMenuItem()
        item.tag = action.rawValue
        page.performTextFinderAction(item)
    }
}

// MARK: - Settings

struct SettingsView: View {
    var body: some View {
        TabView {
            ReadingSettings().tabItem { Label("Reading", systemImage: "book") }
            AppearanceSettings().tabItem { Label("Appearance", systemImage: "paintpalette") }
            Form { Section { ModelSetup(compact: true) } footer: { Text("Models run on this Mac. Your questions never leave it.") } }
                .formStyle(.grouped).tabItem { Label("Assistant", systemImage: "sparkles") }
            Credits().tabItem { Label("Credits", systemImage: "info.circle") }
        }
        .frame(width: 560, height: 560)
    }
}

private struct ReadingSettings: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        Form {
            Section {
                Text("For God so loved the world, that he gave his only begotten Son")
                    .font(Font(app.style.nsFont() as CTFont)).lineSpacing(app.style.fontSize * (app.style.lineHeight - 1.2))
                    .foregroundStyle(Color(nsColor: app.style.inkColor))
                    .padding(12).frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(nsColor: app.style.pageColor), in: .rect(cornerRadius: 8))
            }
            Section("Type") {
                FontPicker(font: $app.style.font)
                slider("Size", $app.style.fontSize, ReaderStyle.fontSizes, "\(Int(app.style.fontSize)) pt")
                slider("Weight", $app.style.weight, 200...800, "\(Int(app.style.weight))")
                slider("Line spacing", $app.style.lineHeight, 1.2...2.4, app.style.lineHeight.formatted(.number.precision(.fractionLength(1))))
                slider("Letter spacing", $app.style.letterSpacing, -0.5...3, app.style.letterSpacing.formatted(.number.precision(.fractionLength(1))))
                slider("Column width", $app.style.textWidth, 420...1100, "\(Int(app.style.textWidth))")
            }
            Section("Page") {
                Picker("Layout", selection: $app.style.layout) {
                    Text("Verse by verse").tag(ReaderStyle.Layout.verses)
                    Text("Paragraphs").tag(ReaderStyle.Layout.paragraphs)
                }
                if app.style.layout == .verses { slider("Space between verses", $app.style.verseSpacing, 0...24, "\(Int(app.style.verseSpacing))") }
                Toggle("Verse numbers", isOn: $app.style.verseNumbers)
                Toggle("Large chapter number", isOn: $app.style.dropCap)
                Toggle("Words of Christ in red", isOn: $app.style.redLetters)
                Toggle("Italics for words the translators added", isOn: $app.style.italics)
                Toggle("Strong's numbers", isOn: $app.style.strongs)
                Toggle("Justify text", isOn: $app.style.justify)
                Toggle("Hyphenate", isOn: $app.style.hyphenate)
            }
            Section("Hebrew & Greek") {
                slider("Size", $app.style.originalSize, 16...44, "\(Int(app.style.originalSize)) pt")
                Toggle("Show pronunciation", isOn: $app.style.pronunciation)
            }
            Button("Restore Defaults") {
                var s = ReaderStyle()
                s.palette = app.style.palette
                s.appearance = app.style.appearance
                app.style = s
            }
        }
        .formStyle(.grouped)
    }

    private func slider(_ title: String, _ value: Binding<Double>, _ range: ClosedRange<Double>, _ shown: String) -> some View {
        LabeledContent(title) {
            HStack {
                Slider(value: value, in: range).accessibilityLabel(title)
                Text(shown).monospacedDigit().foregroundStyle(.secondary).frame(width: 48, alignment: .trailing)
            }
            .frame(width: 280)
        }
    }
}

private struct AppearanceSettings: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        Form {
            Picker("Appearance", selection: $app.style.appearance) { ForEach(ReaderStyle.Appearance.allCases) { Text($0.name).tag($0) } }
                .pickerStyle(.segmented)
            Toggle("Pure black page in dark mode", isOn: $app.style.pureBlack)
            Section("Page colors") { PalettePicker(palette: $app.style.palette) }
        }
        .formStyle(.grouped)
    }
}

private struct Credits: View {
    private static let list: [(String, String)] = [
        ("King James Version", "Public domain."),
        ("Hebrew Old Testament, Greek New Testament, word-by-word translation, lexicons and Bible places", "STEP Bible (STEPBible.org), data by Tyndale House Cambridge. Licensed CC BY 4.0. The Greek shown is the Textus Receptus wording that underlies the KJV."),
        ("Cross references", "OpenBible.info, CC BY."),
        ("Strong's numbers on KJV words", "Public domain KJV Strong's tagging, aligned from github.com/kaiserlik/kjv."),
        ("Words of Christ in red", "Public domain red-letter markup from the eBible.org KJV, via github.com/seven1m/open-bibles."),
        ("Comparison versions", "Berean Standard Bible (2023) and American Standard Version (1901), both public domain."),
        ("Timeline", "Dates from Theographic Bible Metadata by Robert Rouse, CC BY-SA 4.0, following Ussher's chronology. Eras, prophets, book dates and journeys compiled for this app."),
        ("Webster's 1828 dictionary", "Noah Webster's American Dictionary of the English Language, public domain. Parsed edition from github.com/kayson-argyle/websters_1828."),
        ("Study assistant", "Google LiteRT-LM (Apache 2.0) running Qwen models by Alibaba (Apache 2.0) from Hugging Face, or Apple Intelligence."),
        ("Place locations", "Based on OpenBible.info geocoding, via STEPBible TIPNR (CC BY 4.0)."),
        ("Maps", "Apple Maps."),
        ("Audio", "Chapters read by the voices Heart, Michael and George of the Kokoro speech model (Apache 2.0), downloaded in the app."),
        ("Fonts", "IM Fell English, Texturina, Literata, Lora, EB Garamond, Crimson Pro, Nunito, Inter and Atkinson Hyperlegible, all under the SIL Open Font License."),
    ]

    var body: some View {
        Form {
            Section { Text("Everything works offline except the map and downloading a voice or a model for the assistant.") }
            ForEach(Self.list, id: \.0) { item in
                VStack(alignment: .leading, spacing: 3) {
                    Text(item.0).font(.headline)
                    Text(item.1).foregroundStyle(.secondary).textSelection(.enabled)
                }
            }
        }
        .formStyle(.grouped)
    }
}
