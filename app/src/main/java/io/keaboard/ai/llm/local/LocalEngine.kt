package io.keaboard.ai.llm.local

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Локальный инференс: модель грузится один раз, генерация идёт на отдельном
 * потоке, токены приходят в главный.
 *
 * У каждого запроса свой номер: отменённый или устаревший запрос не может
 * дописать текст в новую панель.
 */
class LocalEngine(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "keaboard-local-llm").apply { isDaemon = true }
    }
    private val generation = AtomicInteger(0)

    @Volatile
    private var handle: Long = 0

    @Volatile
    private var loadedModelId: String? = null

    fun isAvailable(): Boolean = LlamaBridge.isAvailable()

    fun generate(
        model: LocalModel,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        onToken: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        val request = generation.incrementAndGet()
        executor.execute {
            if (generation.get() != request) return@execute
            try {
                ensureLoaded(model)
                if (generation.get() != request) return@execute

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
                    temperature,
                    object : TokenSink {
                        override fun emit(token: String) {
                            if (generation.get() != request) return
                            collected.append(token)
                            post {
                                if (generation.get() == request) onToken(token)
                            }
                        }
                    },
                )

                post {
                    if (generation.get() != request) return@post
                    val text = collected.toString()
                    if (text.isBlank()) {
                        onError("Модель не вернула текст")
                    } else {
                        onDone(text)
                    }
                }
            } catch (e: Throwable) {
                post {
                    if (generation.get() == request) {
                        onError(e.message ?: "Ошибка локальной модели")
                    }
                }
            }
        }
    }

    fun cancel() {
        generation.incrementAndGet()
        LlamaBridge.nativeCancel()
    }

    fun unload() {
        generation.incrementAndGet()
        LlamaBridge.nativeCancel()
        executor.execute {
            releaseNow()
        }
    }

    private fun ensureLoaded(model: LocalModel) {
        if (handle != 0L && loadedModelId == model.id) return
        releaseNow()

        val file = ModelDownloader(appContext).modelFile(model)
        if (!file.isFile && BundledModel.isBundled(appContext, model)) {
            // Первый запуск встроенной сборки: один раз копируем модель из assets.
            BundledModel.prepare(appContext, model) { }
            return
        }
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
