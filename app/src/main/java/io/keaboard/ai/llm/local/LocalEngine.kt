package io.keaboard.ai.llm.local

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Локальный инференс: модель грузится один раз, генерация идёт на отдельном
 * потоке, токены приходят в главный. UI не блокируется.
 */
class LocalEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "keaboard-local-llm").apply { isDaemon = true }
    }

    @Volatile
    private var handle: Long = 0

    @Volatile
    private var loadedModelId: String? = null

    fun isAvailable(): Boolean = LlamaBridge.isAvailable()

    fun generate(
        model: LocalModel,
        prompt: String,
        maxTokens: Int,
        onToken: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        executor.execute {
            try {
                ensureLoaded(model)
                val current = handle
                if (current == 0L) {
                    post { onError("Не удалось загрузить модель") }
                    return@execute
                }

                val collected = StringBuilder()
                LlamaBridge.nativeGenerate(
                    current,
                    prompt,
                    maxTokens,
                    object : TokenSink {
                        override fun emit(token: String) {
                            collected.append(token)
                            post { onToken(token) }
                        }
                    },
                )
                post { onDone(collected.toString()) }
            } catch (e: Throwable) {
                post { onError(e.message ?: "Ошибка локальной модели") }
            }
        }
    }

    fun cancel() {
        LlamaBridge.nativeCancel()
    }

    fun unload() {
        executor.execute {
            if (handle != 0L) {
                LlamaBridge.nativeUnload(handle)
                handle = 0
                loadedModelId = null
            }
        }
    }

    private fun ensureLoaded(model: LocalModel) {
        if (handle != 0L && loadedModelId == model.id) return
        releaseNow()
        val file = ModelDownloader(appContext).modelFile(model)
        if (!file.isFile) return
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        handle = LlamaBridge.nativeLoad(file.absolutePath, threads, CONTEXT_SIZE)
        loadedModelId = if (handle != 0L) model.id else null
    }

    private fun releaseNow() {
        if (handle != 0L) {
            LlamaBridge.nativeUnload(handle)
            handle = 0
            loadedModelId = null
        }
    }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }

    private companion object {
        const val CONTEXT_SIZE = 2048
    }
}
