package com.example.ai

import android.util.Log
import com.example.model.AiProvider
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "DroidXamppAiRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val LOCAL_CONNECT_TIMEOUT_MS = 10_000
private const val LOCAL_READ_TIMEOUT_MS = 120_000

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES =
  listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
  )

data class AiChatMessage(
  val id: Long,
  val isUser: Boolean,
  val text: String,
  val isStreaming: Boolean = false,
  val isError: Boolean = false,
  val providerLabel: String? = null,
)

data class LocalModelProbeResult(
  val ok: Boolean,
  val models: List<String>,
  val message: String,
)

class DroidXamppAiRepository {

  private val systemPromptText =
    """
    Kamu adalah Asisten Developer AI yang tertanam langsung di dalam aplikasi Android DroidXAMPP.
    Kemampuan lingkungan DroidXAMPP pengguna saat ini:
    - HTTP Web Server lokal (127.0.0.1:8080) melayani direktori /htdocs.
    - PHP Engine built-in (mendukung variabel, ${'$'}_GET, ${'$'}_POST, echo/print, date, phpinfo, new mysqli, mysqli_connect, fetch_assoc).
    - Mesin MySQL / MariaDB Compat (port 3306) & phpMyAdmin di /phpmyadmin/ dengan database default db_toko (tabel produk, pengguna).
    - Terminal dengan npm install (ke /htdocs/node_modules), composer require (ke /htdocs/vendor), pkg install, curl/wget, php CLI, mysql CLI, dan shell /system/bin/sh.
    - Editor Kode multi-tab dan sinkronisasi Folder Perangkat.

    Aturan jawaban:
    - Jawab dalam bahasa Indonesia yang jelas, ringkas, dan praktis.
    - Saat memberikan kode (HTML/CSS/JS/PHP/SQL) atau perintah Terminal (bash/sh), bungkus dalam blok kode markdown standar (misal ```php, ```html, ```sql, ```bash) agar pengguna bisa langsung menerapkannya ke Editor, Konsol SQL, atau Terminal dengan satu ketukan.
    - Pastikan kode PHP kompatibel dengan fitur interpreter DroidXAMPP atau web modern di /htdocs.
    """.trimIndent()

  private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
    Firebase.ai.generativeModel(
      modelName = modelName,
      generationConfig =
        generationConfig {
          maxOutputTokens = 4096
          thinkingConfig = thinkingConfig { thinkingLevel = level }
        },
      systemInstruction = content { text(systemPromptText) },
    )

  private val primaryModel: GenerativeModel by lazy {
    createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
  }

  private val fallbackModel: GenerativeModel by lazy {
    createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
  }

  private fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) {
      return true
    }
    if (e is ServerException) {
      val message = e.message.orEmpty().lowercase()
      if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
        return false
      }
      return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
        TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }
    return false
  }

  private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
    try {
      return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
    } catch (e: TimeoutCancellationException) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (!isTransientAiFailure(e)) {
        throw e
      }
      Log.w(TAG, "Primary model hit transient error; falling back", e)
    }
    return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
  }

  suspend fun streamChatReply(
    provider: AiProvider,
    baseUrl: String,
    modelName: String,
    history: List<AiChatMessage>,
    userPromptWithContext: String,
    onStreamingDelta: (accumulatedText: String) -> Unit,
  ): String =
    when (provider) {
      AiProvider.GEMINI -> streamGeminiReply(history, userPromptWithContext, onStreamingDelta)
      AiProvider.OLLAMA -> streamOllamaChat(baseUrl, modelName, history, userPromptWithContext, onStreamingDelta)
      AiProvider.LM_STUDIO -> streamLmStudioChat(baseUrl, modelName, history, userPromptWithContext, onStreamingDelta)
    }

  private suspend fun streamGeminiReply(
    history: List<AiChatMessage>,
    userPromptWithContext: String,
    onStreamingDelta: (accumulatedText: String) -> Unit,
  ): String {
    val sdkHistory: List<Content> =
      history
        .filter { !it.isError && it.text.isNotBlank() }
        .takeLast(16)
        .map { msg ->
          content(role = if (msg.isUser) "user" else "model") {
            text(msg.text)
          }
        }

    return runWithFallback { model ->
      val chat = model.startChat(history = sdkHistory)
      val accumulated = StringBuilder()
      chat.sendMessageStream(userPromptWithContext).collect { chunk ->
        val delta = chunk.text
        if (!delta.isNullOrEmpty()) {
          accumulated.append(delta)
          onStreamingDelta(accumulated.toString())
        }
      }
      accumulated.toString()
    }
  }

  suspend fun probeLocalModels(provider: AiProvider, rawBaseUrl: String): LocalModelProbeResult =
    withContext(Dispatchers.IO) {
      val base = normalizeBaseUrl(rawBaseUrl)
      val endpoint =
        when (provider) {
          AiProvider.OLLAMA -> "$base/api/tags"
          AiProvider.LM_STUDIO -> "$base/v1/models"
          AiProvider.GEMINI -> return@withContext LocalModelProbeResult(false, emptyList(), "Mode Gemini Cloud tidak memerlukan probe server lokal.")
        }
      var conn: HttpURLConnection? = null
      try {
        val t0 = System.currentTimeMillis()
        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
          requestMethod = "GET"
          connectTimeout = 5_000
          readTimeout = 8_000
          setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        val body =
          (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            .orEmpty()
        if (code !in 200..299) {
          return@withContext LocalModelProbeResult(
            ok = false,
            models = emptyList(),
            message = "Server merespons HTTP $code di $endpoint.",
          )
        }
        val models =
          if (provider == AiProvider.OLLAMA) parseOllamaTagsJson(body)
          else parseOpenAiModelsJson(body)
        val ms = System.currentTimeMillis() - t0
        if (models.isEmpty()) {
          LocalModelProbeResult(
            ok = true,
            models = emptyList(),
            message = "Terhubung (${ms}ms), tetapi belum ada model yang terpasang/dimuat di server.",
          )
        } else {
          LocalModelProbeResult(
            ok = true,
            models = models,
            message = "Terhubung (${ms}ms) • ${models.size} model tersedia.",
          )
        }
      } catch (e: Exception) {
        LocalModelProbeResult(
          ok = false,
          models = emptyList(),
          message = formatLocalNetworkError(provider, base, e),
        )
      } finally {
        conn?.disconnect()
      }
    }

  private suspend fun streamOllamaChat(
    rawBaseUrl: String,
    modelName: String,
    history: List<AiChatMessage>,
    userPromptWithContext: String,
    onStreamingDelta: (accumulatedText: String) -> Unit,
  ): String =
    withContext(Dispatchers.IO) {
      val base = normalizeBaseUrl(rawBaseUrl)
      val model = modelName.trim().ifBlank { "qwen2.5-coder:7b" }
      val endpoint = "$base/api/chat"
      val messagesJson = buildLocalMessagesArray(systemPromptText, history, userPromptWithContext)
      val payload =
        JSONObject()
          .put("model", model)
          .put("stream", true)
          .put("messages", messagesJson)
          .toString()

      var conn: HttpURLConnection? = null
      val cancelHandle =
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
          if (cause != null) {
            runCatching { conn?.disconnect() }
          }
        }
      try {
        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
          requestMethod = "POST"
          connectTimeout = LOCAL_CONNECT_TIMEOUT_MS
          readTimeout = LOCAL_READ_TIMEOUT_MS
          doOutput = true
          setRequestProperty("Content-Type", "application/json; charset=UTF-8")
          setRequestProperty("Accept", "application/x-ndjson, application/json")
        }
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        if (code !in 200..299) {
          val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
          throw IllegalStateException(formatLocalHttpError(AiProvider.OLLAMA, model, code, errBody))
        }

        val accumulated = StringBuilder()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val line = reader.readLine() ?: break
            if (line.isBlank()) continue
            val (delta, done) = parseOllamaStreamDelta(line)
            if (delta.isNotEmpty()) {
              accumulated.append(delta)
              onStreamingDelta(accumulated.toString())
            }
            if (done) break
          }
        }
        accumulated.toString()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Ollama stream failed at $endpoint", e)
        throw IllegalStateException(formatLocalNetworkError(AiProvider.OLLAMA, base, e), e)
      } finally {
        cancelHandle?.dispose()
        conn?.disconnect()
      }
    }

  private suspend fun streamLmStudioChat(
    rawBaseUrl: String,
    modelName: String,
    history: List<AiChatMessage>,
    userPromptWithContext: String,
    onStreamingDelta: (accumulatedText: String) -> Unit,
  ): String =
    withContext(Dispatchers.IO) {
      val base = normalizeBaseUrl(rawBaseUrl)
      val model = modelName.trim().ifBlank { "local-model" }
      val endpoint = "$base/v1/chat/completions"
      val messagesJson = buildLocalMessagesArray(systemPromptText, history, userPromptWithContext)
      val payload =
        JSONObject()
          .put("model", model)
          .put("stream", true)
          .put("temperature", 0.3)
          .put("messages", messagesJson)
          .toString()

      var conn: HttpURLConnection? = null
      val cancelHandle =
        currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
          if (cause != null) {
            runCatching { conn?.disconnect() }
          }
        }
      try {
        conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
          requestMethod = "POST"
          connectTimeout = LOCAL_CONNECT_TIMEOUT_MS
          readTimeout = LOCAL_READ_TIMEOUT_MS
          doOutput = true
          setRequestProperty("Content-Type", "application/json; charset=UTF-8")
          setRequestProperty("Accept", "text/event-stream, application/json")
        }
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        if (code !in 200..299) {
          val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
          throw IllegalStateException(formatLocalHttpError(AiProvider.LM_STUDIO, model, code, errBody))
        }

        val contentType = conn.contentType.orEmpty().lowercase()
        val accumulated = StringBuilder()

        if ("application/json" in contentType && "event-stream" !in contentType) {
          val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
          val reply = parseOpenAiNonStreamJson(body)
          if (reply.isNotEmpty()) {
            accumulated.append(reply)
            onStreamingDelta(reply)
          }
          return@withContext accumulated.toString()
        }

        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
          while (true) {
            currentCoroutineContext().ensureActive()
            val line = reader.readLine() ?: break
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
            if (trimmed.startsWith("{")) {
              // Some OpenAI-compatible servers return plain JSON despite stream=true
              val reply = parseOpenAiNonStreamJson(trimmed)
              if (reply.isNotEmpty()) {
                accumulated.append(reply)
                onStreamingDelta(accumulated.toString())
              }
              break
            }
            val (delta, done) = parseOpenAiSseLine(trimmed)
            if (delta.isNotEmpty()) {
              accumulated.append(delta)
              onStreamingDelta(accumulated.toString())
            }
            if (done) break
          }
        }
        accumulated.toString()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "LM Studio stream failed at $endpoint", e)
        throw IllegalStateException(formatLocalNetworkError(AiProvider.LM_STUDIO, base, e), e)
      } finally {
        cancelHandle?.dispose()
        conn?.disconnect()
      }
    }

  private fun formatLocalHttpError(
    provider: AiProvider,
    model: String,
    code: Int,
    errBody: String,
  ): String {
    val parsedErr =
      try {
        val obj = JSONObject(errBody)
        obj.optString("error").takeIf { it.isNotBlank() && !it.startsWith("{") }
          ?: obj.optJSONObject("error")?.optString("message").orEmpty()
      } catch (_: Exception) {
        ""
      }
    val detail = parsedErr.ifBlank { errBody.take(260) }
    return when {
      code == 404 && provider == AiProvider.OLLAMA ->
        "Model '$model' belum terpasang di Ollama. Jalankan `ollama pull $model` di terminal komputer Anda atau klik 'Uji & Muat Model'."
      code == 404 && provider == AiProvider.LM_STUDIO ->
        "Endpoint/model '$model' tidak ditemukan di LM Studio (HTTP 404). Pastikan model sudah dimuat di tab Local Server port 1234."
      detail.isNotBlank() -> "${provider.label} HTTP $code: $detail"
      else -> "${provider.label} mengembalikan HTTP $code."
    }
  }

  private fun formatLocalNetworkError(
    provider: AiProvider,
    base: String,
    e: Exception,
  ): String {
    if (e is IllegalStateException && !e.message.isNullOrBlank()) {
      return e.message!!
    }
    return when (e) {
      is ConnectException ->
        "Tidak dapat terhubung ke ${provider.label} di $base. Pastikan server lokal aktif & izinkan akses jaringan (Ollama: OLLAMA_HOST=0.0.0.0 ollama serve; LM Studio: aktifkan 'Serve on Local Network')."
      is SocketTimeoutException ->
        "Koneksi ke ${provider.label} ($base) melebihi batas waktu. Model lokal mungkin masih dimuat ke RAM/VRAM."
      is UnknownHostException ->
        "Alamat host tidak valid atau tidak terjangkau: $base."
      else ->
        "Gagal menghubungi ${provider.label} di $base: ${e.localizedMessage ?: e.javaClass.simpleName}"
    }
  }
}

internal fun normalizeBaseUrl(rawUrl: String): String {
  val trimmed = rawUrl.trim().trimEnd('/')
  if (trimmed.isEmpty()) return "http://10.0.2.2:11434"
  return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
    trimmed
  } else {
    "http://$trimmed"
  }
}

internal fun buildLocalMessagesArray(
  systemPrompt: String,
  history: List<AiChatMessage>,
  currentUserPrompt: String,
): JSONArray {
  val arr = JSONArray()
  arr.put(JSONObject().put("role", "system").put("content", systemPrompt))
  history
    .filter { !it.isError && it.text.isNotBlank() }
    .takeLast(14)
    .forEach { msg ->
      arr.put(
        JSONObject()
          .put("role", if (msg.isUser) "user" else "assistant")
          .put("content", msg.text)
      )
    }
  arr.put(JSONObject().put("role", "user").put("content", currentUserPrompt))
  return arr
}

internal fun parseOllamaTagsJson(jsonStr: String): List<String> {
  if (jsonStr.isBlank()) return emptyList()
  return try {
    val root = JSONObject(jsonStr)
    val models = root.optJSONArray("models") ?: return emptyList()
    buildList {
      for (i in 0 until models.length()) {
        val name = models.optJSONObject(i)?.optString("name", "").orEmpty().trim()
        if (name.isNotEmpty()) add(name)
      }
    }
  } catch (_: Exception) {
    emptyList()
  }
}

internal fun parseOpenAiModelsJson(jsonStr: String): List<String> {
  if (jsonStr.isBlank()) return emptyList()
  return try {
    val root = JSONObject(jsonStr)
    val data = root.optJSONArray("data") ?: return emptyList()
    buildList {
      for (i in 0 until data.length()) {
        val id = data.optJSONObject(i)?.optString("id", "").orEmpty().trim()
        if (id.isNotEmpty()) add(id)
      }
    }
  } catch (_: Exception) {
    emptyList()
  }
}

internal fun parseOllamaStreamDelta(line: String): Pair<String, Boolean> {
  val obj = JSONObject(line)
  val error = obj.optString("error", "")
  if (error.isNotBlank()) {
    throw IllegalStateException("Ollama error: $error")
  }
  val delta = obj.optJSONObject("message")?.optString("content", "").orEmpty()
  val done = obj.optBoolean("done", false)
  return delta to done
}

internal fun parseOpenAiSseLine(line: String): Pair<String, Boolean> {
  val trimmed = line.trim()
  if (!trimmed.startsWith("data:")) return "" to false
  val data = trimmed.removePrefix("data:").trim()
  if (data == "[DONE]") return "" to true
  if (data.isBlank()) return "" to false
  val obj = JSONObject(data)
  val err = obj.optJSONObject("error")?.optString("message", "").orEmpty()
  if (err.isNotBlank()) {
    throw IllegalStateException("LM Studio error: $err")
  }
  val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return "" to false
  val delta = choice.optJSONObject("delta")?.optString("content", "").orEmpty()
  val fallbackMsg =
    if (delta.isEmpty()) choice.optJSONObject("message")?.optString("content", "").orEmpty() else ""
  val finishReason = choice.optString("finish_reason", "")
  val isDone = finishReason == "stop" || finishReason == "length"
  return (delta.ifEmpty { fallbackMsg }) to isDone
}

internal fun parseOpenAiNonStreamJson(jsonStr: String): String {
  if (jsonStr.isBlank()) return ""
  return try {
    val obj = JSONObject(jsonStr)
    val err = obj.optJSONObject("error")?.optString("message", "").orEmpty()
    if (err.isNotBlank()) {
      throw IllegalStateException("LM Studio error: $err")
    }
    obj.optJSONArray("choices")
      ?.optJSONObject(0)
      ?.optJSONObject("message")
      ?.optString("content", "")
      .orEmpty()
  } catch (e: IllegalStateException) {
    throw e
  } catch (_: Exception) {
    ""
  }
}
