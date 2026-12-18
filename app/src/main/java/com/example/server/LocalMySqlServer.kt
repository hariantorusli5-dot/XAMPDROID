package com.example.server

import android.util.Log
import com.example.data.LocalSqlDatabaseManager
import com.example.engine.SqlExecutionResult
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight MySQL Wire Protocol v10 TCP server backed by [LocalSqlDatabaseManager].
 * Listens on the configured MySQL port (default 3306) so external tools and local
 * MySQL sockets can connect, authenticate, run queries, and browse tables.
 */
class LocalMySqlServer(
  private val sqlDbManager: LocalSqlDatabaseManager,
  private val onLog: (isError: Boolean, message: String) -> Unit,
  private val onDatabaseMutated: () -> Unit,
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private val runningFlag = AtomicBoolean(false)
  private val connectionSeq = AtomicInteger(1)

  val isRunning: Boolean
    get() = runningFlag.get()

  var currentPort: Int = 3306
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
                Log.w("LocalMySqlServer", "Accept error: ${e.message}")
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
    val connId = connectionSeq.getAndIncrement()
    client.use { sock ->
      sock.soTimeout = 60_000
      val input = BufferedInputStream(sock.getInputStream())
      val output = BufferedOutputStream(sock.getOutputStream())

      // 1. Send MySQL Handshake v10 Greeting
      sendPacket(output, 0, buildHandshakeV10(connId))

      // 2. Read Client Handshake Response
      val authPkt = readPacket(input) ?: return
      var activeDb = extractDbFromHandshakeResponse(authPkt.payload)
      if (activeDb.isBlank()) {
        activeDb = sqlDbManager.listDatabases().firstOrNull().orEmpty()
      }
      sendPacket(output, authPkt.sequenceId + 1, buildOkPacket())

      // 3. Command Loop
      while (runningFlag.get()) {
        val pkt = readPacket(input) ?: break
        val payload = pkt.payload
        if (payload.isEmpty()) break
        val seq = pkt.sequenceId + 1
        val cmd = payload[0].toInt() and 0xFF

        when (cmd) {
          0x01 -> { // COM_QUIT
            break
          }
          0x0E -> { // COM_PING
            sendPacket(output, seq, buildOkPacket())
          }
          0x02 -> { // COM_INIT_DB
            val targetDb = String(payload, 1, payload.size - 1, Charsets.UTF_8).trim('\u0000')
            if (sqlDbManager.listDatabases().contains(targetDb)) {
              activeDb = targetDb
              sendPacket(output, seq, buildOkPacket())
            } else {
              sendPacket(output, seq, buildErrPacket(1049, "42000", "Unknown database '$targetDb'"))
            }
          }
          0x03 -> { // COM_QUERY
            val sql = String(payload, 1, payload.size - 1, Charsets.UTF_8).trim()
            val previewSql = if (sql.length > 80) sql.take(80) + "..." else sql
            val report = sqlDbManager.executeScript(sql, activeDb)
            activeDb = report.activeDbAfter
            if (report.mutated) {
              onDatabaseMutated()
            }
            when (val res = report.lastResult) {
              is SqlExecutionResult.TableResult -> {
                onLog(false, "MySQL query OK: $previewSql (${res.rows.size} rows)")
                sendResultSet(output, seq, res.headers, res.rows)
              }
              is SqlExecutionResult.MessageResult -> {
                onLog(false, "MySQL exec OK: $previewSql")
                sendPacket(output, seq, buildOkPacket())
              }
              is SqlExecutionResult.ErrorResult -> {
                onLog(true, "MySQL error: ${res.error}")
                sendPacket(output, seq, buildErrPacket(1064, "42000", res.error))
              }
            }
          }
          else -> {
            sendPacket(output, seq, buildOkPacket())
          }
        }
      }
    }
  }

  private fun buildHandshakeV10(connId: Int): ByteArray {
    val baos = ByteArrayOutputStream()
    baos.write(10) // protocol version 10
    baos.write("8.0.36-DroidXAMPP-MySQL".toByteArray(Charsets.UTF_8))
    baos.write(0)
    // connection id (4 bytes LE)
    baos.write(connId and 0xFF)
    baos.write((connId shr 8) and 0xFF)
    baos.write((connId shr 16) and 0xFF)
    baos.write((connId shr 24) and 0xFF)
    // auth-plugin-data-part-1 (8 bytes) + filler (1 byte)
    repeat(8) { baos.write(0x41 + it) }
    baos.write(0)
    // capability flags lower 2 bytes (CLIENT_PROTOCOL_41 | CLIENT_SECURE_CONNECTION | CLIENT_CONNECT_WITH_DB)
    baos.write(0x09)
    baos.write(0xA2)
    baos.write(0x2D) // charset utf8mb4_general_ci (45)
    // status flags (2 bytes)
    baos.write(0x02)
    baos.write(0x00)
    // capability flags upper 2 bytes
    baos.write(0x00)
    baos.write(0x08)
    // length of auth-plugin-data (21)
    baos.write(21)
    // 10 reserved zero bytes
    repeat(10) { baos.write(0) }
    // auth-plugin-data-part-2 (12 bytes + 0)
    repeat(12) { baos.write(0x51 + it) }
    baos.write(0)
    baos.write("mysql_native_password".toByteArray(Charsets.UTF_8))
    baos.write(0)
    return baos.toByteArray()
  }

  private fun extractDbFromHandshakeResponse(payload: ByteArray): String {
    if (payload.size < 33) return ""
    var idx = 32
    // skip username (null-terminated)
    while (idx < payload.size && payload[idx].toInt() != 0) idx++
    idx++
    if (idx >= payload.size) return ""
    // skip auth response (1 byte length)
    val authLen = payload[idx].toInt() and 0xFF
    idx += 1 + authLen
    if (idx >= payload.size) return ""
    val end = payload.indexOfZeroFrom(idx)
    return if (end > idx) String(payload, idx, end - idx, Charsets.UTF_8) else ""
  }

  private fun ByteArray.indexOfZeroFrom(start: Int): Int {
    for (i in start until size) if (this[i].toInt() == 0) return i
    return size
  }

  private fun buildOkPacket(): ByteArray {
    return byteArrayOf(
      0x00, // OK header
      0x00, // affected_rows = 0
      0x00, // last_insert_id = 0
      0x02, 0x00, // SERVER_STATUS_AUTOCOMMIT
      0x00, 0x00, // warnings = 0
    )
  }

  private fun buildErrPacket(code: Int, sqlState: String, message: String): ByteArray {
    val baos = ByteArrayOutputStream()
    baos.write(0xFF)
    baos.write(code and 0xFF)
    baos.write((code shr 8) and 0xFF)
    baos.write('#'.code)
    baos.write(sqlState.take(5).padEnd(5, '0').toByteArray(Charsets.UTF_8))
    baos.write(message.take(256).toByteArray(Charsets.UTF_8))
    return baos.toByteArray()
  }

  private fun sendResultSet(
    output: BufferedOutputStream,
    startSeq: Int,
    headers: List<String>,
    rows: List<List<String>>,
  ) {
    var seq = startSeq
    // Column count packet
    sendPacket(output, seq++, lenEncInt(headers.size))

    // Column definition41 packets
    headers.forEach { col ->
      val colBaos = ByteArrayOutputStream()
      writeLenEncString(colBaos, "def") // catalog
      writeLenEncString(colBaos, "") // schema
      writeLenEncString(colBaos, "") // table
      writeLenEncString(colBaos, "") // org_table
      writeLenEncString(colBaos, col) // name
      writeLenEncString(colBaos, col) // org_name
      colBaos.write(0x0C) // length of fixed fields
      colBaos.write(0x2D); colBaos.write(0x00) // utf8mb4
      colBaos.write(0xFF); colBaos.write(0x00); colBaos.write(0x00); colBaos.write(0x00) // column length
      colBaos.write(0xFD) // MYSQL_TYPE_VAR_STRING / TEXT
      colBaos.write(0x00); colBaos.write(0x00) // flags
      colBaos.write(0x00) // decimals
      colBaos.write(0x00); colBaos.write(0x00) // filler
      sendPacket(output, seq++, colBaos.toByteArray())
    }

    // EOF packet
    sendPacket(output, seq++, byteArrayOf(0xFE.toByte(), 0x00, 0x00, 0x02, 0x00))

    // Row packets
    rows.forEach { row ->
      val rowBaos = ByteArrayOutputStream()
      headers.indices.forEach { i ->
        val cell = row.getOrNull(i)
        if (cell == null || cell == "NULL") {
          rowBaos.write(0xFB)
        } else {
          writeLenEncString(rowBaos, cell)
        }
      }
      sendPacket(output, seq++, rowBaos.toByteArray())
    }

    // EOF packet
    sendPacket(output, seq, byteArrayOf(0xFE.toByte(), 0x00, 0x00, 0x02, 0x00))
  }

  private fun lenEncInt(v: Int): ByteArray {
    return when {
      v < 251 -> byteArrayOf(v.toByte())
      v < 65536 -> byteArrayOf(0xFC.toByte(), (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
      else -> byteArrayOf(0xFD.toByte(), (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte())
    }
  }

  private fun writeLenEncString(baos: ByteArrayOutputStream, s: String) {
    val bytes = s.toByteArray(Charsets.UTF_8)
    baos.write(lenEncInt(bytes.size))
    baos.write(bytes)
  }

  private data class RawMySqlPacket(val sequenceId: Int, val payload: ByteArray)

  private fun readPacket(input: BufferedInputStream): RawMySqlPacket? {
    val hdr = ByteArray(4)
    var read = 0
    while (read < 4) {
      val r = input.read(hdr, read, 4 - read)
      if (r <= 0) return null
      read += r
    }
    val len = (hdr[0].toInt() and 0xFF) or ((hdr[1].toInt() and 0xFF) shl 8) or ((hdr[2].toInt() and 0xFF) shl 16)
    val seq = hdr[3].toInt() and 0xFF
    val payload = ByteArray(len)
    var bodyRead = 0
    while (bodyRead < len) {
      val r = input.read(payload, bodyRead, len - bodyRead)
      if (r <= 0) return null
      bodyRead += r
    }
    return RawMySqlPacket(seq, payload)
  }

  private fun sendPacket(output: BufferedOutputStream, seq: Int, payload: ByteArray) {
    val len = payload.size
    output.write(len and 0xFF)
    output.write((len shr 8) and 0xFF)
    output.write((len shr 16) and 0xFF)
    output.write(seq and 0xFF)
    output.write(payload)
    output.flush()
  }
}
