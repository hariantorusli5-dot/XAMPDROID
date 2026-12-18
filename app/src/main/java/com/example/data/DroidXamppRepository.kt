package com.example.data

import android.content.Context
import android.net.Uri
import com.example.model.AiProvider
import com.example.model.DbTable
import com.example.model.FsNode
import com.example.model.LogLevel
import com.example.model.ServerLog
import com.example.model.ServiceStatus
import com.example.model.UiPrefs
import java.io.File
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class PersistedAppState(
  val fs: Map<String, FsNode>,
  val services: Map<String, ServiceStatus>,
  val logs: List<ServerLog>,
  val databases: Map<String, Map<String, DbTable>>,
  val prefs: UiPrefs,
  val syncedDevicePaths: Set<String> = emptySet(),
)

data class ZipExtractReport(
  val extractedFiles: Int,
  val extractedDirs: Int,
  val skippedUnsafe: Int,
  val writtenVirtualPaths: List<String>,
)

class DroidXamppRepository(private val context: Context) {

  val workspaceRoot: File
    get() = File(context.filesDir, "workspace")

  val htdocsRoot: File
    get() = File(workspaceRoot, "htdocs").apply { if (!exists()) mkdirs() }

  private val metaFile: File
    get() = File(context.filesDir, "droidxampp_meta_v2.json")

  val sqlDbManager = LocalSqlDatabaseManager(context)
  val deviceFolderSync = DeviceFolderSyncManager(context)

  fun loadState(): PersistedAppState {
    ensureWorkspaceSeeded()
    sqlDbManager.ensureSeeded()

    val loadedMeta = loadMetadata()
    val fs = scanWorkspaceFs(loadedMeta.perms)
    val databases = sqlDbManager.readAllSnapshot()

    return PersistedAppState(
      fs = fs,
      services = loadedMeta.services,
      logs = loadedMeta.logs,
      databases = databases,
      prefs = loadedMeta.prefs,
      syncedDevicePaths = loadedMeta.syncedPaths,
    )
  }

  private fun ensureWorkspaceSeeded() {
    if (!workspaceRoot.exists()) {
      workspaceRoot.mkdirs()
      SeedDefaults.defaultFs().forEach { (path, node) ->
        val target = resolveWorkspaceFile(path) ?: return@forEach
        if (node.isDir) {
          target.mkdirs()
        } else {
          target.parentFile?.mkdirs()
          target.writeText(node.content, Charsets.UTF_8)
        }
      }
    }
  }

  fun resolveWorkspaceFile(virtualPath: String): File? {
    val cleanRel = virtualPath.trimStart('/')
    if (cleanRel.isEmpty()) return workspaceRoot.canonicalFile
    val canonicalBase = workspaceRoot.canonicalFile
    val target = File(canonicalBase, cleanRel).canonicalFile
    return if (target.path.startsWith(canonicalBase.path)) target else null
  }

  fun scanWorkspaceFs(permsMap: Map<String, String> = emptyMap()): Map<String, FsNode> {
    val result = linkedMapOf<String, FsNode>()
    val base = workspaceRoot.canonicalFile
    if (!base.exists()) base.mkdirs()

    fun walk(dir: File) {
      val children = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: return
      children.forEach { child ->
        val rel = "/" + child.canonicalFile.relativeTo(base).path.replace(File.separatorChar, '/')
        val defaultPerm = if (child.isDirectory) "0755" else "0644"
        val perm = permsMap[rel] ?: defaultPerm
        if (child.isDirectory) {
          result[rel] = FsNode(path = rel, isDir = true, perm = perm, mtimeMillis = child.lastModified())
          walk(child)
        } else {
          val ext = child.extension.lowercase()
          val text =
            if (ext in BINARY_FILE_EXTENSIONS || child.length() > 1_500_000L) {
              ""
            } else {
              try {
                child.readText(Charsets.UTF_8)
              } catch (_: Exception) {
                ""
              }
            }
          result[rel] =
            FsNode(
              path = rel,
              isDir = false,
              perm = perm,
              mtimeMillis = child.lastModified(),
              content = text,
              sizeBytes = child.length(),
            )
        }
      }
    }

    walk(base)
    return result
  }

  fun writeFileOnDisk(virtualPath: String, content: String): Long {
    val file = resolveWorkspaceFile(virtualPath) ?: return System.currentTimeMillis()
    file.parentFile?.mkdirs()
    file.writeText(content, Charsets.UTF_8)
    return file.lastModified()
  }

  fun writeBytesOnDisk(virtualPath: String, bytes: ByteArray): Long {
    val file = resolveWorkspaceFile(virtualPath) ?: return System.currentTimeMillis()
    file.parentFile?.mkdirs()
    file.writeBytes(bytes)
    return file.lastModified()
  }

  fun createDirOnDisk(virtualPath: String): Long {
    val dir = resolveWorkspaceFile(virtualPath) ?: return System.currentTimeMillis()
    dir.mkdirs()
    return dir.lastModified()
  }

  fun renameOnDisk(oldVirtualPath: String, newVirtualPath: String) {
    val oldFile = resolveWorkspaceFile(oldVirtualPath) ?: return
    val newFile = resolveWorkspaceFile(newVirtualPath) ?: return
    newFile.parentFile?.mkdirs()
    oldFile.renameTo(newFile)
  }

  fun deleteOnDisk(virtualPath: String) {
    val file = resolveWorkspaceFile(virtualPath) ?: return
    if (file.exists()) {
      file.deleteRecursively()
    }
  }

  fun copyOnDisk(srcVirtualPath: String, destVirtualPath: String) {
    val src = resolveWorkspaceFile(srcVirtualPath) ?: return
    val dest = resolveWorkspaceFile(destVirtualPath) ?: return
    if (!src.exists()) return
    src.copyRecursively(dest, overwrite = true)
  }

  fun applyChmodOnDisk(virtualPath: String, perm: String) {
    val file = resolveWorkspaceFile(virtualPath) ?: return
    if (!file.exists()) return
    val executable = perm.endsWith("5") || perm.endsWith("7")
    file.setExecutable(executable, false)
    file.setReadable(true, false)
    file.setWritable(true, true)
  }

  fun saveMetadata(
    services: Map<String, ServiceStatus>,
    logs: List<ServerLog>,
    prefs: UiPrefs,
    fs: Map<String, FsNode>,
    syncedDevicePaths: Set<String> = emptySet(),
  ) {
    val permsObj = JSONObject()
    fs.forEach { (path, node) -> permsObj.put(path, node.perm) }

    val root =
      JSONObject().apply {
        put("services", serializeServices(services))
        put("logs", serializeLogs(logs.takeLast(200)))
        put("prefs", serializePrefs(prefs))
        put("perms", permsObj)
        put("syncedPaths", JSONArray(syncedDevicePaths.sorted()))
      }
    val tmp = File(context.filesDir, "droidxampp_meta_v2.tmp")
    tmp.writeText(root.toString(), Charsets.UTF_8)
    tmp.renameTo(metaFile)
  }

  private data class LoadedMeta(
    val services: Map<String, ServiceStatus>,
    val logs: List<ServerLog>,
    val prefs: UiPrefs,
    val perms: Map<String, String>,
    val syncedPaths: Set<String>,
  )

  private fun loadMetadata(): LoadedMeta {
    if (!metaFile.exists()) {
      return LoadedMeta(
        services = SeedDefaults.defaultServices(),
        logs = SeedDefaults.defaultLogs(),
        prefs = UiPrefs(),
        perms = emptyMap(),
        syncedPaths = emptySet(),
      )
    }
    return try {
      val root = JSONObject(metaFile.readText(Charsets.UTF_8))
      val permsMap = mutableMapOf<String, String>()
      val permsObj = root.optJSONObject("perms")
      if (permsObj != null) {
        val keys = permsObj.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          permsMap[k] = permsObj.optString(k, "0644")
        }
      }
      val syncedSet = mutableSetOf<String>()
      val syncedArr = root.optJSONArray("syncedPaths")
      if (syncedArr != null) {
        for (i in 0 until syncedArr.length()) {
          val p = syncedArr.optString(i, "")
          if (p.isNotBlank()) syncedSet.add(p)
        }
      }
      LoadedMeta(
        services = parseServices(root.optJSONObject("services")) ?: SeedDefaults.defaultServices(),
        logs = parseLogs(root.optJSONArray("logs")) ?: SeedDefaults.defaultLogs(),
        prefs = parsePrefs(root.optJSONObject("prefs")) ?: UiPrefs(),
        perms = permsMap,
        syncedPaths = syncedSet,
      )
    } catch (_: Exception) {
      LoadedMeta(
        services = SeedDefaults.defaultServices(),
        logs = SeedDefaults.defaultLogs(),
        prefs = UiPrefs(),
        perms = emptyMap(),
        syncedPaths = emptySet(),
      )
    }
  }

  fun resetAll(): PersistedAppState {
    if (metaFile.exists()) metaFile.delete()
    if (workspaceRoot.exists()) workspaceRoot.deleteRecursively()
    ensureWorkspaceSeeded()
    sqlDbManager.resetAllDatabases()
    val state = loadState()
    saveMetadata(state.services, state.logs, state.prefs, state.fs, emptySet())
    return state
  }

  fun exportBackupJson(uri: Uri, fs: Map<String, FsNode>, databases: Map<String, Map<String, DbTable>>) {
    val root =
      JSONObject().apply {
        put("fs", serializeFs(fs))
        put("dbs", serializeDatabases(databases))
      }
    context.contentResolver.openOutputStream(uri)?.use { os ->
      os.write(root.toString(2).toByteArray(Charsets.UTF_8))
    }
  }

  fun importBackupJson(uri: Uri): Pair<Map<String, FsNode>?, Map<String, Map<String, DbTable>>?> {
    val text =
      context.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
        ?: throw IllegalStateException("Tidak dapat membaca file JSON.")
    val root = JSONObject(text)
    val parsedFs = parseFs(root.optJSONObject("fs"))
    val parsedDb = parseDatabases(root.optJSONObject("dbs") ?: root.optJSONObject("databases"))

    if (parsedFs != null) {
      if (workspaceRoot.exists()) workspaceRoot.deleteRecursively()
      workspaceRoot.mkdirs()
      parsedFs.forEach { (path, node) ->
        if (node.isDir) createDirOnDisk(path)
        else writeFileOnDisk(path, node.content)
      }
    }
    if (parsedDb != null) {
      sqlDbManager.importDatabasesFromSnapshot(parsedDb)
    }

    return (if (parsedFs != null) scanWorkspaceFs() else null) to
      (if (parsedDb != null) sqlDbManager.readAllSnapshot() else null)
  }

  fun exportZip(uri: Uri, fs: Map<String, FsNode>) {
    context.contentResolver.openOutputStream(uri)?.use { os ->
      ZipOutputStream(os).use { zos ->
        fs.values
          .filter { !it.isDir }
          .sortedBy { it.path }
          .forEach { node ->
            val entryName = node.path.trimStart('/')
            zos.putNextEntry(ZipEntry(entryName))
            zos.write(node.content.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
          }
      }
    }
  }

  fun importAndExtractZip(uri: Uri, targetVirtualDir: String): ZipExtractReport {
    val targetDir = resolveWorkspaceFile(targetVirtualDir)
      ?: throw IllegalArgumentException("Direktori tujuan tidak valid: $targetVirtualDir")
    if (!targetDir.exists()) targetDir.mkdirs()
    val stream =
      context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Tidak dapat membuka file .ZIP.")
    return stream.use { extractZipStream(it, targetDir, targetVirtualDir) }
  }

  fun extractWorkspaceZip(zipVirtualPath: String, targetVirtualDir: String): ZipExtractReport {
    val zipFile = resolveWorkspaceFile(zipVirtualPath)
      ?: throw IllegalArgumentException("File ZIP tidak valid: $zipVirtualPath")
    val targetDir = resolveWorkspaceFile(targetVirtualDir)
      ?: throw IllegalArgumentException("Direktori tujuan tidak valid: $targetVirtualDir")
    if (!zipFile.exists() || !zipFile.isFile) {
      throw IllegalStateException("File ZIP tidak ditemukan.")
    }
    if (!targetDir.exists()) targetDir.mkdirs()
    return zipFile.inputStream().use { extractZipStream(it, targetDir, targetVirtualDir) }
  }

  fun getDisplayNameFromUri(uri: Uri): String {
    var displayName = "file_impor"
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
      val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
      if (idx >= 0 && cursor.moveToFirst()) {
        displayName = cursor.getString(idx) ?: displayName
      }
    }
    return displayName
  }

  fun writeTextToUri(uri: Uri, content: String) {
    context.contentResolver.openOutputStream(uri)?.use { os ->
      os.write(content.toByteArray(Charsets.UTF_8))
    }
  }

  fun readFileFromUri(uri: Uri): Pair<String, String> {
    val displayName = getDisplayNameFromUri(uri)
    val text =
      context.contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
        ?: ""
    return displayName to text
  }

  fun readBytesFromUri(uri: Uri): Pair<String, ByteArray> {
    val displayName = getDisplayNameFromUri(uri)
    val bytes =
      context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("Tidak dapat membaca file dari perangkat.")
    return displayName to bytes
  }

  fun readSqlFileFromUri(uri: Uri): Pair<String, String> {
    val displayName = getDisplayNameFromUri(uri)
    val rawStream =
      context.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("Tidak dapat membuka file SQL dari perangkat.")
    val text =
      rawStream.use { input ->
        val pushback = PushbackInputStream(input, 2)
        val header = ByteArray(2)
        val readCount = pushback.read(header, 0, 2)
        if (readCount > 0) pushback.unread(header, 0, readCount)
        val isGzip =
          readCount == 2 &&
            (header[0].toInt() and 0xFF) == 0x1F &&
            (header[1].toInt() and 0xFF) == 0x8B
        val finalStream: InputStream = if (isGzip) GZIPInputStream(pushback) else pushback
        finalStream.bufferedReader(Charsets.UTF_8).readText().removePrefix("\uFEFF")
      }
    return displayName to text
  }

  private fun serializeFs(fs: Map<String, FsNode>): JSONObject =
    JSONObject().apply {
      fs.forEach { (path, node) ->
        put(
          path,
          JSONObject().apply {
            put("type", if (node.isDir) "dir" else "file")
            put("perm", node.perm)
            put("mtime", node.mtimeMillis)
            if (!node.isDir) put("content", node.content)
          },
        )
      }
    }

  private fun parseFs(obj: JSONObject?): Map<String, FsNode>? {
    if (obj == null) return null
    val result = linkedMapOf<String, FsNode>()
    val keys = obj.keys()
    while (keys.hasNext()) {
      val path = keys.next()
      val nodeObj = obj.optJSONObject(path) ?: continue
      val isDir = nodeObj.optString("type", "file") == "dir"
      val perm = nodeObj.optString("perm", if (isDir) "0755" else "0644")
      val mtime = nodeObj.optLong("mtime", System.currentTimeMillis())
      val content = if (isDir) "" else nodeObj.optString("content", "")
      result[path] = FsNode(path, isDir, perm, mtime, content)
    }
    return result.ifEmpty { null }
  }

  private fun serializeServices(services: Map<String, ServiceStatus>): JSONObject =
    JSONObject().apply {
      services.forEach { (id, s) ->
        put(
          id,
          JSONObject().apply {
            put("name", s.name)
            put("port", s.port)
            put("running", s.running)
            if (s.pid != null) put("pid", s.pid) else put("pid", JSONObject.NULL)
            put("info", s.info)
          },
        )
      }
    }

  private fun parseServices(obj: JSONObject?): Map<String, ServiceStatus>? {
    if (obj == null) return null
    val result = linkedMapOf<String, ServiceStatus>()
    val keys = obj.keys()
    while (keys.hasNext()) {
      val id = keys.next()
      val o = obj.optJSONObject(id) ?: continue
      val rawName = o.optString("name", id)
      val rawInfo = o.optString("info", "")
      val isLegacyMysql = id == "mysql" && rawName.contains("SQLite", ignoreCase = true)
      result[id] =
        ServiceStatus(
          id = id,
          name = if (isLegacyMysql) "MySQL / MariaDB Engine" else rawName,
          port = o.optInt("port", 8080),
          running = o.optBoolean("running", false),
          pid = if (o.isNull("pid")) null else o.optInt("pid"),
          info = if (isLegacyMysql) "MySQL Wire TCP + SQLite3 • phpMyAdmin" else rawInfo,
        )
    }
    return result.ifEmpty { null }
  }

  private fun serializeLogs(logs: List<ServerLog>): JSONArray =
    JSONArray().apply {
      logs.forEach { log ->
        put(
          JSONObject().apply {
            put("id", log.id)
            put("ts", log.ts)
            put("level", log.level.name)
            put("svc", log.service)
            put("msg", log.message)
          },
        )
      }
    }

  private fun parseLogs(arr: JSONArray?): List<ServerLog>? {
    if (arr == null) return null
    val result = mutableListOf<ServerLog>()
    for (i in 0 until arr.length()) {
      val o = arr.optJSONObject(i) ?: continue
      val lvl =
        try {
          LogLevel.valueOf(o.optString("level", "INFO"))
        } catch (_: Exception) {
          LogLevel.INFO
        }
      result.add(
        ServerLog(
          id = o.optLong("id", i.toLong() + 1L),
          ts = o.optString("ts", "00:00:00"),
          level = lvl,
          service = o.optString("svc", "system"),
          message = o.optString("msg", ""),
        ),
      )
    }
    return result
  }

  private fun serializeDatabases(dbs: Map<String, Map<String, DbTable>>): JSONObject =
    JSONObject().apply {
      dbs.forEach { (dbName, tables) ->
        put(
          dbName,
          JSONObject().apply {
            tables.forEach { (tblName, tbl) ->
              put(
                tblName,
                JSONObject().apply {
                  put("columns", JSONArray(tbl.columns))
                  put(
                    "rows",
                    JSONArray().apply {
                      tbl.rows.forEach { row ->
                        put(
                          JSONObject().apply {
                            row.forEach { (k, v) -> put(k, v) }
                          },
                        )
                      }
                    },
                  )
                },
              )
            }
          },
        )
      }
    }

  private fun parseDatabases(obj: JSONObject?): Map<String, Map<String, DbTable>>? {
    if (obj == null) return null
    val res = linkedMapOf<String, Map<String, DbTable>>()
    val dbKeys = obj.keys()
    while (dbKeys.hasNext()) {
      val dbName = dbKeys.next()
      val dbObj = obj.optJSONObject(dbName) ?: continue
      val tables = linkedMapOf<String, DbTable>()
      val tblKeys = dbObj.keys()
      while (tblKeys.hasNext()) {
        val tblName = tblKeys.next()
        val tblObj = dbObj.optJSONObject(tblName) ?: continue
        val colsArr = tblObj.optJSONArray("columns") ?: JSONArray()
        val cols = (0 until colsArr.length()).map { colsArr.optString(it) }
        val rowsArr = tblObj.optJSONArray("rows") ?: JSONArray()
        val rows = mutableListOf<Map<String, String>>()
        for (i in 0 until rowsArr.length()) {
          val rowObj = rowsArr.optJSONObject(i) ?: continue
          val map = linkedMapOf<String, String>()
          cols.forEach { c -> map[c] = rowObj.optString(c, "") }
          rows.add(map)
        }
        tables[tblName] = DbTable(cols, rows)
      }
      res[dbName] = tables
    }
    return res.ifEmpty { null }
  }

  private fun serializePrefs(p: UiPrefs): JSONObject =
    JSONObject().apply {
      put("darkTheme", p.darkTheme)
      put("fontSizeSp", p.fontSizeSp.toDouble())
      put("wordWrap", p.wordWrap)
      put("railCollapsed", p.railCollapsed)
      if (p.deviceTreeUri != null) put("deviceTreeUri", p.deviceTreeUri)
      if (p.deviceFolderName != null) put("deviceFolderName", p.deviceFolderName)
      put("autoSyncDeviceFolder", p.autoSyncDeviceFolder)
      put("aiProvider", p.aiProvider.name)
      put("ollamaBaseUrl", p.ollamaBaseUrl)
      put("ollamaModel", p.ollamaModel)
      put("lmStudioBaseUrl", p.lmStudioBaseUrl)
      put("lmStudioModel", p.lmStudioModel)
    }

  private fun parsePrefs(obj: JSONObject?): UiPrefs? {
    if (obj == null) return null
    val provider =
      try {
        AiProvider.valueOf(obj.optString("aiProvider", AiProvider.OLLAMA.name))
      } catch (_: Exception) {
        AiProvider.OLLAMA
      }
    return UiPrefs(
      darkTheme = obj.optBoolean("darkTheme", true),
      fontSizeSp = obj.optDouble("fontSizeSp", 13.5).toFloat(),
      wordWrap = obj.optBoolean("wordWrap", false),
      railCollapsed = obj.optBoolean("railCollapsed", false),
      deviceTreeUri = obj.optString("deviceTreeUri", "").ifBlank { null },
      deviceFolderName = obj.optString("deviceFolderName", "").ifBlank { null },
      autoSyncDeviceFolder = obj.optBoolean("autoSyncDeviceFolder", true),
      aiProvider = provider,
      ollamaBaseUrl = obj.optString("ollamaBaseUrl", "http://10.0.2.2:11434").ifBlank { "http://10.0.2.2:11434" },
      ollamaModel = obj.optString("ollamaModel", "qwen2.5-coder:7b").ifBlank { "qwen2.5-coder:7b" },
      lmStudioBaseUrl = obj.optString("lmStudioBaseUrl", "http://10.0.2.2:1234").ifBlank { "http://10.0.2.2:1234" },
      lmStudioModel = obj.optString("lmStudioModel", "local-model").ifBlank { "local-model" },
    )
  }
}

private val BINARY_FILE_EXTENSIONS =
  setOf("png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "woff", "woff2", "ttf", "otf", "eot", "pdf", "zip", "gz", "tar")

private val UNSAFE_EXECUTABLE_EXTENSIONS =
  setOf("dex", "jar", "so", "apk", "exe", "dll", "bat", "msi")

internal fun extractZipStream(
  inputStream: InputStream,
  targetDirFile: File,
  targetVirtualDir: String,
): ZipExtractReport {
  val canonicalBase = targetDirFile.canonicalFile
  val basePrefix = canonicalBase.path.trimEnd(File.separatorChar) + File.separator
  val virtualBase = if (targetVirtualDir == "/") "" else targetVirtualDir.trimEnd('/')

  var filesCount = 0
  var dirsCount = 0
  var skippedUnsafe = 0
  val writtenPaths = mutableListOf<String>()

  ZipInputStream(inputStream).use { zis ->
    val buf = ByteArray(8192)
    while (true) {
      val entry = zis.nextEntry ?: break
      val rawName = entry.name.replace('\\', '/').trimStart('/')
      if (rawName.isBlank() || rawName.startsWith("__MACOSX/")) {
        zis.closeEntry()
        continue
      }
      val resolved = File(canonicalBase, rawName).canonicalFile
      if (resolved.path != canonicalBase.path && !resolved.path.startsWith(basePrefix)) {
        skippedUnsafe++
        zis.closeEntry()
        continue
      }

      if (entry.isDirectory) {
        if (!resolved.exists() && resolved.mkdirs()) {
          dirsCount++
        }
        val rel = resolved.path.removePrefix(canonicalBase.path).replace(File.separatorChar, '/').trim('/')
        if (rel.isNotEmpty()) writtenPaths.add("$virtualBase/$rel")
      } else {
        val ext = resolved.extension.lowercase()
        if (ext in UNSAFE_EXECUTABLE_EXTENSIONS) {
          skippedUnsafe++
          zis.closeEntry()
          continue
        }
        resolved.parentFile?.mkdirs()
        resolved.outputStream().use { out ->
          while (true) {
            val len = zis.read(buf)
            if (len <= 0) break
            out.write(buf, 0, len)
          }
        }
        filesCount++
        val rel = resolved.path.removePrefix(canonicalBase.path).replace(File.separatorChar, '/').trim('/')
        if (rel.isNotEmpty()) writtenPaths.add("$virtualBase/$rel")
      }
      zis.closeEntry()
    }
  }

  return ZipExtractReport(
    extractedFiles = filesCount,
    extractedDirs = dirsCount,
    skippedUnsafe = skippedUnsafe,
    writtenVirtualPaths = writtenPaths,
  )
}
