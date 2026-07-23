package ai.hearth.app

/** Called for every generated token. Return false to stop generation. */
interface TokenSink {
    fun onToken(token: String): Boolean
}

/**
 * Thin Kotlin wrapper over llama.cpp.
 * The native method names must stay in sync with hearth_jni.cpp.
 */
class LlamaBridge {

    private var handle: Long = 0L

    val isLoaded: Boolean get() = handle != 0L

    // ---- native declarations (implemented in hearth_jni.cpp) ----
    private external fun nativeBackendInit()
    private external fun nativeLoadModel(path: String, nCtx: Int, nThreads: Int): Long
    private external fun nativeFormatChat(handle: Long, roles: Array<String>, contents: Array<String>): String
    private external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int, callback: TokenSink): String
    private external fun nativeStop(handle: Long)
    private external fun nativeReset(handle: Long)
    private external fun nativeFree(handle: Long)

    /** Loads a GGUF model from disk. Returns true on success. Blocking — call off the main thread. */
    fun load(path: String, nCtx: Int = 2048, nThreads: Int = defaultThreads()): Boolean {
        if (handle != 0L) free()
        nativeBackendInit()
        handle = nativeLoadModel(path, nCtx, nThreads)
        return handle != 0L
    }

    /** Renders the conversation using the model's own chat template. */
    fun formatChat(messages: List<ChatMessage>): String {
        if (handle == 0L) return ""
        val roles = messages.map { it.role }.toTypedArray()
        val contents = messages.map { it.content }.toTypedArray()
        return nativeFormatChat(handle, roles, contents)
    }

    /** Streams a reply. Blocking — call off the main thread. */
    fun generate(prompt: String, maxTokens: Int = 512, sink: TokenSink): String {
        if (handle == 0L) return ""
        return nativeGenerate(handle, prompt, maxTokens, sink)
    }

    fun stop() { if (handle != 0L) nativeStop(handle) }

    fun reset() { if (handle != 0L) nativeReset(handle) }

    fun free() {
        if (handle != 0L) { nativeFree(handle); handle = 0L }
    }

    companion object {
        init { System.loadLibrary("hearth") }

        /** Leave a couple of cores free so the UI stays responsive. */
        fun defaultThreads(): Int {
            val cores = Runtime.getRuntime().availableProcessors()
            return (cores - 2).coerceIn(2, 6)
        }
    }
}
