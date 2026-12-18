package com.example.server

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class HttpResponsePayload(
  val statusCode: Int,
  val statusText: String,
  val contentType: String,
  val body: ByteArray,
  val extraHeaders: Map<String, String> = emptyMap(),
)

data class HttpRequestContext(
  val method: String,
  val path: String,
  val queryParams: Map<String, String>,
  val postParams: Map<String, String>,
  val bodyText: String,
  val contentType: String,
)

class LocalHttpServer(
  private val htdocsRootProvider: () -> File,
  private val phpHandler: (rawPhp: String, queryParams: Map<String, String>, postParams: Map<String, String>) -> String,
  private val customRouteHandler: ((HttpRequestContext) -> HttpResponsePayload?)? = null,
  private val onLog: (isError: Boolean, message: String) -> Unit,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private val runningFlag = AtomicBoolean(false)

  val isRunning: Boolean
    get() = runningFlag.get()

  var currentPort: Int = 8080
    private set

  @Synchronized
  fun start(port: Int): Result<Unit> {
    stop()
    return try {
      val socket =
        ServerSocket(port, 50, InetAddress.getByName("0.0.0.0")).apply {
          reuseAddress = true
        }
      serverSocket = socket
      currentPort = socket.localPort
      runningFlag.set(true)

      acceptJob =
        scope.launch {
          while (isActive && runningFlag.get()) {
            try {
              val client = socket.accept()
              launch { handleClient(client) }
            } catch (e: Exception) {
              if (runningFlag.get()) {
                Log.w("LocalHttpServer", "Accept error: ${e.message}")
              }
              break
            }
          }
        }
      Result.success(Unit)
    } catch (e: Exception) {
      runningFlag.set(false)
      serverSocket = null
      Result.failure(e)
    }
  }

  @Synchronized
  fun stop() {
    runningFlag.set(false)
    acceptJob?.cancel()
    acceptJob = null
    try {
      serverSocket?.close()
    } catch (_: Exception) {
    }
    serverSocket = null
  }

  private fun handleClient(client: Socket) {
    client.use { sock ->
      sock.soTimeout = 10_000
      val input = BufferedInputStream(sock.getInputStream())
      val output = BufferedOutputStream(sock.getOutputStream())

      val requestLine = readLine(input) ?: return
      val parts = requestLine.split(" ")
      if (parts.size < 2) return

      val method = parts[0].uppercase()
      val rawTarget = parts[1]

      var contentLength = 0
      var reqContentType = ""
      while (true) {
        val headerLine = readLine(input) ?: break
        if (headerLine.isEmpty()) break
        if (headerLine.startsWith("Content-Length:", ignoreCase = true)) {
          contentLength = headerLine.substringAfter(":").trim().toIntOrNull() ?: 0
        } else if (headerLine.startsWith("Content-Type:", ignoreCase = true)) {
          reqContentType = headerLine.substringAfter(":").trim()
        }
      }

      val bodyText =
        if (contentLength > 0 && contentLength <= 16 * 1024 * 1024) {
          val bodyBuf = ByteArray(contentLength)
          var readTotal = 0
          while (readTotal < contentLength) {
            val r = input.read(bodyBuf, readTotal, contentLength - readTotal)
            if (r <= 0) break
            readTotal += r
          }
          String(bodyBuf, 0, readTotal, Charsets.UTF_8)
        } else ""

      val qIdx = rawTarget.indexOf('?')
      val rawPath = if (qIdx >= 0) rawTarget.substring(0, qIdx) else rawTarget
      val queryStr = if (qIdx >= 0) rawTarget.substring(qIdx + 1) else ""
      val queryParams = parseQueryParams(queryStr)
      val postParams =
        if (reqContentType.contains("application/x-www-form-urlencoded", ignoreCase = true)) {
          parseQueryParams(bodyText)
        } else emptyMap()

      val response =
        buildResponse(
          HttpRequestContext(
            method = method,
            path = rawPath,
            queryParams = queryParams,
            postParams = postParams,
            bodyText = bodyText,
            contentType = reqContentType,
          )
        )

      val headerBytes =
        buildString {
          append("HTTP/1.1 ${response.statusCode} ${response.statusText}\r\n")
          append("Content-Type: ${response.contentType}\r\n")
          append("Content-Length: ${response.body.size}\r\n")
          append("Access-Control-Allow-Origin: *\r\n")
          append("Cache-Control: no-store, no-cache, must-revalidate\r\n")
          response.extraHeaders.forEach { (k, v) ->
            append("$k: $v\r\n")
          }
          append("Connection: close\r\n")
          append("\r\n")
        }.toByteArray(Charsets.UTF_8)

      output.write(headerBytes)
      output.write(response.body)
      output.flush()
    }
  }

  private fun buildResponse(ctx: HttpRequestContext): HttpResponsePayload {
    val decodedPath =
      try {
        URLDecoder.decode(ctx.path, "UTF-8")
      } catch (_: Exception) {
        ctx.path
      }.ifBlank { "/" }

    val custom = customRouteHandler?.invoke(ctx.copy(path = decodedPath))
    if (custom != null) {
      if (!decodedPath.startsWith("/phpmyadmin/api/")) {
        onLog(custom.statusCode >= 400, "${ctx.method} $decodedPath ${custom.statusCode} ${custom.statusText}")
      }
      return custom
    }

    val htdocsRoot = htdocsRootProvider()
    val canonicalRoot = htdocsRoot.canonicalFile

    val relPath = if (decodedPath == "/") "index.html" else decodedPath.trimStart('/')
    var targetFile = File(canonicalRoot, relPath).canonicalFile

    // Security check against path traversal
    if (!targetFile.path.startsWith(canonicalRoot.path)) {
      onLog(true, "${ctx.method} $decodedPath 403 Forbidden")
      return HttpResponsePayload(
        403,
        "Forbidden",
        "text/html; charset=utf-8",
        "<h3>403 Forbidden</h3>".toByteArray(Charsets.UTF_8),
      )
    }

    if (targetFile.isDirectory) {
      val idxHtml = File(targetFile, "index.html")
      val idxPhp = File(targetFile, "index.php")
      targetFile =
        when {
          idxHtml.exists() && idxHtml.isFile -> idxHtml
          idxPhp.exists() && idxPhp.isFile -> idxPhp
          else -> targetFile
        }
    }

    if (!targetFile.exists() || targetFile.isDirectory) {
      if (decodedPath == "/favicon.ico") {
        return HttpResponsePayload(204, "No Content", "image/x-icon", ByteArray(0))
      }
      onLog(true, "${ctx.method} $decodedPath 404 Not Found")
      val notFound =
        """<!DOCTYPE html><html><body style="font-family:system-ui,sans-serif;padding:24px;background:#0f172a;color:#e2e8f0;">
          <h3>404 Tidak Ditemukan</h3><p>File <code>/${relPath}</code> tidak ada di /htdocs.</p></body></html>"""
      return HttpResponsePayload(
        404,
        "Not Found",
        "text/html; charset=utf-8",
        notFound.toByteArray(Charsets.UTF_8),
      )
    }

    onLog(false, "${ctx.method} $decodedPath 200 OK")

    val ext = targetFile.extension.lowercase()
    return if (ext == "php") {
      val rawPhp = targetFile.readText(Charsets.UTF_8)
      val rendered = phpHandler(rawPhp, ctx.queryParams, ctx.postParams)
      val html =
        if (rendered.contains("<html", ignoreCase = true)) rendered
        else
          """<!DOCTYPE html><html lang="id"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{font-family:system-ui,sans-serif;padding:20px;background:#0f172a;color:#e2e8f0;}table{border-collapse:collapse;width:100%;margin-top:12px;}th,td{border:1px solid #334155;padding:8px;text-align:left;}th{background:#1e293b;}</style></head><body>$rendered</body></html>"""
      HttpResponsePayload(200, "OK", "text/html; charset=utf-8", html.toByteArray(Charsets.UTF_8))
    } else {
      val mime = mimeTypeForExtension(ext)
      HttpResponsePayload(200, "OK", mime, targetFile.readBytes())
    }
  }

  private fun mimeTypeForExtension(ext: String): String =
    when (ext) {
      "html", "htm" -> "text/html; charset=utf-8"
      "css" -> "text/css; charset=utf-8"
      "js" -> "application/javascript; charset=utf-8"
      "json" -> "application/json; charset=utf-8"
      "xml" -> "application/xml; charset=utf-8"
      "svg" -> "image/svg+xml"
      "png" -> "image/png"
      "jpg", "jpeg" -> "image/jpeg"
      "gif" -> "image/gif"
      "webp" -> "image/webp"
      else -> "text/plain; charset=utf-8"
    }

  private fun parseQueryParams(query: String): Map<String, String> {
    if (query.isBlank()) return emptyMap()
    val map = linkedMapOf<String, String>()
    query.split('&').forEach { pair ->
      if (pair.isBlank()) return@forEach
      val idx = pair.indexOf('=')
      val key =
        try {
          URLDecoder.decode(if (idx >= 0) pair.substring(0, idx) else pair, "UTF-8")
        } catch (_: Exception) {
          pair
        }
      val value =
        if (idx >= 0) {
          try {
            URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
          } catch (_: Exception) {
            pair.substring(idx + 1)
          }
        } else ""
      map[key] = value
    }
    return map
  }

  private fun readLine(input: BufferedInputStream): String? {
    val baos = ByteArrayOutputStream()
    var prev = -1
    var anyRead = false
    while (true) {
      val b = input.read()
      if (b == -1) break
      anyRead = true
      if (b == '\n'.code) break
      if (b != '\r'.code) {
        baos.write(b)
      }
      prev = b
    }
    if (!anyRead && prev == -1) return null
    return baos.toString("UTF-8")
  }
}
