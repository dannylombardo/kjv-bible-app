import Foundation
// Only this name: the shared code also has its own Engine, Message and so on, which would clash with LiteRT-LM's.
import protocol KjvShared.StudyModelRuntime
import LiteRTLM

/// Runs the study assistant's model with LiteRT-LM, the same engine and model files as the Android app.
/// Kotlin calls this from background threads; `lock` guards the state, and one question runs at a time.
final class LiteRtRuntime: StudyModelRuntime {
    private let lock = NSLock()
    private var engine: Engine?
    private var answering: Task<Void, Never>?

    func load(modelPath: String, gpu: Bool, cacheDir: String, onDone: @escaping (String?) -> Void) {
        unload()
        Task.detached(priority: .userInitiated) {
            do {
                let config = try EngineConfig(modelPath: modelPath, backend: gpu ? .gpu : .cpu(), cacheDir: cacheDir)
                let engine = Engine(engineConfig: config)
                try await engine.initialize()
                self.lock.withLock { self.engine = engine }
                onDone(nil)
            } catch {
                onDone(error.localizedDescription)
            }
        }
    }

    func ask(
        system: String, history: [String], prompt: String, topK: Int32, topP: Double, temperature: Double,
        onText: @escaping (String) -> Void, onDone: @escaping (String?) -> Void
    ) {
        let (engine, previous) = lock.withLock { (self.engine, self.answering) }
        guard let engine else { return onDone("The model is not loaded.") }
        let task = Task.detached(priority: .userInitiated) {
            // The engine holds one conversation at a time, so let a stopped answer finish closing first.
            await previous?.value
            do {
                let conversation = try await engine.createConversation(
                    with: ConversationConfig(
                        systemMessage: Message(system, role: .system),
                        initialMessages: history.enumerated().map { Message($1, role: $0 % 2 == 0 ? .user : .model) },
                        samplerConfig: try SamplerConfig(topK: Int(topK), topP: Float(topP), temperature: Float(temperature)),
                        thinkingConfig: ThinkingConfig(enableThinking: false)))
                defer { conversation.close() }
                for try await piece in conversation.sendMessageStream(Message(prompt)) {
                    if Task.isCancelled { break }
                    onText(piece.toString)
                }
                onDone(nil)
            } catch {
                onDone(error.localizedDescription)
            }
        }
        lock.withLock { answering = task }
    }

    func cancel() {
        lock.withLock { answering }?.cancel()
    }

    func unload() {
        cancel()
        lock.withLock { engine = nil }
    }
}
