package io.keaboard.ai.llm.local

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Скачивание GGUF во внутреннюю папку приложения: в APK модель не входит.
 * Пишем в .part и переименовываем только после успешной загрузки.
 */
class ModelDownloader(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)

    fun modelDir(): File = File(appContext.filesDir, "models").apply { mkdirs() }

    fun modelFile(model: LocalModel): File = File(modelDir(), model.fileName)

    fun isDownloaded(model: LocalModel): Boolean {
        val file = modelFile(model)
        return file.isFile && file.length() > MIN_SIZE_BYTES
    }

    fun delete(model: LocalModel): Boolean {
        val file = modelFile(model)
        return !file.exists() || file.delete()
    }

    fun isDownloading(): Boolean = running.get()

    fun download(
        model: LocalModel,
        onProgress: (Int) -> Unit,
        onDone: (File) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!running.compareAndSet(false, true)) {
            onError("Загрузка уже идёт")
            return
        }

        Thread {
            val target = modelFile(model)
            val part = File(target.parentFile, target.name + ".part")
            try {
                val connection = URL(model.url).openConnection() as HttpURLConnection
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "KeaboardAI/0.1")
                connection.connect()

                val total = connection.contentLengthLong
                connection.inputStream.use { input ->
                    FileOutputStream(part).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var downloaded = 0L
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val percent = ((downloaded * 100) / total).toInt()
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    post { onProgress(percent) }
                                }
                            }
                        }
                        output.flush()
                    }
                }
                connection.disconnect()

                if (part.length() < MIN_SIZE_BYTES) {
                    throw IllegalStateException("Файл скачался не полностью")
                }
                if (target.exists() && !target.delete()) {
                    throw IllegalStateException("Не удалось заменить старый файл")
                }
                if (!part.renameTo(target)) {
                    throw IllegalStateException("Не удалось сохранить модель")
                }
                post { onDone(target) }
            } catch (e: Exception) {
                part.delete()
                post { onError(e.message ?: "Ошибка загрузки") }
            } finally {
                running.set(false)
            }
        }.apply {
            isDaemon = true
            name = "keaboard-model-download"
        }.start()
    }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 20_000
        const val READ_TIMEOUT_MS = 60_000
        const val MIN_SIZE_BYTES = 100L * 1024 * 1024
    }
}
