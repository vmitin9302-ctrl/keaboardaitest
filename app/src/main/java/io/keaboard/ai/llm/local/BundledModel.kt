package io.keaboard.ai.llm.local

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Модель, вшитая в APK (assets/models). Такая сборка работает сразу после установки,
 * без сети: при первом обращении модель один раз копируется во внутреннюю папку
 * (llama.cpp не читает из APK) и дальше грузится уже оттуда.
 *
 * Копирование защищено общим замком и проверкой размера: параллельные вызовы
 * (сервис, настройки, движок) не должны писать в один и тот же .part.
 */
object BundledModel {

    private const val DIR = "models"
    private const val BUFFER_BYTES = 1 shl 20
    private const val MIN_BYTES = 100L * 1024 * 1024
    private val copyLock = Any()

    fun isBundled(context: Context, model: LocalModel): Boolean =
        assetSize(context, model) != null

    /** Готовность = файл есть и его размер совпадает с тем, что лежит в APK. */
    fun isReady(context: Context, model: LocalModel): Boolean {
        val file = ModelDownloader(context).modelFile(model)
        if (!file.isFile) return false
        val expected = assetSize(context, model) ?: return file.length() > MIN_BYTES
        return file.length() >= (expected * 99) / 100
    }

    /** Готовит встроенную модель в фоне; onDone придёт в главный поток. */
    fun prepare(context: Context, model: LocalModel, onDone: (Boolean) -> Unit) {
        if (isReady(context, model)) {
            onDone(true)
            return
        }
        if (!isBundled(context, model)) {
            onDone(false)
            return
        }
        Thread {
            val appContext = context.applicationContext
            val ok = synchronized(copyLock) {
                if (isReady(appContext, model)) true else copy(appContext, model)
            }
            Handler(Looper.getMainLooper()).post { onDone(ok) }
        }.apply {
            isDaemon = true
            name = "keaboard-bundled-model"
        }.start()
    }

    private fun copy(context: Context, model: LocalModel): Boolean {
        val expected = assetSize(context, model) ?: return false
        val target = ModelDownloader(context).modelFile(model)
        val dir = target.parentFile ?: return false
        if (!dir.exists() && !dir.mkdirs()) return false
        if (dir.usableSpace < expected + expected / 20) return false

        val part = File(dir, target.name + ".part")
        return try {
            context.assets.open("$DIR/${model.fileName}").use { input ->
                part.outputStream().use { output -> input.copyTo(output, BUFFER_BYTES) }
            }
            if (part.length() < (expected * 99) / 100) {
                part.delete()
                return false
            }
            if (target.exists() && !target.delete()) {
                part.delete()
                return false
            }
            part.renameTo(target)
        } catch (e: Exception) {
            part.delete()
            false
        }
    }

    private fun assetSize(context: Context, model: LocalModel): Long? = try {
        context.assets.openFd("$DIR/${model.fileName}").use { it.length }
    } catch (e: Exception) {
        null
    }
}
