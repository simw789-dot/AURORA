package com.aurora.ai

/**
 * JNI bridge to the pinned llama.cpp runtime.
 * All calls are made from AURORA's background executor, never the UI thread.
 */
class NativeLlama {
    external fun loadModel(modelPath: String): Boolean
    external fun generate(prompt: String, maxTokens: Int): String
    external fun release()

    companion object {
        init { System.loadLibrary("aurora_llama") }
    }
}


/**
 * Process-wide inference runtime. The GGUF model is loaded once and reused
 * across messages, conversations and Activity recreation. Android may still
 * reclaim the process; severe memory pressure explicitly releases the model.
 */
object NativeModelRuntime {
    private val bridge = NativeLlama()
    @Volatile private var loadedPath: String? = null

    @Synchronized
    fun ensureLoaded(modelPath: String): Boolean {
        if (loadedPath == modelPath) return true
        loadedPath = null
        val loaded = bridge.loadModel(modelPath)
        if (loaded) loadedPath = modelPath
        return loaded
    }

    @Synchronized
    fun generate(modelPath: String, prompt: String, maxTokens: Int): String {
        if (!ensureLoaded(modelPath)) throw IllegalStateException("تعذر تحميل النموذج المحلي")
        return bridge.generate(prompt, maxTokens)
    }

    @Synchronized
    fun releaseForMemoryPressure() {
        if (loadedPath != null) {
            bridge.release()
            loadedPath = null
        }
    }

    @Synchronized
    fun isLoaded(): Boolean = loadedPath != null
}
