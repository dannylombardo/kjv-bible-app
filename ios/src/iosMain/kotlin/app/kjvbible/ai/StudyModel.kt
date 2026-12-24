package app.kjvbible.ai

/**
 * Runs the study assistant's language model. LiteRT-LM has no Kotlin library for iOS, only a Swift one, so the
 * Swift side of the app implements this (iosApp/StudyModel.swift). A null error means success.
 */
interface StudyModelRuntime {
    fun load(modelPath: String, gpu: Boolean, cacheDir: String, onDone: (error: String?) -> Unit)

    /** [history] alternates question, answer. [onText] gets each new piece of the answer. */
    fun ask(
        system: String,
        history: List<String>,
        prompt: String,
        topK: Int,
        topP: Double,
        temperature: Double,
        onText: (String) -> Unit,
        onDone: (error: String?) -> Unit,
    )

    /** Stops the answer being written, if any. */
    fun cancel()

    /** Frees the model's memory. */
    fun unload()
}

object StudyModel {
    /** Set by the Swift app at launch. */
    var runtime: StudyModelRuntime? = null
}
