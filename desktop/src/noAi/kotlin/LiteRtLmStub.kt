// Only used with -PnoAi (builds without Google Maven): the LiteRT-LM API shape, failing at load time.
@file:Suppress("unused", "UNUSED_PARAMETER", "PackageDirectoryMismatch")

package com.google.ai.edge.litertlm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

sealed class Backend {
    class CPU : Backend()
    class GPU : Backend()
}

class EngineConfig(val modelPath: String, val backend: Backend, val cacheDir: String? = null)

class Engine(config: EngineConfig) : AutoCloseable {
    fun initialize(): Unit = throw UnsupportedOperationException("This build has no on-device AI runtime.")
    fun createConversation(config: ConversationConfig): Conversation = Conversation()
    override fun close() {}
}

class Conversation : AutoCloseable {
    fun sendMessageAsync(text: String): Flow<Message> = emptyFlow()
    override fun close() {}
}

class Contents private constructor(val text: String) {
    companion object {
        fun of(text: String) = Contents(text)
    }
}

class Message private constructor(val text: String) {
    override fun toString() = text

    companion object {
        fun user(text: String) = Message(text)
        fun model(text: String) = Message(text)
    }
}

class SamplerConfig(val topK: Int, val topP: Double, val temperature: Double)
class ThinkingConfig(val enableThinking: Boolean)
class ConversationConfig(
    val systemInstruction: Contents? = null,
    val initialMessages: List<Message> = emptyList(),
    val samplerConfig: SamplerConfig? = null,
    val thinkingConfig: ThinkingConfig? = null,
)
