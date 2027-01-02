import KJVCore
import Observation
import SwiftUI

/// The study assistant: which model answers, downloading one, and the conversation.
@MainActor @Observable
final class Assistant {
    enum Choice: String, CaseIterable, Identifiable {
        case apple, standard, large
        var id: String { rawValue }

        var title: String {
            switch self {
            case .apple: "Apple Intelligence"
            case .standard: "Standard"
            case .large: "Large"
            }
        }
        var about: String {
            switch self {
            case .apple: "Built into this Mac. Nothing to download."
            case .standard: "Qwen3 1.7B, a 932 MB download. Quick answers on any Mac."
            case .large: "Qwen3.5 4B, a 2.7 GB download. Better answers, for Macs with 16 GB of memory or more."
            }
        }
        var url: URL? {
            switch self {
            case .apple: nil
            case .standard: URL(string: "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm")
            case .large: URL(string: "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm")
            }
        }
    }

    struct Exchange: Identifiable {
        let id = UUID()
        let question: String
        let verse: Int?
        var raw = ""
        var grounding: Grounding?
        var problem: String?
        var done = false

        /// The answer without anything the model thought aloud first.
        var answer: String {
            var s = raw
            if let end = s.range(of: "</think>") { s = String(s[end.upperBound...]) } else if s.contains("<think>") { s = "" }
            return s.trimmed
        }
    }

    private(set) var exchanges: [Exchange] = []
    private(set) var downloading: Choice?
    private(set) var progress = 0.0
    private(set) var installed: Set<Choice> = []
    var downloadProblem: String?
    var choice: Choice { didSet { app.defaults.set(choice.rawValue, forKey: "model"); model = nil } }

    @ObservationIgnored private unowned let app: AppModel
    @ObservationIgnored private var model: StudyModel?
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var download: Download?

    init(_ app: AppModel) {
        self.app = app
        choice = app.defaults.string(forKey: "model").flatMap(Choice.init) ?? (AppleModel.isAvailable ? .apple : .standard)
        refresh()
    }

    var isReady: Bool { installed.contains(choice) }
    var isAnswering: Bool { exchanges.last.map { !$0.done } ?? false }
    var choices: [Choice] { AppleModel.isAvailable ? Choice.allCases : [.standard, .large] }

    private var folder: URL { app.folder.appending(path: "Models", directoryHint: .isDirectory) }
    private func file(_ c: Choice) -> URL? { c.url.map { folder.appending(path: $0.lastPathComponent) } }

    private func refresh() {
        installed = Set(Choice.allCases.filter { c in
            c == .apple ? AppleModel.isAvailable : FileManager.default.fileExists(atPath: file(c)!.path(percentEncoded: false))
        })
    }

    // MARK: Downloading

    func startDownload(_ c: Choice) {
        guard downloading == nil, let url = c.url, let to = file(c) else { return }
        downloading = c
        progress = 0
        downloadProblem = nil
        download = Download(url, to: to) { [weak self] p in
            self?.progress = p
        } onDone: { [weak self] error in
            guard let self else { return }
            downloading = nil
            download = nil
            downloadProblem = error?.localizedDescription
            refresh()
            if error == nil { choice = c }
        }
    }

    func cancelDownload() {
        download?.cancel()
        download = nil
        downloading = nil
    }

    func delete(_ c: Choice) {
        if c == choice { stop(); model = nil }
        if let f = file(c) { try? FileManager.default.removeItem(at: f) }
        refresh()
    }

    // MARK: Asking

    private func engine() -> StudyModel? {
        if let model { return model }
        if choice == .apple { model = AppleModel.make() }
        else if isReady, let f = file(choice) {
            model = DownloadedModel(path: f.path(percentEncoded: false), cache: folder.appending(path: "cache").path(percentEncoded: false))
        }
        return model
    }

    func ask(_ question: String, about verse: Int?) {
        guard !isAnswering, let engine = engine() else { return }
        let history = exchanges.filter { $0.done && $0.problem == nil && !$0.answer.isEmpty }.suffix(2).flatMap { [$0.question, $0.answer] }
        exchanges.append(Exchange(question: question, verse: verse))
        let i = exchanges.count - 1
        let bible = app.bible
        work = Task {
            let (g, prompt) = await Task.detached {
                let g = bible.ground(question, about: verse)
                return (g, bible.prompt(question, about: verse, g))
            }.value
            exchanges[i].grounding = g
            do {
                for try await piece in engine.answer(system: Bible.assistantInstructions, history: history, prompt: prompt) { exchanges[i].raw += piece }
                if exchanges[i].answer.isEmpty && !Task.isCancelled { exchanges[i].problem = "No answer came back. Try asking another way." }
            } catch {
                exchanges[i].problem = choice == .apple
                    ? "Apple Intelligence couldn't answer that (\(error.localizedDescription)). The Standard model may do better; choose it in Settings."
                    : "The model couldn't answer: \(error.localizedDescription)"
            }
            exchanges[i].done = true
        }
    }

    func stop() { work?.cancel() }

    func clear() {
        stop()
        if !isAnswering { exchanges = [] }
    }
}

/// One large file, with progress.
final class Download: NSObject, URLSessionDownloadDelegate {
    private let target: URL
    private let onProgress: @MainActor (Double) -> Void
    private let onDone: @MainActor (Error?) -> Void
    private var session: URLSession!
    private var moved = false
    private var cancelled = false
    private var failed = 0
    private var resume: Data?

    /// Seconds to wait before each new try when the connection drops.
    private static let waits = [1.0, 2, 5, 10, 20, 30]

    @MainActor
    init(_ url: URL, to target: URL, onProgress: @escaping @MainActor (Double) -> Void, onDone: @escaping @MainActor (Error?) -> Void) {
        self.target = target
        self.onProgress = onProgress
        self.onDone = onDone
        super.init()
        session = URLSession(configuration: .default, delegate: self, delegateQueue: .main)
        session.downloadTask(with: url).resume()
    }

    func cancel() {
        cancelled = true
        session.invalidateAndCancel()
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData: Int64, totalBytesWritten done: Int64, totalBytesExpectedToWrite total: Int64) {
        failed = 0
        if total > 0 { MainActor.assumeIsolated { onProgress(Double(done) / Double(total)) } }
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        // 206 when it carried on after the connection dropped.
        guard let code = (downloadTask.response as? HTTPURLResponse)?.statusCode, code == 200 || code == 206 else { return }
        do {
            try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? FileManager.default.removeItem(at: target)
            try FileManager.default.moveItem(at: location, to: target)
            moved = true
        } catch {
            MainActor.assumeIsolated { onDone(error) }
            cancelled = true
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        // Only tries that bring nothing count, so a poor connection still gets there in the end.
        if !cancelled, let error = error as? URLError, let rest = error.downloadTaskResumeData ?? (failed > 0 ? resume : nil), failed < Self.waits.count {
            resume = rest
            DispatchQueue.main.asyncAfter(deadline: .now() + Self.waits[failed]) { [self] in
                if !cancelled { session.downloadTask(withResumeData: rest).resume() }
            }
            failed += 1
            return
        }
        session.finishTasksAndInvalidate()
        if cancelled { return }
        let problem = error ?? (moved ? nil : URLError(.badServerResponse))
        MainActor.assumeIsolated { onDone(problem) }
    }
}

// MARK: - Screen

struct AskView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let verse: Int?
    @State private var text = ""
    @FocusState private var typing: Bool

    private static let examples = ["What does the Bible say about prayer?", "Who was Melchizedek?", "What does “charity” mean in 1 Corinthians 13?", "Why do modern versions leave out Acts 8:37?"]

    var body: some View {
        let assistant = app.assistant
        VStack(spacing: 0) {
            if !assistant.isReady && assistant.exchanges.isEmpty {
                ScrollView { ModelSetup().padding(40).frame(maxWidth: 620).frame(maxWidth: .infinity) }
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 28) {
                            if assistant.exchanges.isEmpty { examples }
                            ForEach(assistant.exchanges) { ExchangeView(exchange: $0) }
                            Color.clear.frame(height: 1).id("end")
                        }
                        .padding(30)
                        .frame(maxWidth: 760, alignment: .leading)
                        .frame(maxWidth: .infinity)
                    }
                    .defaultScrollAnchor(.bottom)
                    .onChange(of: assistant.exchanges.count) { withAnimation { proxy.scrollTo("end") } }
                }
                Divider()
                field
            }
        }
        .toolbar {
            ToolbarItem {
                Button { assistant.clear() } label: { Label("New Conversation", systemImage: "square.and.pencil") }
                    .disabled(assistant.exchanges.isEmpty || assistant.isAnswering).help("New Conversation")
            }
        }
        .onAppear { typing = true }
    }

    private var examples: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(verse.map { "Ask about \(app.bible.label($0))" } ?? "Ask About the Bible").font(.title.weight(.semibold))
            if let v = verse.flatMap({ app.bible.versesInOrder([$0]).first }) {
                Text(v.text).font(.system(size: 16, design: .serif)).lineSpacing(3)
            }
            Text("Answers are written on this Mac from KJV verses the app looks up. The assistant can make mistakes, so check it against the Bible.").foregroundStyle(.secondary)
            ForEach(verse == nil ? Self.examples : ["What does this verse mean?", "What is the setting of this verse?", "How do modern versions change this verse?"], id: \.self) { q in
                Button(q) { app.assistant.ask(q, about: verse) }.buttonStyle(.reference)
            }
        }
    }

    private var field: some View {
        HStack(alignment: .bottom, spacing: 10) {
            TextField(verse.map { "Ask about \(app.bible.label($0))" } ?? "Ask a question", text: $text, axis: .vertical)
                .textFieldStyle(.plain).lineLimit(1...6).font(.system(size: 14)).focused($typing)
                .onSubmit(send)
                .padding(.horizontal, 12).padding(.vertical, 9)
                .background(.quaternary.opacity(0.6), in: .rect(cornerRadius: 10))
            if app.assistant.isAnswering {
                Button { app.assistant.stop() } label: { Image(systemName: "stop.circle.fill").font(.title) }.accessibilityLabel("Stop")
            } else {
                Button(action: send) { Image(systemName: "arrow.up.circle.fill").font(.title) }.disabled(text.trimmed.isEmpty).accessibilityLabel("Ask")
            }
        }
        .buttonStyle(.borderless)
        .padding(14)
        .frame(maxWidth: 760)
    }

    private func send() {
        let q = text.trimmed
        guard !q.isEmpty, !app.assistant.isAnswering else { return }
        app.assistant.ask(q, about: verse)
        text = ""
    }
}

private struct ExchangeView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let exchange: Assistant.Exchange

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(exchange.question).font(.title3.weight(.semibold)).textSelection(.enabled)
            if !exchange.answer.isEmpty {
                Text(linkified(exchange.answer, app.bible, markdown: true)).font(.system(size: 15)).lineSpacing(4).textSelection(.enabled)
            } else if !exchange.done {
                HStack(spacing: 8) { ProgressView().controlSize(.small); Text("Reading the verses…").foregroundStyle(.secondary) }
            }
            if let p = exchange.problem { Label(p, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) }
            if let g = exchange.grounding, exchange.done {
                Flow {
                    ForEach(g.verses) { v in Button(app.bible.label(v.id)) { window.read(v.id) } }
                    ForEach(g.places) { p in Button { window.go(.atlas(passage: nil, place: p.id)) } label: { Label(p.name, systemImage: "mappin") } }
                    ForEach(g.strongs, id: \.self) { s in Button("Strong's \(strongLabel(s))") { window.go(.strongs(s)) } }
                    ForEach(g.words, id: \.self) { w in Button("Webster's: \(w)") { window.go(.dictionary(w)) } }
                }
                .controlSize(.small)
            }
        }
    }
}

/// Choosing and downloading a model, on the Ask screen and in Settings.
struct ModelSetup: View {
    @Environment(AppModel.self) private var app
    var compact = false

    var body: some View {
        let assistant = app.assistant
        VStack(alignment: .leading, spacing: 18) {
            if !compact {
                Text("Study Assistant").font(.title.weight(.semibold))
                Text("Ask questions in plain English and get answers from the KJV. Everything runs on this Mac: your questions never leave it. Choose a model to download once.")
                    .foregroundStyle(.secondary)
            }
            ForEach(assistant.choices) { c in
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: assistant.choice == c && assistant.installed.contains(c) ? "checkmark.circle.fill" : "circle")
                        .foregroundStyle(assistant.choice == c && assistant.installed.contains(c) ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary)).font(.title3)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(c.title).font(.headline)
                        Text(c.about).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                        if assistant.downloading == c {
                            HStack {
                                ProgressView(value: assistant.progress)
                                Text(assistant.progress, format: .percent.precision(.fractionLength(0))).monospacedDigit()
                                Button("Cancel") { assistant.cancelDownload() }
                            }
                        }
                    }
                    Spacer()
                    if assistant.installed.contains(c) {
                        if assistant.choice == c { Text("In Use").foregroundStyle(.secondary) } else { Button("Use") { assistant.choice = c } }
                        if c != .apple { Button("Delete", role: .destructive) { assistant.delete(c) }.disabled(assistant.isAnswering) }
                    } else if assistant.downloading == nil {
                        Button("Download") { assistant.startDownload(c) }
                    }
                }
            }
            if let p = assistant.downloadProblem { Label(p, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) }
        }
    }
}
