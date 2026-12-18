package com.example.engine

import com.example.ai.normalizeBaseUrl
import com.example.ai.parseOllamaStreamDelta
import com.example.data.LocalSqlDatabaseManager
import com.example.data.SeedDefaults
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

enum class TerminalLineKind {
  COMMAND,
  STDOUT,
  STDERR,
  SUCCESS,
  INFO,
}

data class TerminalLine(
  val id: Long,
  val text: String,
  val kind: TerminalLineKind = TerminalLineKind.STDOUT,
)

data class TerminalExecOutcome(
  val nextWorkspaceCwd: String,
  val nextEnv: Map<String, String>,
  val fsMutated: Boolean,
  val dbMutated: Boolean,
  val requestClear: Boolean = false,
  val requestSyncDevice: Boolean = false,
  val nextOllamaBaseUrl: String? = null,
  val nextOllamaModel: String? = null,
  val switchToOllamaProvider: Boolean = false,
)

class TerminalEngine(
  private val workspaceRootProvider: () -> File,
  private val sqlDbManager: LocalSqlDatabaseManager,
  private val phpRunningProvider: () -> Boolean,
  private val mysqlRunningProvider: () -> Boolean,
  private val apachePortProvider: () -> Int,
  private val mysqlPortProvider: () -> Int,
  private val ollamaBaseUrlProvider: () -> String = { "http://10.0.2.2:11434" },
) {

  private val blockedBinaryExtensions = setOf("dex", "jar", "so", "apk", "aab", "exe", "dll", "dylib", "elf", "bin")

  @Volatile private var activeConn: HttpURLConnection? = null
  @Volatile private var activeProc: Process? = null
  @Volatile private var cancelRequested = false

  fun cancelActiveExecution() {
    cancelRequested = true
    runCatching { activeConn?.disconnect() }
    runCatching { activeProc?.destroyForcibly() }
  }

  fun execute(
    rawCommand: String,
    currentWorkspaceCwd: String,
    env: Map<String, String>,
    onLine: (TerminalLineKind, String) -> Unit,
  ): TerminalExecOutcome {
    cancelRequested = false
    val cmd = rawCommand.trim()
    if (cmd.isEmpty()) {
      return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
    }

    // Intercept piped Ollama official installer script (e.g. `curl -fsSL https://ollama.com/install.sh | sh`)
    if (cmd.contains("ollama.com/install.sh", ignoreCase = true)) {
      return handleOllama(listOf("install"), currentWorkspaceCwd, env, onLine)
    }

    val args = splitShellArgs(cmd)
    val head = args.firstOrNull().orEmpty()
    val hasShellOperators = hasUnquotedShellOperators(cmd)

    if (!hasShellOperators) {
      when (head.lowercase()) {
        "clear", "cls" -> {
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false, requestClear = true)
        }
        "help" -> {
          printHelp(onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        "pwd" -> {
          onLine(TerminalLineKind.STDOUT, currentWorkspaceCwd)
          onLine(TerminalLineKind.INFO, "Real path: ${resolveRealDir(currentWorkspaceCwd).absolutePath}")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        "cd" -> {
          val target = args.getOrNull(1) ?: "/htdocs"
          val nextCwd = normalizeWorkspacePath(currentWorkspaceCwd, target)
          val realDir = resolveRealDir(nextCwd)
          return if (realDir.exists() && realDir.isDirectory) {
            TerminalExecOutcome(nextCwd, env, fsMutated = false, dbMutated = false)
          } else {
            onLine(TerminalLineKind.STDERR, "sh: cd: $target: Direktori tidak ditemukan")
            TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
          }
        }
        "export" -> {
          val nextEnv = env.toMutableMap()
          var nextOllamaHost: String? = null
          args.drop(1).forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
              val k = pair.substring(0, eq)
              val v = pair.substring(eq + 1)
              nextEnv[k] = v
              if (k == "OLLAMA_HOST" && v.isNotBlank()) {
                nextOllamaHost = normalizeBaseUrl(v)
              }
            }
          }
          onLine(TerminalLineKind.SUCCESS, "Environment diperbarui.")
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = nextEnv,
            fsMutated = false,
            dbMutated = false,
            nextOllamaBaseUrl = nextOllamaHost,
          )
        }
        "sync-device" -> {
          onLine(TerminalLineKind.INFO, "Menyinkronkan seluruh workspace & library ke Folder Perangkat...")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false, requestSyncDevice = true)
        }
        "ollama" -> {
          return handleOllama(args.drop(1), currentWorkspaceCwd, env, onLine)
        }
        "npm" -> {
          val mutated = handleNpm(args.drop(1), onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = mutated, dbMutated = false)
        }
        "composer" -> {
          val mutated = handleComposer(args.drop(1), onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = mutated, dbMutated = false)
        }
        "pkg" -> {
          val sub = args.getOrNull(1)?.lowercase()
          val pkgTarget = args.getOrNull(2)?.lowercase()
          if ((sub == "install" || sub == "add") && pkgTarget == "ollama") {
            return handleOllama(listOf("install") + args.drop(3), currentWorkspaceCwd, env, onLine)
          }
          val mutated = handlePkgShortcut(args.drop(1), onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = mutated, dbMutated = false)
        }
        "curl", "wget" -> {
          val mutated = handleDownload(head.lowercase(), args.drop(1), currentWorkspaceCwd, onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = mutated, dbMutated = false)
        }
        "php" -> {
          handlePhpCli(args.drop(1), currentWorkspaceCwd, onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        "mysql", "mysqldump" -> {
          val dbMutated = handleMysqlCli(head.lowercase(), args.drop(1), currentWorkspaceCwd, onLine)
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = dbMutated)
        }
      }
    }

    // Fallback: real Android /system/bin/sh execution rooted in current workspace dir
    val realCwd = resolveRealDir(currentWorkspaceCwd)
    runSystemShell(cmd, realCwd, currentWorkspaceCwd, env, onLine)

    // Detect if workspace filesystem could have been modified by shell commands
    val mayMutateFs =
      Regex("\\b(mkdir|touch|rm|cp|mv|chmod|echo|printf|tee|cat|unzip|tar)\\b").containsMatchIn(cmd) ||
        cmd.contains(">")
    return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = mayMutateFs, dbMutated = false)
  }

  private fun printHelp(onLine: (TerminalLineKind, String) -> Unit) {
    val lines =
      listOf(
        "=== DroidXAMPP Full Terminal & Package Manager ===",
        "",
        "AI Lokal (Ollama CLI Bridge):",
        "  ollama install [model]   Aktifkan bridge Ollama & pasang model (mis: qwen2.5-coder:3b)",
        "  ollama pull <model>      Unduh & pasang model ke server Ollama (stream progress)",
        "  ollama list | ps         Lihat daftar model terpasang / aktif di RAM/VRAM",
        "  ollama run <model> [teks] Uji & jalankan chat model langsung di Terminal",
        "  ollama host <url>        Set alamat daemon Ollama (10.0.2.2:11434 / 127.0.0.1:11434)",
        "  ollama use <model>       Pilih model aktif untuk Asisten AI DroidXAMPP",
        "  ollama rm <model>        Hapus model dari server Ollama",
        "",
        "Manajemen Library JS/CSS (npm registry):",
        "  npm install <paket>      Pasang library ke /htdocs/node_modules/<paket>",
        "  npm search <kata>        Cari paket di registry.npmjs.org",
        "  npm list                 Lihat paket npm terpasang",
        "  npm uninstall <paket>    Hapus paket npm",
        "",
        "Manajemen Library PHP (Packagist / Composer):",
        "  composer require <v/p>   Pasang library PHP ke /htdocs/vendor/ (+ autoload.php)",
        "  composer show            Lihat paket Composer terpasang",
        "  composer remove <v/p>    Hapus paket Composer",
        "",
        "Shortcut & Unduhan Cepat:",
        "  pkg list                 Daftar library populer siap pasang",
        "  pkg install <nama>       Pasang cepat (ollama, axios, bootstrap, tailwind, monolog, dll)",
        "  curl <url> [-o file]     Ambil konten / unduh file via HTTPS",
        "  wget <url> [-O file]     Unduh file ke direktori aktif",
        "",
        "Runtime & Database CLI:",
        "  php -v | php <file.php>  Jalankan skrip PHP lokal",
        "  mysql [db] -e \"SQL\"      Jalankan kueri MySQL langsung",
        "  mysqldump <db>           Cetak dump SQL database",
        "",
        "Shell Linux & File (/system/bin/sh):",
        "  cd, pwd, ls, mkdir, touch, cat, grep, find, rm, cp, mv, chmod, df, uname, ps, env",
        "  sync-device              Sinkronkan workspace/library ke Folder Perangkat",
        "  clear                    Bersihkan layar terminal",
      )
    lines.forEach { onLine(TerminalLineKind.INFO, it) }
  }

  private fun handlePkgShortcut(args: List<String>, onLine: (TerminalLineKind, String) -> Unit): Boolean {
    val sub = args.firstOrNull()?.lowercase() ?: "list"
    val shortcuts =
      linkedMapOf(
        "axios" to ("npm" to "axios"),
        "jquery" to ("npm" to "jquery"),
        "bootstrap" to ("npm" to "bootstrap"),
        "tailwind" to ("npm" to "@tailwindcss/browser"),
        "alpinejs" to ("npm" to "alpinejs"),
        "chartjs" to ("npm" to "chart.js"),
        "sweetalert2" to ("npm" to "sweetalert2"),
        "lodash" to ("npm" to "lodash"),
        "monolog" to ("composer" to "monolog/monolog"),
        "phpmailer" to ("composer" to "phpmailer/phpmailer"),
        "guzzle" to ("composer" to "guzzlehttp/guzzle"),
        "carbon" to ("composer" to "nesbot/carbon"),
      )

    if (sub == "list") {
      onLine(TerminalLineKind.INFO, "Library & AI populer siap pasang:")
      onLine(TerminalLineKind.STDOUT, "  pkg install %-14s -> Ollama CLI Bridge + Model AI Lokal".format("ollama"))
      shortcuts.forEach { (alias, pair) ->
        onLine(TerminalLineKind.STDOUT, "  pkg install %-14s -> %s (%s)".format(alias, pair.second, pair.first))
      }
      return false
    }

    if (sub == "install" || sub == "add") {
      val name = args.getOrNull(1)?.lowercase()
      if (name.isNullOrBlank()) {
        onLine(TerminalLineKind.STDERR, "Contoh: pkg install bootstrap")
        return false
      }
      val mapped = shortcuts[name]
      return if (mapped != null) {
        if (mapped.first == "npm") handleNpm(listOf("install", mapped.second), onLine)
        else handleComposer(listOf("require", mapped.second), onLine)
      } else if (name.contains("/")) {
        handleComposer(listOf("require", name), onLine)
      } else {
        handleNpm(listOf("install", name), onLine)
      }
    }
    onLine(TerminalLineKind.STDERR, "Sub-perintah pkg tidak dikenal: $sub (gunakan 'pkg list' atau 'pkg install <nama>')")
    return false
  }

  /* ==================== NPM PACKAGE INSTALLER ==================== */

  private fun handleNpm(args: List<String>, onLine: (TerminalLineKind, String) -> Unit): Boolean {
    val sub = args.firstOrNull()?.lowercase() ?: ""
    val htdocs = File(workspaceRootProvider(), "htdocs").apply { mkdirs() }
    val nodeModules = File(htdocs, "node_modules")

    when (sub) {
      "init" -> {
        val pkgFile = File(htdocs, "package.json")
        if (!pkgFile.exists()) {
          val initJson =
            JSONObject().apply {
              put("name", "droidxampp-web-app")
              put("version", "1.0.0")
              put("dependencies", JSONObject())
            }
          pkgFile.writeText(initJson.toString(2), Charsets.UTF_8)
        }
        onLine(TerminalLineKind.SUCCESS, "package.json dibuat di /htdocs/package.json")
        return true
      }
      "list", "ls" -> {
        val pkgFile = File(htdocs, "package.json")
        if (!pkgFile.exists()) {
          onLine(TerminalLineKind.INFO, "(Belum ada paket npm di /htdocs/package.json)")
          return false
        }
        val obj = JSONObject(pkgFile.readText(Charsets.UTF_8))
        val deps = obj.optJSONObject("dependencies")
        if (deps == null || deps.length() == 0) {
          onLine(TerminalLineKind.INFO, "(dependencies kosong)")
        } else {
          onLine(TerminalLineKind.INFO, "Paket npm terpasang di /htdocs/node_modules:")
          val keys = deps.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            onLine(TerminalLineKind.STDOUT, "  ├── $k@${deps.optString(k)}")
          }
        }
        return false
      }
      "search" -> {
        val query = args.drop(1).joinToString(" ").trim()
        if (query.isBlank()) {
          onLine(TerminalLineKind.STDERR, "Contoh: npm search chart")
          return false
        }
        onLine(TerminalLineKind.INFO, "Mencari '$query' di registry.npmjs.org...")
        return try {
          val url = "https://registry.npmjs.org/-/v1/search?text=${URLEncoder.encode(query, "UTF-8")}&size=8"
          val json = JSONObject(httpGetText(url))
          val objects = json.optJSONArray("objects") ?: JSONArray()
          if (objects.length() == 0) {
            onLine(TerminalLineKind.INFO, "Tidak ada hasil untuk '$query'.")
          } else {
            for (i in 0 until objects.length()) {
              val p = objects.optJSONObject(i)?.optJSONObject("package") ?: continue
              val name = p.optString("name")
              val ver = p.optString("version")
              val desc = p.optString("description").take(64)
              onLine(TerminalLineKind.STDOUT, "  $name@$ver — $desc")
            }
          }
          false
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Gagal mencari di npm: ${e.message}")
          false
        }
      }
      "uninstall", "remove", "rm" -> {
        val pkgs = args.drop(1).filter { !it.startsWith("-") }
        if (pkgs.isEmpty()) {
          onLine(TerminalLineKind.STDERR, "Sebutkan nama paket. Contoh: npm uninstall axios")
          return false
        }
        var changed = false
        val pkgFile = File(htdocs, "package.json")
        val pkgJson = if (pkgFile.exists()) runCatching { JSONObject(pkgFile.readText(Charsets.UTF_8)) }.getOrNull() else null
        val deps = pkgJson?.optJSONObject("dependencies")
        pkgs.forEach { name ->
          val dir = File(nodeModules, name)
          if (dir.exists()) {
            dir.deleteRecursively()
            changed = true
          }
          deps?.remove(name)
          onLine(TerminalLineKind.SUCCESS, "Paket $name dihapus.")
        }
        if (pkgJson != null) pkgFile.writeText(pkgJson.toString(2), Charsets.UTF_8)
        return changed
      }
      "install", "i", "add" -> {
        val targets = args.drop(1).filter { !it.startsWith("-") }
        if (targets.isEmpty()) {
          onLine(TerminalLineKind.STDERR, "Sebutkan nama paket. Contoh: npm install axios")
          return false
        }
        var anyInstalled = false
        val pkgFile = File(htdocs, "package.json")
        val rootPkgJson =
          if (pkgFile.exists()) runCatching { JSONObject(pkgFile.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
          else JSONObject().apply {
            put("name", "droidxampp-web-app")
            put("version", "1.0.0")
          }
        val depsObj = rootPkgJson.optJSONObject("dependencies") ?: JSONObject().also { rootPkgJson.put("dependencies", it) }

        targets.forEach { spec ->
          val (pkgName, versionSpec) = parseNpmSpec(spec)
          onLine(TerminalLineKind.INFO, "Menghubungi registry.npmjs.org untuk $pkgName@$versionSpec...")
          try {
            val encodedPkg = pkgName.replace("/", "%2F")
            val metaUrl = "https://registry.npmjs.org/$encodedPkg/$versionSpec"
            val meta = JSONObject(httpGetText(metaUrl))
            val resolvedVer = meta.optString("version", "latest")
            val dist = meta.optJSONObject("dist")
            val tarballUrl = dist?.optString("tarball").orEmpty()
            if (tarballUrl.isBlank()) {
              onLine(TerminalLineKind.STDERR, "Tarball tidak ditemukan untuk $pkgName.")
              return@forEach
            }

            onLine(TerminalLineKind.INFO, "Mengunduh $pkgName@$resolvedVer...")
            val pkgTargetDir = File(nodeModules, pkgName)
            if (pkgTargetDir.exists()) pkgTargetDir.deleteRecursively()
            pkgTargetDir.mkdirs()

            val fileCount = extractNpmTarball(tarballUrl, pkgTargetDir)
            depsObj.put(pkgName, "^$resolvedVer")
            anyInstalled = true

            val mainFile = meta.optString("jsdelivr").ifBlank { meta.optString("browser") }.ifBlank { meta.optString("main", "index.js") }.trimStart('.', '/')
            onLine(TerminalLineKind.SUCCESS, "+ $pkgName@$resolvedVer terpasang ($fileCount file di /htdocs/node_modules/$pkgName)")
            onLine(TerminalLineKind.INFO, "  Pakai di HTML: <script src=\"node_modules/$pkgName/$mainFile\"></script>")
          } catch (e: Exception) {
            onLine(TerminalLineKind.STDERR, "Gagal memasang $pkgName: ${e.message}")
          }
        }
        if (anyInstalled) {
          pkgFile.writeText(rootPkgJson.toString(2), Charsets.UTF_8)
        }
        return anyInstalled
      }
      else -> {
        onLine(TerminalLineKind.STDERR, "Perintah npm tersedia: install, search, list, uninstall, init")
        return false
      }
    }
  }

  private fun parseNpmSpec(spec: String): Pair<String, String> {
    if (spec.startsWith("@")) {
      val secondAt = spec.indexOf('@', startIndex = 1)
      return if (secondAt > 0) spec.substring(0, secondAt) to spec.substring(secondAt + 1)
      else spec to "latest"
    }
    val idx = spec.indexOf('@')
    return if (idx > 0) spec.substring(0, idx) to spec.substring(idx + 1)
    else spec to "latest"
  }

  private fun extractNpmTarball(tarballUrl: String, targetDir: File): Int {
    val conn = (URL(tarballUrl).openConnection() as HttpURLConnection).apply {
      connectTimeout = 15_000
      readTimeout = 30_000
      setRequestProperty("User-Agent", "DroidXAMPP-Terminal/1.0")
    }
    var extracted = 0
    val canonicalTarget = targetDir.canonicalFile
    conn.inputStream.use { rawIn ->
      GZIPInputStream(BufferedInputStream(rawIn)).use { gzIn ->
        val header = ByteArray(512)
        while (true) {
          if (!readFully(gzIn, header)) break
          if (header.all { it == 0.toByte() }) break

          val nameRaw = extractNullTermString(header, 0, 100)
          val prefixRaw = extractNullTermString(header, 345, 155)
          val fullName = if (prefixRaw.isNotEmpty()) "$prefixRaw/$nameRaw" else nameRaw
          val sizeStr = extractNullTermString(header, 124, 12).trim()
          val size = sizeStr.toLongOrNull(8) ?: 0L
          val typeFlag = header[156].toInt().toChar()

          val rel = fullName.removePrefix("package/").trimStart('/')
          val ext = rel.substringAfterLast('.', "").lowercase()
          val shouldWrite =
            (typeFlag == '0' || typeFlag == '\u0000') &&
              rel.isNotEmpty() &&
              !rel.contains("..") &&
              ext !in blockedBinaryExtensions &&
              size <= 5 * 1024 * 1024

          if (shouldWrite) {
            val outFile = File(canonicalTarget, rel).canonicalFile
            if (outFile.path.startsWith(canonicalTarget.path)) {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { out ->
                copyFixedBytes(gzIn, out, size)
              }
              extracted++
            } else {
              skipFixedBytes(gzIn, size)
            }
          } else {
            skipFixedBytes(gzIn, size)
          }

          val padding = (512 - (size % 512).toInt()) % 512
          if (padding > 0) skipFixedBytes(gzIn, padding.toLong())
        }
      }
    }
    return extracted
  }

  /* ==================== COMPOSER PHP INSTALLER ==================== */

  private fun handleComposer(args: List<String>, onLine: (TerminalLineKind, String) -> Unit): Boolean {
    val sub = args.firstOrNull()?.lowercase() ?: ""
    val htdocs = File(workspaceRootProvider(), "htdocs").apply { mkdirs() }
    val vendorDir = File(htdocs, "vendor")

    when (sub) {
      "show", "list" -> {
        val compFile = File(htdocs, "composer.json")
        if (!compFile.exists()) {
          onLine(TerminalLineKind.INFO, "(Belum ada paket Composer di /htdocs/composer.json)")
          return false
        }
        val obj = JSONObject(compFile.readText(Charsets.UTF_8))
        val req = obj.optJSONObject("require")
        if (req == null || req.length() == 0) {
          onLine(TerminalLineKind.INFO, "(require kosong)")
        } else {
          onLine(TerminalLineKind.INFO, "Paket Composer terpasang di /htdocs/vendor:")
          val keys = req.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            onLine(TerminalLineKind.STDOUT, "  ├── $k : ${req.optString(k)}")
          }
        }
        return false
      }
      "remove", "uninstall" -> {
        val pkgs = args.drop(1).filter { !it.startsWith("-") }
        if (pkgs.isEmpty()) {
          onLine(TerminalLineKind.STDERR, "Contoh: composer remove monolog/monolog")
          return false
        }
        val compFile = File(htdocs, "composer.json")
        val obj = if (compFile.exists()) runCatching { JSONObject(compFile.readText(Charsets.UTF_8)) }.getOrNull() else null
        val req = obj?.optJSONObject("require")
        var changed = false
        pkgs.forEach { p ->
          val target = File(vendorDir, p)
          if (target.exists()) {
            target.deleteRecursively()
            changed = true
          }
          req?.remove(p)
          onLine(TerminalLineKind.SUCCESS, "Paket $p dihapus.")
        }
        if (obj != null) compFile.writeText(obj.toString(2), Charsets.UTF_8)
        return changed
      }
      "require", "install" -> {
        val targets = args.drop(1).filter { !it.startsWith("-") && it.contains("/") }
        if (targets.isEmpty()) {
          onLine(TerminalLineKind.STDERR, "Sebutkan vendor/paket. Contoh: composer require monolog/monolog")
          return false
        }
        val compFile = File(htdocs, "composer.json")
        val compJson =
          if (compFile.exists()) runCatching { JSONObject(compFile.readText(Charsets.UTF_8)) }.getOrElse { JSONObject() }
          else JSONObject().apply { put("name", "droidxampp/app") }
        val reqObj = compJson.optJSONObject("require") ?: JSONObject().also { compJson.put("require", it) }

        var anyInstalled = false
        targets.forEach { pkg ->
          val cleanPkg = pkg.substringBefore(":").lowercase()
          onLine(TerminalLineKind.INFO, "Mengambil metadata Packagist untuk $cleanPkg...")
          try {
            val packUrl = "https://repo.packagist.org/p2/$cleanPkg.json"
            val root = JSONObject(httpGetText(packUrl))
            val versions = root.optJSONObject("packages")?.optJSONArray(cleanPkg)
            if (versions == null || versions.length() == 0) {
              onLine(TerminalLineKind.STDERR, "Paket $cleanPkg tidak ditemukan di Packagist.")
              return@forEach
            }
            var chosen: JSONObject? = null
            for (i in 0 until versions.length()) {
              val v = versions.optJSONObject(i) ?: continue
              val verName = v.optString("version")
              if (!verName.contains("dev", ignoreCase = true) && !verName.contains("alpha", ignoreCase = true) && !verName.contains("beta", ignoreCase = true)) {
                chosen = v
                break
              }
            }
            if (chosen == null) chosen = versions.optJSONObject(0)
            val resolvedVer = chosen?.optString("version", "latest") ?: "latest"
            val distUrl = chosen?.optJSONObject("dist")?.optString("url").orEmpty()
            if (distUrl.isBlank()) {
              onLine(TerminalLineKind.STDERR, "Arsip distribusi tidak tersedia untuk $cleanPkg.")
              return@forEach
            }

            onLine(TerminalLineKind.INFO, "Mengunduh $cleanPkg ($resolvedVer)...")
            val pkgDir = File(vendorDir, cleanPkg)
            if (pkgDir.exists()) pkgDir.deleteRecursively()
            pkgDir.mkdirs()

            val count = extractComposerZip(distUrl, pkgDir)
            reqObj.put(cleanPkg, resolvedVer)
            anyInstalled = true
            onLine(TerminalLineKind.SUCCESS, "+ $cleanPkg ($resolvedVer) terpasang ($count file di /htdocs/vendor/$cleanPkg)")
          } catch (e: Exception) {
            onLine(TerminalLineKind.STDERR, "Gagal memasang $cleanPkg: ${e.message}")
          }
        }
        if (anyInstalled) {
          compFile.writeText(compJson.toString(2), Charsets.UTF_8)
          writeComposerAutoload(vendorDir)
          onLine(TerminalLineKind.INFO, "  Pakai di PHP: require __DIR__ . '/vendor/autoload.php';")
        }
        return anyInstalled
      }
      else -> {
        onLine(TerminalLineKind.STDERR, "Perintah composer tersedia: require <vendor/paket>, show, remove <vendor/paket>")
        return false
      }
    }
  }

  private fun extractComposerZip(zipUrl: String, targetDir: File): Int {
    val conn = (URL(zipUrl).openConnection() as HttpURLConnection).apply {
      connectTimeout = 15_000
      readTimeout = 30_000
      instanceFollowRedirects = true
      setRequestProperty("User-Agent", "DroidXAMPP-Composer/1.0")
    }
    var count = 0
    val canonicalTarget = targetDir.canonicalFile
    ZipInputStream(BufferedInputStream(conn.inputStream)).use { zis ->
      val buf = ByteArray(8192)
      while (true) {
        val entry = zis.nextEntry ?: break
        if (!entry.isDirectory) {
          // GitHub zipballs wrap files inside a single top-level directory `<repo>-<sha>/`
          val rawName = entry.name
          val rel = if (rawName.contains('/')) rawName.substringAfter('/') else rawName
          val ext = rel.substringAfterLast('.', "").lowercase()
          if (rel.isNotBlank() && !rel.contains("..") && ext !in blockedBinaryExtensions) {
            val outFile = File(canonicalTarget, rel).canonicalFile
            if (outFile.path.startsWith(canonicalTarget.path)) {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { out ->
                while (true) {
                  val r = zis.read(buf)
                  if (r <= 0) break
                  out.write(buf, 0, r)
                }
              }
              count++
            }
          }
        }
        zis.closeEntry()
      }
    }
    return count
  }

  private fun writeComposerAutoload(vendorDir: File) {
    vendorDir.mkdirs()
    val autoload = File(vendorDir, "autoload.php")
    autoload.writeText(
      """<?php
// Autoloader PSR-4 sederhana oleh DroidXAMPP Composer
spl_autoload_register(function (${'$'}class) {
  ${'$'}rel = str_replace('\\', '/', ${'$'}class) . '.php';
  foreach (glob(__DIR__ . '/*/*/src/' . ${'$'}rel) as ${'$'}f) {
    require_once ${'$'}f;
    return;
  }
});
?>""",
      Charsets.UTF_8,
    )
  }

  /* ==================== CURL / WGET DOWNLOADER ==================== */

  private fun handleDownload(
    cmd: String,
    args: List<String>,
    currentWorkspaceCwd: String,
    onLine: (TerminalLineKind, String) -> Unit,
  ): Boolean {
    var outArg: String? = null
    var targetUrl: String? = null
    var i = 0
    while (i < args.size) {
      val a = args[i]
      when {
        a == "-o" || a == "-O" -> {
          outArg = args.getOrNull(i + 1)
          i += 2
        }
        a.startsWith("http://") || a.startsWith("https://") -> {
          targetUrl = a
          i++
        }
        else -> i++
      }
    }
    if (targetUrl.isNullOrBlank()) {
      onLine(TerminalLineKind.STDERR, "Contoh: $cmd https://cdn.jsdelivr.net/npm/axios/dist/axios.min.js -o axios.min.js")
      return false
    }

    val savePath =
      when {
        outArg != null -> outArg
        cmd == "wget" -> targetUrl.substringAfterLast('/').substringBefore('?').ifBlank { "downloaded.txt" }
        else -> null
      }

    return try {
      onLine(TerminalLineKind.INFO, "Mengunduh $targetUrl...")
      val text = httpGetText(targetUrl)
      if (savePath != null) {
        val ext = savePath.substringAfterLast('.', "").lowercase()
        if (ext in blockedBinaryExtensions) {
          onLine(TerminalLineKind.STDERR, "Ekstensi .$ext diblokir oleh kebijakan keamanan Android.")
          return false
        }
        val destVirtual = normalizeWorkspacePath(currentWorkspaceCwd, savePath)
        val realDest = resolveRealFile(destVirtual)
        realDest.parentFile?.mkdirs()
        realDest.writeText(text, Charsets.UTF_8)
        onLine(TerminalLineKind.SUCCESS, "Tersimpan ${text.length} byte ke $destVirtual")
        true
      } else {
        text.lines().take(60).forEach { onLine(TerminalLineKind.STDOUT, it) }
        if (text.lines().size > 60) {
          onLine(TerminalLineKind.INFO, "... (output dipotong, gunakan '-o namafile' untuk menyimpan penuh)")
        }
        false
      }
    } catch (e: Exception) {
      onLine(TerminalLineKind.STDERR, "Gagal mengunduh: ${e.message}")
      false
    }
  }

  /* ==================== PHP & MYSQL CLI ==================== */

  private fun handlePhpCli(
    args: List<String>,
    currentWorkspaceCwd: String,
    onLine: (TerminalLineKind, String) -> Unit,
  ) {
    val first = args.firstOrNull().orEmpty()
    if (first == "-v" || first == "--version" || first.isBlank()) {
      onLine(TerminalLineKind.STDOUT, "PHP 8.2.12 (cli) DroidXAMPP Built-in Engine")
      onLine(TerminalLineKind.INFO, "Zend/SQLite3/mysqli-compat aktif=${phpRunningProvider()}")
      return
    }
    if (first == "-r") {
      val code = "<?php ${args.drop(1).joinToString(" ")} ?>"
      val out =
        PhpAndSqlEngine.executePhp(
          code = code,
          phpEnabled = phpRunningProvider(),
          sqlDbManager = sqlDbManager,
          mysqlRunning = mysqlRunningProvider(),
        )
      out.lines().forEach { onLine(TerminalLineKind.STDOUT, it) }
      return
    }
    val virtualFile = normalizeWorkspacePath(currentWorkspaceCwd, first)
    val realFile = resolveRealFile(virtualFile)
    if (!realFile.exists() || !realFile.isFile) {
      onLine(TerminalLineKind.STDERR, "Could not open input file: $virtualFile")
      return
    }
    val out =
      PhpAndSqlEngine.executePhp(
        code = realFile.readText(Charsets.UTF_8),
        phpEnabled = phpRunningProvider(),
        sqlDbManager = sqlDbManager,
        mysqlRunning = mysqlRunningProvider(),
      )
    out.lines().forEach { onLine(TerminalLineKind.STDOUT, it) }
  }

  private fun handleMysqlCli(
    cmd: String,
    args: List<String>,
    currentWorkspaceCwd: String,
    onLine: (TerminalLineKind, String) -> Unit,
  ): Boolean {
    if (!mysqlRunningProvider()) {
      onLine(TerminalLineKind.STDERR, "ERROR 2002 (HY000): Can't connect to MySQL server on 127.0.0.1:${mysqlPortProvider()}")
      return false
    }

    if (cmd == "mysqldump") {
      val db = args.firstOrNull { !it.startsWith("-") } ?: sqlDbManager.listDatabases().firstOrNull().orEmpty()
      if (db.isBlank()) {
        onLine(TerminalLineKind.STDERR, "Tidak ada database untuk di-dump.")
        return false
      }
      val dump = sqlDbManager.exportDatabaseSql(db)
      dump.lines().forEach { onLine(TerminalLineKind.STDOUT, it) }
      return false
    }

    var dbName = sqlDbManager.listDatabases().firstOrNull().orEmpty()
    var sqlExec: String? = null
    var i = 0
    while (i < args.size) {
      val a = args[i]
      when {
        a == "-e" || a == "--execute" -> {
          sqlExec = args.getOrNull(i + 1)
          i += 2
        }
        a == "-V" || a == "--version" -> {
          onLine(TerminalLineKind.STDOUT, "mysql  Ver 8.0.36-DroidXAMPP for Android (Port ${mysqlPortProvider()})")
          return false
        }
        !a.startsWith("-") -> {
          dbName = a
          i++
        }
        else -> i++
      }
    }

    if (sqlExec.isNullOrBlank()) {
      onLine(TerminalLineKind.INFO, "Terhubung ke MySQL 8.0.36 (127.0.0.1:${mysqlPortProvider()}) • Database: $dbName")
      onLine(TerminalLineKind.INFO, "Jalankan kueri dengan: mysql $dbName -e \"SHOW TABLES;\"")
      return false
    }

    val report = sqlDbManager.executeScript(sqlExec, dbName)
    when (val res = report.lastResult) {
      is SqlExecutionResult.TableResult -> {
        if (res.headers.isNotEmpty()) {
          onLine(TerminalLineKind.INFO, res.headers.joinToString(" | "))
          onLine(TerminalLineKind.INFO, "-".repeat((res.headers.size * 14).coerceAtMost(72)))
        }
        res.rows.forEach { row ->
          onLine(TerminalLineKind.STDOUT, row.joinToString(" | "))
        }
        onLine(TerminalLineKind.SUCCESS, "${res.rows.size} baris ditemukan.")
      }
      is SqlExecutionResult.MessageResult -> onLine(TerminalLineKind.SUCCESS, res.message)
      is SqlExecutionResult.ErrorResult -> onLine(TerminalLineKind.STDERR, res.error)
    }
    return report.mutated
  }

  /* ==================== SYSTEM SHELL EXECUTION ==================== */

  private fun runSystemShell(
    command: String,
    realCwd: File,
    virtualCwd: String,
    env: Map<String, String>,
    onLine: (TerminalLineKind, String) -> Unit,
  ) {
    try {
      val workspaceRoot = workspaceRootProvider().canonicalFile
      val shellBin =
        listOf("/system/bin/sh", "/bin/sh").firstOrNull { File(it).exists() } ?: "sh"
      val pb = ProcessBuilder(shellBin, "-c", command)
      pb.directory(realCwd)
      pb.redirectErrorStream(false)
      val pbEnv = pb.environment()
      pbEnv["HOME"] = workspaceRoot.absolutePath
      pbEnv["WORKSPACE"] = workspaceRoot.absolutePath
      pbEnv["HTDOCS"] = File(workspaceRoot, "htdocs").absolutePath
      pbEnv["PWD"] = virtualCwd
      pbEnv["APACHE_PORT"] = apachePortProvider().toString()
      pbEnv["MYSQL_PORT"] = mysqlPortProvider().toString()
      env.forEach { (k, v) -> pbEnv[k] = v }

      val proc = pb.start()
      activeProc = proc
      val outThread =
        Thread {
          BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
            var line: String?
            while (br.readLine().also { line = it } != null) {
              onLine(TerminalLineKind.STDOUT, line!!)
            }
          }
        }
      val errThread =
        Thread {
          BufferedReader(InputStreamReader(proc.errorStream)).use { br ->
            var line: String?
            while (br.readLine().also { line = it } != null) {
              onLine(TerminalLineKind.STDERR, line!!)
            }
          }
        }
      outThread.start()
      errThread.start()

      val finished = proc.waitFor(20, TimeUnit.SECONDS)
      if (!finished) {
        proc.destroyForcibly()
        if (!cancelRequested) {
          onLine(TerminalLineKind.STDERR, "Proses dihentikan (batas waktu 20 detik).")
        }
      }
      outThread.join(1000)
      errThread.join(1000)
    } catch (e: Exception) {
      if (!cancelRequested) {
        onLine(TerminalLineKind.STDERR, "Shell error: ${e.message}")
      }
    } finally {
      activeProc = null
    }
  }

  /* ==================== OLLAMA CLI BRIDGE & MODEL INSTALLER ==================== */

  private fun handleOllama(
    args: List<String>,
    currentWorkspaceCwd: String,
    env: Map<String, String>,
    onLine: (TerminalLineKind, String) -> Unit,
  ): TerminalExecOutcome {
    val sub = args.firstOrNull()?.lowercase().orEmpty()
    val configuredUrl = normalizeBaseUrl(env["OLLAMA_HOST"] ?: ollamaBaseUrlProvider())

    if (sub.isBlank() || sub == "help" || sub == "-h" || sub == "--help") {
      listOf(
        "Ollama CLI Bridge (terhubung ke $configuredUrl):",
        "  ollama install [model]    Siapkan Ollama & pasang model (contoh: ollama install qwen2.5-coder:3b)",
        "  ollama pull <model>       Unduh & pasang model ke daemon Ollama",
        "  ollama list | ls          Lihat model yang terpasang",
        "  ollama ps                 Lihat model yang sedang aktif di memori",
        "  ollama run <model> [teks] Jalankan model (atau uji respons chat di Terminal)",
        "  ollama show <model>       Lihat spesifikasi & template model",
        "  ollama rm <model>         Hapus model dari Ollama",
        "  ollama host <url>         Ubah alamat daemon (mis. http://192.168.1.10:11434)",
        "  ollama use <model>        Aktifkan model di Asisten AI DroidXAMPP",
        "  ollama status | -v        Cek status koneksi & versi server Ollama",
      ).forEach { onLine(TerminalLineKind.INFO, it) }
      return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
    }

    if (sub == "host") {
      val newHost = args.getOrNull(1)?.trim()
      if (newHost.isNullOrBlank()) {
        onLine(TerminalLineKind.INFO, "OLLAMA_HOST saat ini: $configuredUrl")
        onLine(TerminalLineKind.INFO, "Ubah dengan: ollama host http://127.0.0.1:11434 atau http://10.0.2.2:11434")
        return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
      }
      val normalized = normalizeBaseUrl(newHost)
      val nextEnv = env + ("OLLAMA_HOST" to normalized)
      val probe = probeOllamaEndpoint(normalized)
      return if (probe != null) {
        onLine(TerminalLineKind.SUCCESS, "✓ Terhubung ke Ollama di $normalized (${probe.size} model tersedia).")
        TerminalExecOutcome(
          nextWorkspaceCwd = currentWorkspaceCwd,
          nextEnv = nextEnv,
          fsMutated = false,
          dbMutated = false,
          nextOllamaBaseUrl = normalized,
          nextOllamaModel = probe.firstOrNull(),
          switchToOllamaProvider = true,
        )
      } else {
        onLine(TerminalLineKind.INFO, "OLLAMA_HOST disimpan ke $normalized (daemon belum merespons saat ini).")
        TerminalExecOutcome(
          nextWorkspaceCwd = currentWorkspaceCwd,
          nextEnv = nextEnv,
          fsMutated = false,
          dbMutated = false,
          nextOllamaBaseUrl = normalized,
          switchToOllamaProvider = true,
        )
      }
    }

    if (sub == "use") {
      val model = args.getOrNull(1)?.trim()
      if (model.isNullOrBlank()) {
        onLine(TerminalLineKind.STDERR, "Contoh: ollama use qwen2.5-coder:3b")
        return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
      }
      onLine(TerminalLineKind.SUCCESS, "Model aktif Asisten AI diatur ke '$model' (Ollama: $configuredUrl).")
      return TerminalExecOutcome(
        nextWorkspaceCwd = currentWorkspaceCwd,
        nextEnv = env,
        fsMutated = false,
        dbMutated = false,
        nextOllamaBaseUrl = configuredUrl,
        nextOllamaModel = model,
        switchToOllamaProvider = true,
      )
    }

    if (sub == "install" || sub == "setup") {
      val requestedModel = args.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("-") }
      onLine(TerminalLineKind.INFO, "Memeriksa & menyiapkan integrasi Ollama CLI di DroidXAMPP...")

      // Install JS client library helper cleanly in /htdocs/node_modules/ollama if requested or write bridge config
      val htdocs = File(workspaceRootProvider(), "htdocs").apply { mkdirs() }
      val configFile = File(htdocs, "ollama-config.json")
      val detected = detectReachableOllamaHost(configuredUrl)
      val activeHost = detected?.first ?: configuredUrl

      val cfgJson =
        JSONObject()
          .put("ollamaHost", activeHost)
          .put("defaultModel", requestedModel ?: "qwen2.5-coder:3b")
          .put("endpoints", JSONObject().put("chat", "$activeHost/api/chat").put("tags", "$activeHost/api/tags").put("pull", "$activeHost/api/pull"))
      configFile.writeText(cfgJson.toString(2), Charsets.UTF_8)
      onLine(TerminalLineKind.SUCCESS, "✓ Bridge CLI 'ollama' aktif & konfigurasi ditulis ke /htdocs/ollama-config.json.")

      val nextEnv = env + ("OLLAMA_HOST" to activeHost)
      if (detected != null) {
        val models = detected.second
        onLine(TerminalLineKind.SUCCESS, "✓ Daemon Ollama aktif terdeteksi di $activeHost (${models.size} model siap).")
        if (requestedModel != null) {
          val ok = pullOllamaModel(activeHost, requestedModel, onLine)
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = nextEnv,
            fsMutated = true,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = if (ok) requestedModel else null,
            switchToOllamaProvider = true,
          )
        }
        if (models.isEmpty()) {
          onLine(TerminalLineKind.INFO, "Belum ada model di daemon. Menarik model ringan awal 'qwen2.5-coder:1.5b'...")
          val ok = pullOllamaModel(activeHost, "qwen2.5-coder:1.5b", onLine)
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = nextEnv,
            fsMutated = true,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = if (ok) "qwen2.5-coder:1.5b" else null,
            switchToOllamaProvider = true,
          )
        } else {
          models.forEach { onLine(TerminalLineKind.STDOUT, "  • $it") }
          onLine(TerminalLineKind.INFO, "Pasang model lain dengan: ollama pull qwen2.5-coder:3b  atau  ollama pull llama3.2:3b")
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = nextEnv,
            fsMutated = true,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = models.firstOrNull(),
            switchToOllamaProvider = true,
          )
        }
      } else {
        onLine(TerminalLineKind.STDERR, "Daemon Ollama belum merespons di $configuredUrl, http://10.0.2.2:11434, atau http://127.0.0.1:11434.")
        listOf(
          "",
          "Catatan Android Sandbox:",
          "  Aplikasi Android tidak bisa mengeksekusi biner Linux desktop (`sudo`/systemd) secara langsung di dalam sandbox APK.",
          "  Gunakan salah satu cara berikut untuk menjalankan mesin Ollama:",
          "  1) Di Komputer Host (PC/Mac/Linux): jalankan `OLLAMA_HOST=0.0.0.0 ollama serve`",
          "     • Emulator Android terhubung lewat: http://10.0.2.2:11434",
          "     • HP fisik satu Wi-Fi terhubung lewat: ollama host http://<IP-PC>:11434",
          "  2) Di perangkat Android (via Termux): jalankan `ollama serve`, lalu hubungkan ke http://127.0.0.1:11434",
          "",
          "Setelah daemon menyala, langsung pasang model dari Terminal ini:",
          "  ollama pull ${requestedModel ?: "qwen2.5-coder:3b"}",
          "Atau pasang library JS client untuk web app di /htdocs:",
          "  npm install ollama",
        ).forEach { onLine(TerminalLineKind.INFO, it) }
        return TerminalExecOutcome(
          nextWorkspaceCwd = currentWorkspaceCwd,
          nextEnv = nextEnv,
          fsMutated = true,
          dbMutated = false,
          nextOllamaBaseUrl = configuredUrl,
          switchToOllamaProvider = true,
        )
      }
    }

    val activeHost = detectReachableOllamaHost(configuredUrl)?.first ?: configuredUrl

    when (sub) {
      "-v", "--version", "version", "status", "serve" -> {
        return try {
          val verJson = JSONObject(httpGetText("$activeHost/api/version"))
          val ver = verJson.optString("version", "aktif")
          onLine(TerminalLineKind.SUCCESS, "ollama version is $ver (terhubung ke $activeHost)")
          TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = env + ("OLLAMA_HOST" to activeHost),
            fsMutated = false,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            switchToOllamaProvider = true,
          )
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Tidak dapat menghubungi daemon Ollama di $activeHost (${e.message}).")
          onLine(TerminalLineKind.INFO, "Jalankan 'OLLAMA_HOST=0.0.0.0 ollama serve' di PC/Termux, atau atur URL dengan 'ollama host <url>'.")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
      }
      "list", "ls" -> {
        return try {
          val body = httpGetText("$activeHost/api/tags")
          val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
          if (arr.length() == 0) {
            onLine(TerminalLineKind.INFO, "(Belum ada model Ollama terpasang di $activeHost)")
            onLine(TerminalLineKind.INFO, "Pasang model dengan: ollama pull qwen2.5-coder:3b")
            return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
          }
          onLine(TerminalLineKind.INFO, "NAME                           SIZE       PARAM    QUANT")
          var firstName: String? = null
          for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            val name = m.optString("name", "-")
            if (firstName == null) firstName = name
            val sizeStr = formatBytesHuman(m.optLong("size", 0L))
            val details = m.optJSONObject("details")
            val param = details?.optString("parameter_size", "-").orEmpty().ifBlank { "-" }
            val quant = details?.optString("quantization_level", "-").orEmpty().ifBlank { "-" }
            onLine(TerminalLineKind.STDOUT, "%-30s %-10s %-8s %s".format(name, sizeStr, param, quant))
          }
          TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = env + ("OLLAMA_HOST" to activeHost),
            fsMutated = false,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = firstName,
          )
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Gagal membaca daftar model Ollama di $activeHost: ${e.message}")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
      }
      "ps" -> {
        return try {
          val body = httpGetText("$activeHost/api/ps")
          val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
          if (arr.length() == 0) {
            onLine(TerminalLineKind.INFO, "(Tidak ada model yang sedang dimuat di memori Ollama)")
          } else {
            onLine(TerminalLineKind.INFO, "NAME                           SIZE       VRAM")
            for (i in 0 until arr.length()) {
              val m = arr.optJSONObject(i) ?: continue
              val name = m.optString("name", "-")
              val sizeStr = formatBytesHuman(m.optLong("size", 0L))
              val vramStr = formatBytesHuman(m.optLong("size_vram", 0L))
              onLine(TerminalLineKind.STDOUT, "%-30s %-10s %s".format(name, sizeStr, vramStr))
            }
          }
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Gagal memeriksa ollama ps: ${e.message}")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
      }
      "pull" -> {
        val model = args.getOrNull(1)?.trim()
        if (model.isNullOrBlank()) {
          onLine(TerminalLineKind.STDERR, "Sebutkan nama model. Contoh: ollama pull qwen2.5-coder:3b")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        val ok = pullOllamaModel(activeHost, model, onLine)
        return TerminalExecOutcome(
          nextWorkspaceCwd = currentWorkspaceCwd,
          nextEnv = env + ("OLLAMA_HOST" to activeHost),
          fsMutated = false,
          dbMutated = false,
          nextOllamaBaseUrl = activeHost,
          nextOllamaModel = if (ok) model else null,
          switchToOllamaProvider = ok,
        )
      }
      "rm", "delete" -> {
        val model = args.getOrNull(1)?.trim()
        if (model.isNullOrBlank()) {
          onLine(TerminalLineKind.STDERR, "Contoh: ollama rm llama3.2:3b")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        return try {
          val payload = JSONObject().put("model", model).toString()
          httpRequestJson("DELETE", "$activeHost/api/delete", payload)
          onLine(TerminalLineKind.SUCCESS, "deleted '$model'")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Gagal menghapus '$model': ${e.message}")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
      }
      "show" -> {
        val model = args.getOrNull(1)?.trim()
        if (model.isNullOrBlank()) {
          onLine(TerminalLineKind.STDERR, "Contoh: ollama show qwen2.5-coder:7b")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        return try {
          val payload = JSONObject().put("model", model).toString()
          val res = JSONObject(httpRequestJson("POST", "$activeHost/api/show", payload))
          val d = res.optJSONObject("details")
          onLine(TerminalLineKind.INFO, "  Model:")
          onLine(TerminalLineKind.STDOUT, "    architecture        ${d?.optString("family", "-")}")
          onLine(TerminalLineKind.STDOUT, "    parameters          ${d?.optString("parameter_size", "-")}")
          onLine(TerminalLineKind.STDOUT, "    quantization        ${d?.optString("quantization_level", "-")}")
          onLine(TerminalLineKind.STDOUT, "    format              ${d?.optString("format", "-")}")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        } catch (e: Exception) {
          onLine(TerminalLineKind.STDERR, "Gagal membaca info '$model': ${e.message}")
          TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
      }
      "run" -> {
        val model = args.getOrNull(1)?.trim()
        if (model.isNullOrBlank()) {
          onLine(TerminalLineKind.STDERR, "Contoh: ollama run qwen2.5-coder:3b \"Buat fungsi PHP halo\"")
          return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
        }
        val prompt = args.drop(2).joinToString(" ").trim()
        if (prompt.isBlank()) {
          onLine(TerminalLineKind.INFO, "Memuat & memverifikasi model '$model' di $activeHost...")
          val ok = runOllamaChatPrompt(activeHost, model, "Balas singkat dengan 'OK siap' saja.", onLine)
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = env + ("OLLAMA_HOST" to activeHost),
            fsMutated = false,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = if (ok) model else null,
            switchToOllamaProvider = ok,
          )
        } else {
          val ok = runOllamaChatPrompt(activeHost, model, prompt, onLine)
          return TerminalExecOutcome(
            nextWorkspaceCwd = currentWorkspaceCwd,
            nextEnv = env + ("OLLAMA_HOST" to activeHost),
            fsMutated = false,
            dbMutated = false,
            nextOllamaBaseUrl = activeHost,
            nextOllamaModel = if (ok) model else null,
            switchToOllamaProvider = ok,
          )
        }
      }
      else -> {
        onLine(TerminalLineKind.STDERR, "Sub-perintah ollama tidak dikenal: '$sub'. Ketik 'ollama help'.")
        return TerminalExecOutcome(currentWorkspaceCwd, env, fsMutated = false, dbMutated = false)
      }
    }
  }

  private fun detectReachableOllamaHost(preferred: String): Pair<String, List<String>>? {
    val candidates = linkedSetOf(preferred, "http://10.0.2.2:11434", "http://127.0.0.1:11434")
    for (url in candidates) {
      val models = probeOllamaEndpoint(url)
      if (models != null) return url to models
    }
    return null
  }

  private fun probeOllamaEndpoint(baseUrl: String): List<String>? {
    var conn: HttpURLConnection? = null
    return try {
      conn = (URL("$baseUrl/api/tags").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 2_500
        readTimeout = 3_000
      }
      activeConn = conn
      if (conn.responseCode !in 200..299) return null
      val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
      val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
      buildList {
        for (i in 0 until arr.length()) {
          val n = arr.optJSONObject(i)?.optString("name", "").orEmpty().trim()
          if (n.isNotEmpty()) add(n)
        }
      }
    } catch (_: Exception) {
      null
    } finally {
      activeConn = null
      runCatching { conn?.disconnect() }
    }
  }

  private fun pullOllamaModel(
    baseUrl: String,
    model: String,
    onLine: (TerminalLineKind, String) -> Unit,
  ): Boolean {
    onLine(TerminalLineKind.INFO, "pulling $model dari $baseUrl ...")
    var conn: HttpURLConnection? = null
    return try {
      val payload = JSONObject().put("model", model).put("stream", true).toString()
      conn = (URL("$baseUrl/api/pull").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 10_000
        readTimeout = 300_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
      }
      activeConn = conn
      conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

      val code = conn.responseCode
      if (code !in 200..299) {
        val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        onLine(TerminalLineKind.STDERR, "ollama pull gagal (HTTP $code): ${err.take(240)}")
        return false
      }

      var lastStatus = ""
      var lastPctBucket = -1
      var succeeded = false
      BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
        while (!cancelRequested) {
          val line = br.readLine() ?: break
          if (line.isBlank()) continue
          val obj = runCatching { JSONObject(line) }.getOrNull() ?: continue
          val err = obj.optString("error", "")
          if (err.isNotBlank()) {
            onLine(TerminalLineKind.STDERR, "Error: $err")
            return false
          }
          val status = obj.optString("status", "")
          val total = obj.optLong("total", 0L)
          val completed = obj.optLong("completed", 0L)
          if (total > 0L && completed >= 0L) {
            val pct = ((completed * 100L) / total).toInt().coerceIn(0, 100)
            val bucket = pct / 10
            if (bucket != lastPctBucket || pct == 100 || status != lastStatus) {
              lastPctBucket = bucket
              lastStatus = status
              onLine(
                TerminalLineKind.STDOUT,
                "$status: $pct% (${formatBytesHuman(completed)} / ${formatBytesHuman(total)})",
              )
            }
          } else if (status.isNotBlank() && status != lastStatus) {
            lastStatus = status
            onLine(TerminalLineKind.STDOUT, status)
          }
          if (status.equals("success", ignoreCase = true)) {
            succeeded = true
          }
        }
      }
      if (succeeded) {
        onLine(TerminalLineKind.SUCCESS, "✓ Model '$model' terpasang dan diaktifkan di Asisten AI DroidXAMPP.")
      }
      succeeded
    } catch (e: Exception) {
      if (!cancelRequested) {
        onLine(TerminalLineKind.STDERR, "Gagal pull '$model' di $baseUrl: ${e.message}")
      }
      false
    } finally {
      activeConn = null
      runCatching { conn?.disconnect() }
    }
  }

  private fun runOllamaChatPrompt(
    baseUrl: String,
    model: String,
    prompt: String,
    onLine: (TerminalLineKind, String) -> Unit,
  ): Boolean {
    var conn: HttpURLConnection? = null
    return try {
      val messages = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
      val payload = JSONObject().put("model", model).put("stream", true).put("messages", messages).toString()
      conn = (URL("$baseUrl/api/chat").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 10_000
        readTimeout = 120_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
      }
      activeConn = conn
      conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

      val code = conn.responseCode
      if (code !in 200..299) {
        val err = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        onLine(TerminalLineKind.STDERR, "ollama run gagal (HTTP $code): ${err.take(240)}")
        return false
      }

      val lineBuf = StringBuilder()
      BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { br ->
        while (!cancelRequested) {
          val raw = br.readLine() ?: break
          if (raw.isBlank()) continue
          val (delta, done) = parseOllamaStreamDelta(raw)
          if (delta.isNotEmpty()) {
            lineBuf.append(delta)
            while (true) {
              val nl = lineBuf.indexOf('\n')
              if (nl < 0) break
              onLine(TerminalLineKind.STDOUT, lineBuf.substring(0, nl))
              lineBuf.delete(0, nl + 1)
            }
          }
          if (done) break
        }
      }
      if (lineBuf.isNotEmpty()) {
        onLine(TerminalLineKind.STDOUT, lineBuf.toString())
      }
      onLine(TerminalLineKind.SUCCESS, "✓ Selesai ($model).")
      true
    } catch (e: Exception) {
      if (!cancelRequested) {
        onLine(TerminalLineKind.STDERR, "Gagal menjalankan '$model': ${e.message}")
      }
      false
    } finally {
      activeConn = null
      runCatching { conn?.disconnect() }
    }
  }

  private fun httpRequestJson(method: String, urlStr: String, body: String): String {
    var conn: HttpURLConnection? = null
    return try {
      conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 8_000
        readTimeout = 20_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
      }
      activeConn = conn
      conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
      if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(160)}")
      text
    } finally {
      activeConn = null
      runCatching { conn?.disconnect() }
    }
  }

  private fun formatBytesHuman(bytes: Long): String =
    when {
      bytes >= 1_000_000_000L -> "%.1f GB".format(bytes / 1_000_000_000.0)
      bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
      bytes >= 1_000L -> "%.1f KB".format(bytes / 1_000.0)
      else -> "$bytes B"
    }

  /* ==================== HELPERS ==================== */

  private fun httpGetText(urlStr: String): String {
    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
      connectTimeout = 15_000
      readTimeout = 25_000
      instanceFollowRedirects = true
      setRequestProperty("User-Agent", "DroidXAMPP-Terminal/1.0")
    }
    val code = conn.responseCode
    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
    val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    if (code !in 200..299) {
      throw IllegalStateException("HTTP $code: ${text.take(120)}")
    }
    return text
  }

  private fun normalizeWorkspacePath(cwd: String, rawTarget: String): String {
    val combined = if (rawTarget.startsWith("/")) rawTarget else "${cwd.trimEnd('/')}/$rawTarget"
    val parts = mutableListOf<String>()
    combined.split('/').forEach { seg ->
      when (seg) {
        "", "." -> Unit
        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
        else -> parts.add(seg)
      }
    }
    return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
  }

  private fun resolveRealDir(virtualPath: String): File {
    val f = resolveRealFile(virtualPath)
    return if (f.exists()) f else workspaceRootProvider().canonicalFile
  }

  private fun resolveRealFile(virtualPath: String): File {
    val base = workspaceRootProvider().canonicalFile
    val rel = virtualPath.trimStart('/')
    val candidate = if (rel.isEmpty()) base else File(base, rel).canonicalFile
    return if (candidate.path.startsWith(base.path)) candidate else base
  }

  private fun splitShellArgs(input: String): List<String> {
    val out = mutableListOf<String>()
    val cur = StringBuilder()
    var inSingle = false
    var inDouble = false
    for (ch in input) {
      when {
        ch == '\'' && !inDouble -> inSingle = !inSingle
        ch == '"' && !inSingle -> inDouble = !inDouble
        ch.isWhitespace() && !inSingle && !inDouble -> {
          if (cur.isNotEmpty()) {
            out.add(cur.toString())
            cur.clear()
          }
        }
        else -> cur.append(ch)
      }
    }
    if (cur.isNotEmpty()) out.add(cur.toString())
    return out
  }

  private fun hasUnquotedShellOperators(input: String): Boolean {
    var inSingle = false
    var inDouble = false
    for (i in input.indices) {
      val ch = input[i]
      when {
        ch == '\'' && !inDouble -> inSingle = !inSingle
        ch == '"' && !inSingle -> inDouble = !inDouble
        !inSingle && !inDouble -> {
          if (ch == '|' || ch == '>' || ch == '<' || ch == ';') return true
          if (ch == '&' && i + 1 < input.length && input[i + 1] == '&') return true
        }
      }
    }
    return false
  }

  private fun readFully(ins: InputStream, buf: ByteArray): Boolean {
    var offset = 0
    while (offset < buf.size) {
      val r = ins.read(buf, offset, buf.size - offset)
      if (r <= 0) return false
      offset += r
    }
    return true
  }

  private fun copyFixedBytes(ins: InputStream, out: java.io.OutputStream, totalBytes: Long) {
    val buf = ByteArray(8192)
    var left = totalBytes
    while (left > 0) {
      val toRead = minOf(buf.size.toLong(), left).toInt()
      val r = ins.read(buf, 0, toRead)
      if (r <= 0) break
      out.write(buf, 0, r)
      left -= r
    }
  }

  private fun skipFixedBytes(ins: InputStream, totalBytes: Long) {
    val buf = ByteArray(4096)
    var left = totalBytes
    while (left > 0) {
      val toRead = minOf(buf.size.toLong(), left).toInt()
      val r = ins.read(buf, 0, toRead)
      if (r <= 0) break
      left -= r
    }
  }

  private fun extractNullTermString(buf: ByteArray, offset: Int, len: Int): String {
    var end = offset
    val max = minOf(buf.size, offset + len)
    while (end < max && buf[end] != 0.toByte()) end++
    return String(buf, offset, end - offset, Charsets.UTF_8)
  }
}
