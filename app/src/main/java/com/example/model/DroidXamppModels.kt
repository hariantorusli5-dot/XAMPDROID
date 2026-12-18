package com.example.model

enum class AppTab(val label: String) {
  SERVER("Server"),
  FILES("File"),
  EDITOR("Editor"),
  PREVIEW("Preview"),
  DB("DB"),
  TERMINAL("Terminal"),
}

enum class LogLevel(val label: String) {
  INFO("Info"),
  ACCESS("Akses"),
  ERROR("Error"),
}

enum class SortMode(val label: String) {
  NAME("Nama"),
  TYPE("Tipe"),
  SIZE("Ukuran"),
  MTIME("Tanggal"),
}

enum class ClipboardMode {
  COPY,
  CUT,
}

enum class PreviewViewport {
  DESKTOP,
  MOBILE,
}

enum class CodeLanguage(val label: String) {
  HTML("HTML"),
  CSS("CSS"),
  JAVASCRIPT("JavaScript"),
  PHP("PHP"),
  JSON("JSON"),
  SQL("SQL"),
  INI_CONF("INI/CONF"),
  PLAIN("Plain"),
}

enum class AiProvider(val label: String, val badge: String) {
  OLLAMA("Ollama (Lokal)", "Gratis • Offline"),
  LM_STUDIO("LM Studio (GUI)", "Gratis • Offline"),
  GEMINI("Gemini (Cloud)", "Firebase AI"),
}

data class FsNode(
  val path: String,
  val isDir: Boolean,
  val perm: String = if (isDir) "0755" else "0644",
  val mtimeMillis: Long = System.currentTimeMillis(),
  val content: String = "",
  val sizeBytes: Long = if (isDir) 0L else content.toByteArray(Charsets.UTF_8).size.toLong(),
) {
  val name: String
    get() = path.substringAfterLast('/', path)

  val parentPath: String
    get() {
      val trimmed = path.trimEnd('/')
      val idx = trimmed.lastIndexOf('/')
      return if (idx <= 0) "/" else trimmed.substring(0, idx)
    }

  val extension: String
    get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
}

data class ServiceStatus(
  val id: String,
  val name: String,
  val port: Int,
  val running: Boolean,
  val pid: Int?,
  val info: String,
)

data class ServerLog(
  val id: Long,
  val ts: String,
  val level: LogLevel,
  val service: String,
  val message: String,
)

data class DbTable(
  val columns: List<String>,
  val rows: List<Map<String, String>>,
)

data class ClipboardState(
  val mode: ClipboardMode,
  val paths: List<String>,
)

data class UiPrefs(
  val darkTheme: Boolean = true,
  val fontSizeSp: Float = 13.5f,
  val wordWrap: Boolean = false,
  val railCollapsed: Boolean = false,
  val deviceTreeUri: String? = null,
  val deviceFolderName: String? = null,
  val autoSyncDeviceFolder: Boolean = true,
  val aiProvider: AiProvider = AiProvider.OLLAMA,
  val ollamaBaseUrl: String = "http://10.0.2.2:11434",
  val ollamaModel: String = "qwen2.5-coder:7b",
  val lmStudioBaseUrl: String = "http://10.0.2.2:1234",
  val lmStudioModel: String = "local-model",
)

enum class FileTemplate(val label: String, val defaultExt: String) {
  HTML("HTML5 (.html)", "html"),
  CSS("CSS (.css)", "css"),
  JS("JavaScript (.js)", "js"),
  PHP("PHP (.php)", "php"),
  JSON("JSON (.json)", "json"),
  SQL("SQL (.sql)", "sql"),
  TXT("Teks (.txt)", "txt"),
  HTACCESS(".htaccess", "htaccess"),
}

enum class CodeSnippet(val label: String) {
  HTML5("HTML5 Boilerplate"),
  PHP("PHP Dasar"),
  MYSQLI("Koneksi mysqli"),
  FETCH("Fetch JS"),
  FLEX("CSS Flexbox"),
  SQL("SQL CREATE TABLE"),
}
