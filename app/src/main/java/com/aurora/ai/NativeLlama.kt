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
