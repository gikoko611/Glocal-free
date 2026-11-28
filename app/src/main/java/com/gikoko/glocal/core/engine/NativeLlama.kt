package com.gikoko.glocal.core.engine

/** Receives UTF-8 chunks as they are generated. Return false to stop generation. */
fun interface TokenSink {
    fun onToken(bytes: ByteArray): Boolean
}

/** Result of one generation call, taken from native timers. */
data class GenerationStats(
    val promptTokens: Long,
    val generatedTokens: Long,
    val promptMillis: Long,
    val generationMillis: Long
) {
    val tokensPerSecond: Float
        get() = if (generationMillis <= 0) 0f else generatedTokens * 1000f / generationMillis

    companion object {
        fun from(raw: LongArray): GenerationStats = GenerationStats(
            promptTokens = raw.getOrElse(0) { 0 },
            generatedTokens = raw.getOrElse(1) { 0 },
            promptMillis = raw.getOrElse(2) { 0 },
            generationMillis = raw.getOrElse(3) { 0 }
        )
    }
}

class NativeLlama {
    companion object {
        init { System.loadLibrary("glocal_native") }
    }

    external fun nativeSystemInfo(): String
    external fun nativeLoadModel(path: String, contextSize: Int, threads: Int): Boolean
    external fun nativeUnload()
    external fun nativeCancel()
    external fun nativeHasChatTemplate(): Boolean
    external fun nativeApplyChatTemplate(systemPrompt: String, roles: Array<String>, contents: Array<String>): String
    external fun nativeGenerate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topK: Int,
        topP: Float,
        repeatPenalty: Float,
        sink: TokenSink
    ): LongArray

    /** Streams text into [onChunk] and returns timing statistics. Blocking; call off the main thread. */
    fun generate(
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topK: Int,
        topP: Float,
        repeatPenalty: Float,
        onChunk: (String) -> Boolean
    ): GenerationStats {
        val raw = nativeGenerate(prompt, maxTokens, temperature, topK, topP, repeatPenalty) { bytes ->
            onChunk(String(bytes, Charsets.UTF_8))
        }
        return GenerationStats.from(raw)
    }
}
