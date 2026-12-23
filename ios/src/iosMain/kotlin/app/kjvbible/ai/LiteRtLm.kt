// The LiteRT-LM calls the shared Assistant.kt makes, passed on to the Swift runtime (see StudyModel.kt).
@file:Suppress("PackageDirectoryMismatch")

package com.google.ai.edge.litertlm

import app.kjvbible.ai.StudyModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.runBlocking

private fun runtime() = StudyModel.runtime ?: error("This build has no on-device model runtime.")

sealed class Backend {
    class CPU : Backend() { override fun toString() = "CPU" }
    class GPU : Backend() { override fun toString() = "GPU" }
}

class EngineConfig(val modelPath: String, val backend: Backend, val cacheDir: String)

class Engine(private val config: EngineConfig) : AutoCloseable {
    /** Takes several seconds; called from a background thread. */
    fun initialize() {
        val done = CompletableDeferred<String?>()
        runtime().load(config.modelPath, config.backend is Backend.GPU, config.cacheDir) { done.complete(it) }
        runBlocking { done.await() }?.let { error(it) }
    }

    fun createConversation(config: ConversationConfig) = Conversation(config)
    override fun close() = runtime().unload()
}

class Conversation internal constructor(private val config: ConversationConfig) : AutoCloseable {
    fun sendMessageAsync(text: String): Flow<Message> = callbackFlow {
        runtime().ask(
            system = config.systemInstruction.text,
            history = config.initialMessages.map { it.toString() },
            prompt = text,
            topK = config.samplerConfig.topK,
            topP = config.samplerConfig.topP,
            temperature = config.samplerConfig.temperature,
            onText = { trySend(Message.model(it)) },
            onDone = { error -> close(error?.let { IllegalStateException(it) }) },
        )
        awaitClose { runtime().cancel() }
    }.buffer(Channel.UNLIMITED)

    override fun close() {}
}

class Contents private constructor(internal val text: String) {
    companion object {
        fun of(text: String) = Contents(text)
    }
}

class Message private constructor(private val text: String) {
    override fun toString() = text

    companion object {
        fun user(text: String) = Message(text)
        fun model(text: String) = Message(text)
    }
}

class SamplerConfig(val topK: Int, val topP: Double, val temperature: Double)

/** Always off: the Swift side turns thinking off for every question. */
class ThinkingConfig(@Suppress("UNUSED_PARAMETER") enableThinking: Boolean)

class ConversationConfig(
    val systemInstruction: Contents,
    val initialMessages: List<Message>,
    val samplerConfig: SamplerConfig,
    @Suppress("UNUSED_PARAMETER") thinkingConfig: ThinkingConfig,
)
