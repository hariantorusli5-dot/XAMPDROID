package com.example

import com.example.ai.AiChatMessage
import com.example.ai.DroidXamppAiRepository
import com.example.ai.buildLocalMessagesArray
import com.example.ai.normalizeBaseUrl
import com.example.ai.parseOllamaStreamDelta
import com.example.ai.parseOllamaTagsJson
import com.example.ai.parseOpenAiModelsJson
import com.example.ai.parseOpenAiNonStreamJson
import com.example.ai.parseOpenAiSseLine
import com.example.model.AiProvider
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiLocalProviderTest {

  @Test
  fun `normalizeBaseUrl adds scheme and strips trailing slash`() {
    assertEquals("http://127.0.0.1:11434", normalizeBaseUrl("127.0.0.1:11434/"))
    assertEquals("http://10.0.2.2:1234", normalizeBaseUrl("  http://10.0.2.2:1234/// "))
    assertEquals("https://ollama.lan:8443", normalizeBaseUrl("https://ollama.lan:8443/"))
  }

  @Test
  fun `parses Ollama tags and LM Studio models json`() {
    val ollamaJson = """{"models":[{"name":"qwen2.5-coder:7b"},{"name":"llama3.2:3b"}]}"""
    assertEquals(listOf("qwen2.5-coder:7b", "llama3.2:3b"), parseOllamaTagsJson(ollamaJson))

    val lmStudioJson = """{"object":"list","data":[{"id":"qwen2.5-coder-7b-instruct"},{"id":"deepseek-r1-distill"}]}"""
    assertEquals(listOf("qwen2.5-coder-7b-instruct", "deepseek-r1-distill"), parseOpenAiModelsJson(lmStudioJson))
  }

  @Test
  fun `parses Ollama NDJSON and LM Studio SSE streaming chunks`() {
    val (d1, done1) = parseOllamaStreamDelta("""{"message":{"role":"assistant","content":"Halo "},"done":false}""")
    assertEquals("Halo ", d1)
    assertFalse(done1)

    val (d2, done2) = parseOllamaStreamDelta("""{"message":{"role":"assistant","content":"PHP"},"done":true}""")
    assertEquals("PHP", d2)
    assertTrue(done2)

    val (sse1, sseDone1) = parseOpenAiSseLine("""data: {"choices":[{"delta":{"content":"SELECT * "}}]}""")
    assertEquals("SELECT * ", sse1)
    assertFalse(sseDone1)

    val (_, sseDone2) = parseOpenAiSseLine("data: [DONE]")
    assertTrue(sseDone2)

    val nonStream = parseOpenAiNonStreamJson("""{"choices":[{"message":{"content":"OK siap"}}]}""")
    assertEquals("OK siap", nonStream)
  }

  @Test
  fun `buildLocalMessagesArray includes system and skips error messages`() {
    val history =
      listOf(
        AiChatMessage(1L, isUser = true, text = "Pertanyaan 1"),
        AiChatMessage(2L, isUser = false, text = "Error lama", isError = true),
        AiChatMessage(3L, isUser = false, text = "Jawaban 1"),
      )
    val arr = buildLocalMessagesArray("SYSTEM PROMPT", history, "Pertanyaan 2")
    assertEquals(4, arr.length())
    assertEquals("system", arr.getJSONObject(0).getString("role"))
    assertEquals("user", arr.getJSONObject(1).getString("role"))
    assertEquals("assistant", arr.getJSONObject(2).getString("role"))
    assertEquals("user", arr.getJSONObject(3).getString("role"))
    assertEquals("Pertanyaan 2", arr.getJSONObject(3).getString("content"))
  }

  @Test
  fun `probeLocalModels and streamChatReply work over HTTP against local Ollama and LM Studio sockets`() = runBlocking {
    val server = ServerSocket(0)
    val port = server.localPort
    val t =
      thread(isDaemon = true) {
        try {
          repeat(4) {
            val socket = server.accept()
            val reader = socket.getInputStream().bufferedReader()
            val requestLine = reader.readLine().orEmpty()
            var contentLength = 0
            while (true) {
              val h = reader.readLine() ?: break
              if (h.isEmpty()) break
              if (h.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = h.substringAfter(':').trim().toIntOrNull() ?: 0
              }
            }
            if (contentLength > 0) {
              val buf = CharArray(contentLength)
              var read = 0
              while (read < contentLength) {
                val n = reader.read(buf, read, contentLength - read)
                if (n <= 0) break
                read += n
              }
            }

            val out = socket.getOutputStream()
            when {
              requestLine.startsWith("GET /api/tags") -> {
                val body = """{"models":[{"name":"qwen2.5-coder:7b"}]}"""
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
              }
              requestLine.startsWith("POST /api/chat") -> {
                val ndjson =
                  """{"message":{"role":"assistant","content":"<?php "},"done":false}""" + "\n" +
                    """{"message":{"role":"assistant","content":"echo 'OK';"},"done":true}""" + "\n"
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nContent-Length: ${ndjson.toByteArray().size}\r\nConnection: close\r\n\r\n$ndjson".toByteArray())
              }
              requestLine.startsWith("GET /v1/models") -> {
                val body = """{"data":[{"id":"lmstudio-coder"}]}"""
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
              }
              requestLine.startsWith("POST /v1/chat/completions") -> {
                val sse =
                  """data: {"choices":[{"delta":{"content":"SELECT 1;"}}]}""" + "\n\n" +
                    "data: [DONE]\n\n"
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${sse.toByteArray().size}\r\nConnection: close\r\n\r\n$sse".toByteArray())
              }
            }
            out.flush()
            socket.close()
          }
        } catch (_: Exception) {
        }
      }

    try {
      val repo = DroidXamppAiRepository()
      val base = "http://127.0.0.1:$port"

      val ollamaProbe = repo.probeLocalModels(AiProvider.OLLAMA, base)
      assertTrue(ollamaProbe.ok)
      assertEquals(listOf("qwen2.5-coder:7b"), ollamaProbe.models)

      val ollamaChunks = mutableListOf<String>()
      val ollamaReply =
        repo.streamChatReply(
          provider = AiProvider.OLLAMA,
          baseUrl = base,
          modelName = "qwen2.5-coder:7b",
          history = emptyList(),
          userPromptWithContext = "Tes PHP",
          onStreamingDelta = { ollamaChunks.add(it) },
        )
      assertEquals("<?php echo 'OK';", ollamaReply)
      assertEquals(2, ollamaChunks.size)

      val lmProbe = repo.probeLocalModels(AiProvider.LM_STUDIO, base)
      assertTrue(lmProbe.ok)
      assertEquals(listOf("lmstudio-coder"), lmProbe.models)

      val lmReply =
        repo.streamChatReply(
          provider = AiProvider.LM_STUDIO,
          baseUrl = base,
          modelName = "lmstudio-coder",
          history = emptyList(),
          userPromptWithContext = "Tes SQL",
          onStreamingDelta = {},
        )
      assertEquals("SELECT 1;", lmReply)
    } finally {
      server.close()
      t.join(1000)
    }
  }
}
