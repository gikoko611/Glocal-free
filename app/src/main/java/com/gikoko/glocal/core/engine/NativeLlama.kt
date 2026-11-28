package com.gikoko.glocal.core.engine

class NativeLlama {
    companion object {
        init { System.loadLibrary("glocal_native") }
    }
    external fun nativeSystemInfo(): String
    external fun nativeLoadModel(path: String, contextSize: Int, threads: Int): Boolean
    external fun nativeUnload()
    external fun nativeCancel()
    external fun nativeApplyChatTemplate(systemPrompt: String, roles: Array<String>, contents: Array<String>): String
    external fun nativeGenerate(prompt: String, maxTokens: Int, temperature: Float, topK: Int, topP: Float, repeatPenalty: Float): String
}
