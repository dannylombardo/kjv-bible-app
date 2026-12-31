import KJVCore
import SwiftUI

/// The player under the page while a chapter is read aloud.
struct ListenBar: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    var body: some View {
        @Bindable var narrator = app.narrator
        HStack(spacing: 12) {
            Button(action: show) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(narrator.chapter.map(app.bible.label) ?? "").font(.headline)
                    Text(detail).font(.caption).monospacedDigit().foregroundStyle(.secondary).lineLimit(2)
                }
            }
            .buttonStyle(.plain)
            .help("Show the Verse Being Read")
            let ready = narrator.length > 0
            if ready { button("Previous Verse", "backward.end.fill") { narrator.step(-1) } }
            Button { narrator.toggle() } label: {
                Image(systemName: main.symbol).font(.system(size: 15, weight: .semibold)).frame(width: 34, height: 34)
                    .foregroundStyle(.white).background(.tint, in: .circle)
            }
            .buttonStyle(.plain)
            .help(main.name)
            .accessibilityLabel(main.name)
            if ready {
                button("Next Verse", "forward.end.fill") { narrator.step(1) }
                Slider(value: Binding(get: { narrator.time }, set: { narrator.seek($0) }), in: 0...narrator.length)
                    .controlSize(.small)
                    .accessibilityLabel("Position in the Chapter")
            } else {
                Spacer(minLength: 0)
            }
            Button("\(narrator.voice.name) \(times(narrator.speed))") { narrator.choosing.toggle() }
                .monospacedDigit()
                .help("Voice and Speed")
                .popover(isPresented: $narrator.choosing, arrowEdge: .top) { VoicePopover() }
            button("Stop Reading Aloud", "xmark") { narrator.stop() }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(.bar)
    }

    private var detail: String {
        let n = app.narrator
        return switch n.state {
        case .failed: n.problem
        case .loading: "Opening the recording…"
        default: "Verse \(n.verse) · \(clock(n.time)) of \(clock(n.length))"
        }
    }

    private var main: (name: String, symbol: String) {
        switch app.narrator.state {
        case .playing: ("Pause", "pause.fill")
        case .loading: ("Cancel", "stop.fill")
        case .failed: ("Try Again", "arrow.clockwise")
        default: ("Play", "play.fill")
        }
    }

    private func button(_ name: String, _ symbol: String, _ action: @escaping () -> Void) -> some View {
        Button(action: action) { Label(name, systemImage: symbol).labelStyle(.iconOnly) }.buttonStyle(.borderless).help(name)
    }

    private func show() {
        if let c = app.narrator.chapter { window.show(.read(verseID(c.book, c.chapter, app.narrator.verse))) }
    }

    private func clock(_ seconds: Double) -> String { String(format: "%d:%02d", Int(seconds) / 60, Int(seconds) % 60) }
}

private func times(_ speed: Double) -> String { String(format: "%g×", speed) }

private struct VoicePopover: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        let narrator = app.narrator
        VStack(alignment: .leading, spacing: 14) {
            ForEach(Voice.allCases) { VoiceRow(voice: $0) }
            Text("Each voice is downloaded once and then works offline.").font(.caption).foregroundStyle(.secondary)
            Divider()
            HStack {
                Text("Speed")
                Button { narrator.setSpeed(narrator.speed - 0.1) } label: { Label("Slower", systemImage: "tortoise") }
                Slider(value: Binding(get: { narrator.speed }, set: { narrator.setSpeed($0) }), in: Narrator.speeds).accessibilityLabel("Reading Speed")
                Button { narrator.setSpeed(narrator.speed + 0.1) } label: { Label("Faster", systemImage: "hare") }
                Text(times(narrator.speed)).monospacedDigit().frame(width: 38, alignment: .trailing)
            }
            .labelStyle(.iconOnly)
            .buttonStyle(.borderless)
        }
        .padding(16)
        .frame(width: 340)
    }
}

/// One voice: pick it once it is here, or download it.
private struct VoiceRow: View {
    @Environment(AppModel.self) private var app
    let voice: Voice

    var body: some View {
        let narrator = app.narrator
        let ready = narrator.installed.contains(voice)
        let chosen = ready && narrator.voice == voice
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 8) {
                Button { narrator.voice = voice } label: {
                    HStack(spacing: 8) {
                        Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                            .foregroundStyle(chosen ? AnyShapeStyle(.tint) : AnyShapeStyle(.tertiary)).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(voice.name)
                            Text(voice.about).font(.caption).foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .disabled(!ready)
                .accessibilityAddTraits(chosen ? .isSelected : [])
                if ready {
                    Button { narrator.delete(voice) } label: { Label("Delete \(voice.name)", systemImage: "trash").labelStyle(.iconOnly) }
                        .buttonStyle(.borderless).help("Delete \(voice.name)")
                } else if narrator.downloads[voice] == nil {
                    Button("Download (\(voice.megabytes) MB)") { narrator.download(voice) }.accessibilityLabel("Download \(voice.name), \(voice.megabytes) megabytes")
                } else if narrator.canCancel(voice) {
                    Button("Cancel") { narrator.cancelDownload(voice) }
                }
            }
            if let done = narrator.downloads[voice] {
                HStack {
                    ProgressView(value: done)
                    Text(done, format: .percent.precision(.fractionLength(0))).font(.caption).monospacedDigit()
                }
            }
            if let p = narrator.downloadProblems[voice] { Text(p).font(.caption).foregroundStyle(.orange).fixedSize(horizontal: false, vertical: true) }
        }
    }
}
