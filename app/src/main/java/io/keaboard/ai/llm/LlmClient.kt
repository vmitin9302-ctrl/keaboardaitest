package io.keaboard.ai.llm

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** Клиент стриминга: один запрос — один поток, отмена через cancel(). */
interface LlmClient {
    fun stream(
        requestBody: String,
        onDelta: (String) -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    )

    fun cancel()
}

/**
 * Клиент OpenAI-совместимых API: OpenRouter, собственные шлюзы, OpenAI.
 * Стриминг читается построчно, колбэки возвращаются в главный поток.
 */
class OpenAiCompatibleClient(
    private val baseUrl: String,
    private val apiKey: String,
) : LlmClient {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val cancelled = AtomicBoolean(false)
    private var connection: HttpURLConnection? = null
    private var worker: Thread? = null

    override fun stream(
        requestBody: String,
        onDelta: (String) -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        cancelled.set(false)

        val endpointUrl = baseUrl.trim().trimEnd('/')
        val secureEndpoint = endpointUrl.startsWith("https://") ||
            endpointUrl.startsWith("http://localhost") ||
            endpointUrl.startsWith("http://127.0.0.1")
        if (!secureEndpoint) {
            post { onError("Нужен https:// (http допустим только для localhost)") }
            return
        }

        val thread = Thread {
            try {
                val urlConnection = URL("$endpointUrl/chat/completions").openConnection() as HttpURLConnection
                connection = urlConnection
                urlConnection.requestMethod = "POST"
                urlConnection.connectTimeout = CONNECT_TIMEOUT_MS
                urlConnection.readTimeout = READ_TIMEOUT_MS
                urlConnection.doOutput = true
                urlConnection.setRequestProperty("Content-Type", "application/json")
                urlConnection.setRequestProperty("Authorization", "Bearer $apiKey")
                urlConnection.setRequestProperty("Accept", "text/event-stream")

                val bytes = requestBody.toByteArray(Charsets.UTF_8)
                urlConnection.setFixedLengthStreamingMode(bytes.size)
                urlConnection.outputStream.use { it.write(bytes) }

                val status = urlConnection.responseCode
                if (status !in 200..299) {
                    val errorBody = urlConnection.errorStream
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        .orEmpty()
                    val message = "HTTP $status: " + errorBody.take(200).ifBlank { "пустой ответ" }
                    post { onError(message) }
                    return@Thread
                }

                BufferedReader(InputStreamReader(urlConnection.inputStream, Charsets.UTF_8)).use { reader ->
                    while (!cancelled.get()) {
                        val line = reader.readLine() ?: break
                        val payload = SseParser.payload(line) ?: continue
                        if (SseParser.isDone(payload)) break
                        val providerError = SseParser.errorMessage(payload)
                        if (providerError != null) {
                            post { onError(providerError) }
                            return@Thread
                        }
                        val delta = SseParser.delta(payload) ?: continue
                        post { if (!cancelled.get()) onDelta(delta) }
                    }
                }
                if (cancelled.get()) return@Thread
                post { if (!cancelled.get()) onDone() }
            } catch (e: Exception) {
                if (!cancelled.get()) {
                    post { onError(e.message ?: "Сеть недоступна") }
                }
            } finally {
                connection?.disconnect()
                connection = null
            }
        }
        worker = thread
        thread.isDaemon = true
        thread.start()
    }

    override fun cancel() {
        cancelled.set(true)
        connection?.disconnect()
        connection = null
        worker?.interrupt()
        worker = null
    }

    private fun post(action: () -> Unit) {
        mainHandler.post(action)
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 120_000
    }
}
