package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.example.data.LocalSqlDatabaseManager
import com.example.engine.TerminalEngine
import com.example.engine.TerminalLineKind
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.DroidXamppTheme
import com.example.viewmodel.DroidXamppUiState
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TerminalOllamaTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `terminal command input stays visible and accepts text in compact keyboard viewport`() {
    var executedCmd: String? = null
    composeRule.setContent {
      var inputText by remember { mutableStateOf("") }
      DroidXamppTheme {
        Box(modifier = Modifier.size(width = 360.dp, height = 280.dp)) {
          TerminalScreen(
            state = DroidXamppUiState(terminalCommandInput = inputText),
            onInputChange = { inputText = it },
            onRunCommand = { override -> executedCmd = override ?: inputText },
            onClear = {},
            onCancel = {},
            onShowToast = {},
          )
        }
      }
    }

    composeRule.onNodeWithTag("terminal_command_input").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_command_input").performTextInput("ollama install")
    composeRule.onNodeWithTag("terminal_run_button").assertIsDisplayed().performClick()
    assertEquals("ollama install", executedCmd)
  }

  @Test
  fun `terminal handles ollama install, curl install script, pull, list, host, and run`() {
    val server = ServerSocket(0)
    val port = server.localPort
    val baseUrl = "http://127.0.0.1:$port"

    val t =
      thread(isDaemon = true) {
        try {
          repeat(8) {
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
                val body =
                  """{"models":[{"name":"qwen2.5-coder:3b","size":1900000000,"details":{"parameter_size":"3.1B","quantization_level":"Q4_K_M"}}]}"""
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
              }
              requestLine.startsWith("POST /api/pull") -> {
                val ndjson =
                  """{"status":"pulling manifest"}""" + "\n" +
                    """{"status":"downloading","completed":500,"total":1000}""" + "\n" +
                    """{"status":"downloading","completed":1000,"total":1000}""" + "\n" +
                    """{"status":"success"}""" + "\n"
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nContent-Length: ${ndjson.toByteArray().size}\r\nConnection: close\r\n\r\n$ndjson".toByteArray())
              }
              requestLine.startsWith("POST /api/chat") -> {
                val ndjson =
                  """{"message":{"role":"assistant","content":"Halo "},"done":false}""" + "\n" +
                    """{"message":{"role":"assistant","content":"Ollama!"},"done":true}""" + "\n"
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nContent-Length: ${ndjson.toByteArray().size}\r\nConnection: close\r\n\r\n$ndjson".toByteArray())
              }
              else -> {
                val body = """{"version":"0.6.2"}"""
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
              }
            }
            out.flush()
            socket.close()
          }
        } catch (_: Exception) {
        }
      }

    val ctx = RuntimeEnvironment.getApplication()
    val tempRoot = java.nio.file.Files.createTempDirectory("droidxampp_term_ollama").toFile()
    File(tempRoot, "htdocs").mkdirs()

    try {
      val engine =
        TerminalEngine(
          workspaceRootProvider = { tempRoot },
          sqlDbManager = LocalSqlDatabaseManager(ctx),
          phpRunningProvider = { true },
          mysqlRunningProvider = { true },
          apachePortProvider = { 8080 },
          mysqlPortProvider = { 3306 },
          ollamaBaseUrlProvider = { baseUrl },
        )

      val hostLines = mutableListOf<Pair<TerminalLineKind, String>>()
      val hostOut = engine.execute("ollama host $baseUrl", "/htdocs", emptyMap()) { k, m -> hostLines.add(k to m) }
      assertEquals(baseUrl, hostOut.nextOllamaBaseUrl)
      assertTrue(hostOut.switchToOllamaProvider)
      assertTrue(hostLines.any { it.second.contains("Terhubung ke Ollama") })

      val installLines = mutableListOf<Pair<TerminalLineKind, String>>()
      val installOut =
        engine.execute(
          "curl -fsSL https://ollama.com/install.sh | sh",
          "/htdocs",
          hostOut.nextEnv,
        ) { k, m -> installLines.add(k to m) }
      assertTrue(installOut.fsMutated)
      assertTrue(File(tempRoot, "htdocs/ollama-config.json").exists())
      assertTrue(installLines.any { it.second.contains("Daemon Ollama aktif terdeteksi") })

      val pullLines = mutableListOf<Pair<TerminalLineKind, String>>()
      val pullOut = engine.execute("ollama pull qwen2.5-coder:3b", "/htdocs", hostOut.nextEnv) { k, m -> pullLines.add(k to m) }
      assertEquals("qwen2.5-coder:3b", pullOut.nextOllamaModel)
      assertTrue(pullOut.switchToOllamaProvider)
      assertTrue(pullLines.any { it.first == TerminalLineKind.SUCCESS && it.second.contains("qwen2.5-coder:3b") })

      val listLines = mutableListOf<Pair<TerminalLineKind, String>>()
      engine.execute("ollama list", "/htdocs", hostOut.nextEnv) { k, m -> listLines.add(k to m) }
      assertTrue(listLines.any { it.second.contains("qwen2.5-coder:3b") && it.second.contains("3.1B") })

      val runLines = mutableListOf<Pair<TerminalLineKind, String>>()
      engine.execute("ollama run qwen2.5-coder:3b \"Tes\"", "/htdocs", hostOut.nextEnv) { k, m -> runLines.add(k to m) }
      assertTrue(runLines.any { it.second.contains("Halo Ollama!") })
    } finally {
      server.close()
      t.join(1000)
      tempRoot.deleteRecursively()
    }
  }
}
