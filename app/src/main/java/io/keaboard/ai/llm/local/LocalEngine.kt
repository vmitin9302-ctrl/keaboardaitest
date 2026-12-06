package io.keaboard.ai.llm.local

import android.content.Context
import android.os.Handler
import android.os.Looper
import io.keaboard.ai.llm.ProviderSettings
import java.io.File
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
    private var loadedPath: String? = null

    @Volatile
    private var loadedContextSize: Int = 0

    @Volatile
    private var loadedThreads: Int = 0

    @Volatile
    private var loadedFileSize: Long = 0

    @Volatile
    private var loadedFileModified: Long = 0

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
        if (LlamaBridge.isAvailable()) LlamaBridge.nativeCancel()
    }

    fun unload() {
        generation.incrementAndGet()
        if (LlamaBridge.isAvailable()) LlamaBridge.nativeCancel()
        executor.execute {
            releaseNow()
        }
    }

    private fun ensureLoaded(model: LocalModel) {
        val settings = ProviderSettings(appContext)
        val contextSize = settings.localContextSize
        val threads = resolveThreads(settings.localThreads)
        val file = if (model.id == ProviderSettings.CUSTOM_MODEL_ID) {
            settings.customModelPath?.let { File(it) }
        } else {
            ModelDownloader(appContext).modelFile(model)
        }
        if (file == null) return

        if (handle != 0L &&
            loadedPath == file.absolutePath &&
            loadedContextSize == contextSize &&
            loadedThreads == threads &&
            loadedFileSize == file.length() &&
            loadedFileModified == file.lastModified()
        ) {
            return
        }
        // Параметры загрузки (n_ctx, потоки, путь) или сам файл изменились — выгружаем.
        releaseNow()

        if (!file.isFile && BundledModel.isBundled(appContext, model)) {
            // Первый запуск встроенной сборки: один раз копируем модель из assets.
            BundledModel.prepare(appContext, model) { }
            return
        }
        if (!file.isFile) return

        handle = try {
            LlamaBridge.nativeLoad(file.absolutePath, threads, contextSize)
        } catch (e: Throwable) {
            0L
        }
        if (handle != 0L) {
            loadedPath = file.absolutePath
            loadedContextSize = contextSize
            loadedThreads = threads
            loadedFileSize = file.length()
            loadedFileModified = file.lastModified()
        }
    }

    private fun releaseNow() {
        if (handle != 0L) {
            LlamaBridge.nativeUnload(handle)
            handle = 0
        }
        loadedPath = null
        loadedContextSize = 0
        loadedThreads = 0
        loadedFileSize = 0
        loadedFileModified = 0
    }

    private fun resolveThreads(preference: Int): Int =
        if (preference > 0) {
            preference.coerceIn(1, 8)
        } else {
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }
}
