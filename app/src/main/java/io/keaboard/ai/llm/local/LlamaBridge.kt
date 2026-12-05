package io.keaboard.ai.llm.local

/** Приёмник токенов из нативного кода: JNI вызывает emit(String). */
interface TokenSink {
    fun emit(token: String)
}

/**
 * Тонкая обёртка над llama.cpp. Все вызовы блокирующие — их нужно запускать
 * с фонового потока (это делает LocalEngine).
 */
object LlamaBridge {

    @Volatile
    private var loaded = false

    fun isAvailable(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("keaboardllm")
            loaded = true
            true
        } catch (e: Throwable) {
            false
        }
    }

    external fun nativeLoad(path: String, threads: Int, contextSize: Int): Long

    external fun nativeGenerate(
        handle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        sink: TokenSink,
    )

    external fun nativeCancel()

    external fun nativeUnload(handle: Long)
}
