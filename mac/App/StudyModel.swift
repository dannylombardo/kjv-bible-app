import Foundation
import LiteRTLM
#if canImport(FoundationModels)
import FoundationModels
#endif

/// Something that can answer a prompt a piece at a time.
protocol StudyModel: AnyObject, Sendable {
    /// `history` alternates questions and answers, oldest first. The stream gives pieces to add to the answer.
    func answer(system: String, history: [String], prompt: String) -> AsyncThrowingStream<String, Error>
}

/// A downloaded Qwen model, run on this Mac by LiteRT-LM, the engine the phone apps use.
actor DownloadedModel: StudyModel {
    private let path: String
    private let cache: String
    private var engine: Engine?

    init(path: String, cache: String) {
        self.path = path
        self.cache = cache
    }

    private func ready() async throws -> Engine {
        if let engine { return engine }
        try FileManager.default.createDirectory(atPath: cache, withIntermediateDirectories: true)
        func load(_ backend: Backend) async throws -> Engine {
            let e = Engine(engineConfig: try EngineConfig(modelPath: path, backend: backend, cacheDir: cache))
            try await e.initialize()
            return e
        }
        let made: Engine
        // The processor is slower but works on every Mac.
        do { made = try await load(.gpu) } catch { made = try await load(.cpu()) }
        engine = made
        return made
    }

    nonisolated func answer(system: String, history: [String], prompt: String) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { out in
            let task = Task.detached(priority: .userInitiated) {
                do {
                    let engine = try await self.ready()
                    let conversation = try await engine.createConversation(with: ConversationConfig(
                        systemMessage: Message(system, role: .system),
                        initialMessages: history.enumerated().map { Message($1, role: $0 % 2 == 0 ? .user : .model) },
                        samplerConfig: try SamplerConfig(topK: 40, topP: 0.9, temperature: 0.4),
                        thinkingConfig: ThinkingConfig(enableThinking: false)))
                    defer { conversation.close() }
                    for try await piece in conversation.sendMessageStream(Message(prompt)) {
                        if Task.isCancelled { break }
                        out.yield(piece.toString)
                    }
                    out.finish()
                } catch {
                    out.finish(throwing: error)
                }
            }
            out.onTermination = { _ in task.cancel() }
        }
    }
}

/// The model built into macOS 26 on Macs with Apple Intelligence. Nothing to download.
enum AppleModel {
    static var isAvailable: Bool {
        #if canImport(FoundationModels)
        if #available(macOS 26, *) { return SystemLanguageModel.default.isAvailable }
        #endif
        return false
    }

    static func make() -> StudyModel? {
        #if canImport(FoundationModels)
        if #available(macOS 26, *), isAvailable { return AppleSession() }
        #endif
        return nil
    }
}

#if canImport(FoundationModels)
@available(macOS 26, *)
private final class AppleSession: StudyModel {
    func answer(system: String, history: [String], prompt: String) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { out in
            let task = Task {
                do {
                    let session = LanguageModelSession(instructions: system)
                    // This model reads less at once than the others, so it gets only the last exchange, shortened.
                    let earlier = history.suffix(2).map { String($0.suffix(500)) }.joined(separator: "\n")
                    var sent = 0
                    for try await part in session.streamResponse(to: earlier.isEmpty ? prompt : "Earlier:\n\(earlier)\n\n\(prompt)") {
                        let text = part.content
                        if text.count > sent {
                            out.yield(String(text.dropFirst(sent)))
                            sent = text.count
                        }
                    }
                    out.finish()
                } catch {
                    out.finish(throwing: error)
                }
            }
            out.onTermination = { _ in task.cancel() }
        }
    }
}
#endif
