package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Process
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiChatMessage
import com.example.ai.DroidXamppAiRepository
import com.example.data.DevicePermissionsHelper
import com.example.data.DroidXamppRepository
import com.example.data.NetworkStatusSnapshot
import com.example.data.SeedDefaults
import com.example.engine.PhpAndSqlEngine
import com.example.engine.SqlExecutionResult
import com.example.engine.TerminalEngine
import com.example.engine.TerminalLine
import com.example.engine.TerminalLineKind
import com.example.model.AiProvider
import com.example.model.AppTab
import com.example.model.ClipboardMode
import com.example.model.ClipboardState
import com.example.model.CodeSnippet
import com.example.model.DbTable
import com.example.model.FileTemplate
import com.example.model.FsNode
import com.example.model.LogLevel
import com.example.model.PreviewViewport
import com.example.model.ServerLog
import com.example.model.ServiceStatus
import com.example.model.SortMode
import com.example.model.UiPrefs
import com.example.server.LocalHttpServer
import com.example.server.LocalMySqlServer
import com.example.server.PhpMyAdminHandler
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class DroidXamppUiState(
  val activeTab: AppTab = AppTab.SERVER,
  val fs: Map<String, FsNode> = emptyMap(),
  val services: Map<String, ServiceStatus> = SeedDefaults.defaultServices(),
  val logs: List<ServerLog> = emptyList(),
  val databases: Map<String, Map<String, DbTable>> = emptyMap(),
  val prefs: UiPrefs = UiPrefs(),
  val isLoadingInitial: Boolean = true,

  // Server log filters
  val logFilterLevel: LogLevel? = null,
  val logSearchQuery: String = "",

  // File Manager state
  val currentDir: String = "/htdocs",
  val fmSearchQuery: String = "",
  val fmSearchInContent: Boolean = false,
  val fmSortMode: SortMode = SortMode.NAME,
  val fmSelectedPaths: Set<String> = emptySet(),
  val fmClipboard: ClipboardState? = null,
  val fmShowTree: Boolean = false,

  // Code Editor state
  val openTabs: List<String> = listOf("/htdocs/index.html"),
  val activeEditorTab: String? = "/htdocs/index.html",
  val unsavedBuffers: Map<String, String> = emptyMap(),
  val findBarVisible: Boolean = false,
  val findQuery: String = "",
  val replaceQuery: String = "",
  val editorCursorOffset: Int = 0,

  // Preview state
  val previewUrl: String = "http://127.0.0.1:8080/index.html",
  val previewViewport: PreviewViewport = PreviewViewport.DESKTOP,
  val previewReloadKey: Int = 0,

  // Database Mini state
  val activeDb: String = "db_toko",
  val activeTable: String = "produk",
  val dbSqlTabSelected: Boolean = false,
  val sqlQueryText: String = "SELECT * FROM produk;",
  val sqlResult: SqlExecutionResult? = null,

  // Terminal state
  val terminalLines: List<TerminalLine> =
    listOf(
      TerminalLine(1L, "DroidXAMPP Shell & Package Manager siap (akses workspace + /system/bin/sh).", TerminalLineKind.INFO),
      TerminalLine(2L, "Ketik perintah di bawah: 'help', 'ollama install', 'npm install <paket>', atau 'composer require <v/p>'.", TerminalLineKind.INFO),
    ),
  val terminalCwd: String = "/htdocs",
  val terminalCommandInput: String = "",
  val terminalHistory: List<String> = emptyList(),
  val terminalIsRunning: Boolean = false,
  val terminalEnv: Map<String, String> = mapOf("NODE_ENV" to "development", "COMPOSER_HOME" to "/htdocs/vendor"),

  // Embedded AI Assistant state
  val aiAssistantVisible: Boolean = false,
  val aiMessages: List<AiChatMessage> = defaultAiWelcomeMessages(),
  val aiInput: String = "",
  val aiIncludeContext: Boolean = true,
  val aiIsGenerating: Boolean = false,
  val aiError: String? = null,
  val aiDiscoveredModels: List<String> = emptyList(),
  val aiIsProbing: Boolean = false,
  val aiProbeOk: Boolean? = null,
  val aiProbeMessage: String? = null,
  val aiLocalConfigExpanded: Boolean = true,

  // Device folder permission & sync status
  val hasDeviceFolderPermission: Boolean = false,
  val isSyncingDeviceFolder: Boolean = false,
  val hasNotificationPermission: Boolean = false,
  val networkStatus: NetworkStatusSnapshot = NetworkStatusSnapshot(),
) {
  val activeAiBaseUrl: String
    get() =
      when (prefs.aiProvider) {
        AiProvider.OLLAMA -> prefs.ollamaBaseUrl
        AiProvider.LM_STUDIO -> prefs.lmStudioBaseUrl
        AiProvider.GEMINI -> ""
      }

  val activeAiModelName: String
    get() =
      when (prefs.aiProvider) {
        AiProvider.OLLAMA -> prefs.ollamaModel
        AiProvider.LM_STUDIO -> prefs.lmStudioModel
        AiProvider.GEMINI -> "Gemini 4"
      }
  val totalStorageBytes: Long
    get() = fs.values.sumOf { if (it.isDir) 0L else it.sizeBytes }

  val fileCount: Int
    get() = fs.values.count { !it.isDir }

  val dirCount: Int
    get() = fs.values.count { it.isDir }

  val apachePort: Int
    get() = services["apache"]?.port ?: 8080

  val mysqlPort: Int
    get() = services["mysql"]?.port ?: 3306

  val isApacheRunning: Boolean
    get() = services["apache"]?.running == true

  val isMysqlRunning: Boolean
    get() = services["mysql"]?.running == true

  val isPhpRunning: Boolean
    get() = services["php"]?.running == true
}

class DroidXamppViewModel(application: Application) : AndroidViewModel(application) {

  private val repository = DroidXamppRepository(application.applicationContext)
  private val aiRepository = DroidXamppAiRepository()
  private val logIdGen = AtomicLong(100L)
  private val termLineIdGen = AtomicLong(10L)
  private val aiMsgIdGen = AtomicLong(10L)

  private val undoStacks = mutableMapOf<String, ArrayDeque<String>>()
  private val redoStacks = mutableMapOf<String, ArrayDeque<String>>()
  private var persistMetaJob: Job? = null
  private var terminalJob: Job? = null
  private var aiChatJob: Job? = null
  private var deviceSyncJob: Job? = null
  private var syncedDevicePaths: Set<String> = emptySet()

  private val _uiState = MutableStateFlow(DroidXamppUiState())
  val uiState: StateFlow<DroidXamppUiState> = _uiState.asStateFlow()

  private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val toastEvents = _toastEvents.asSharedFlow()

  private val terminalEngine =
    TerminalEngine(
      workspaceRootProvider = { repository.workspaceRoot },
      sqlDbManager = repository.sqlDbManager,
      phpRunningProvider = { _uiState.value.isPhpRunning },
      mysqlRunningProvider = { _uiState.value.isMysqlRunning },
      apachePortProvider = { _uiState.value.apachePort },
      mysqlPortProvider = { _uiState.value.mysqlPort },
      ollamaBaseUrlProvider = { _uiState.value.prefs.ollamaBaseUrl },
    )

  private val phpMyAdminHandler =
    PhpMyAdminHandler(
      sqlDbManager = repository.sqlDbManager,
      isMysqlRunningProvider = { _uiState.value.isMysqlRunning },
      mysqlPortProvider = { _uiState.value.mysqlPort },
      onDatabaseMutated = {
        viewModelScope.launch { refreshDatabasesFromSqliteAsync() }
      },
    )

  private val mysqlServer =
    LocalMySqlServer(
      sqlDbManager = repository.sqlDbManager,
      onLog = { isErr, msg ->
        viewModelScope.launch(Dispatchers.Main) {
          appendLog(if (isErr) LogLevel.ERROR else LogLevel.ACCESS, "mysql", msg)
        }
      },
      onDatabaseMutated = {
        viewModelScope.launch { refreshDatabasesFromSqliteAsync() }
      },
    )

  private val httpServer =
    LocalHttpServer(
      htdocsRootProvider = { repository.htdocsRoot },
      phpHandler = { rawPhp, queryParams, postParams ->
        val s = _uiState.value
        PhpAndSqlEngine.executePhp(
          code = rawPhp,
          phpEnabled = s.isPhpRunning,
          queryParams = queryParams,
          sqlDbManager = repository.sqlDbManager,
          mysqlRunning = s.isMysqlRunning,
          postParams = postParams,
        )
      },
      customRouteHandler = { ctx -> phpMyAdminHandler.handle(ctx) },
      onLog = { isErr, msg ->
        viewModelScope.launch(Dispatchers.Main) {
          appendLog(if (isErr) LogLevel.ERROR else LogLevel.ACCESS, "apache", msg)
        }
      },
    )

  init {
    viewModelScope.launch {
      val loaded = withContext(Dispatchers.IO) { repository.loadState() }
      logIdGen.set((loaded.logs.maxOfOrNull { it.id } ?: 100L) + 1L)
      syncedDevicePaths = loaded.syncedDevicePaths
      val treeUriStr = loaded.prefs.deviceTreeUri
      val hasTreePerm =
        treeUriStr != null &&
          repository.deviceFolderSync.hasPersistedReadWritePermission(Uri.parse(treeUriStr))
      val firstDb = loaded.databases.keys.firstOrNull().orEmpty()
      val firstTbl = loaded.databases[firstDb]?.keys?.firstOrNull().orEmpty()
      val apachePort = loaded.services["apache"]?.port ?: 8080
      val mysqlPort = loaded.services["mysql"]?.port ?: 3306
      val shouldStartApache = loaded.services["apache"]?.running == true
      val shouldStartMysql = loaded.services["mysql"]?.running == true

      val appCtx = getApplication<Application>()
      val netSnapshot = withContext(Dispatchers.IO) { DevicePermissionsHelper.readNetworkStatus(appCtx) }
      val hasNotifPerm = DevicePermissionsHelper.hasNotificationPermission(appCtx)

      _uiState.value =
        DroidXamppUiState(
          fs = loaded.fs,
          services = loaded.services,
          logs = loaded.logs,
          databases = loaded.databases,
          prefs = loaded.prefs,
          isLoadingInitial = false,
          previewUrl = "http://127.0.0.1:$apachePort/index.html",
          activeDb = firstDb,
          activeTable = firstTbl,
          hasDeviceFolderPermission = hasTreePerm,
          hasNotificationPermission = hasNotifPerm,
          networkStatus = netSnapshot,
        )

      if (shouldStartApache) {
        startHttpServerInternal(apachePort, silent = true)
      }
      if (shouldStartMysql) {
        startMysqlServerInternal(mysqlPort, silent = true)
      }
      if (hasTreePerm && loaded.prefs.autoSyncDeviceFolder) {
        syncAllToDeviceFolder(silent = true)
      }
    }
  }

  override fun onCleared() {
    httpServer.stop()
    mysqlServer.stop()
    super.onCleared()
  }

  private fun startHttpServerInternal(port: Int, silent: Boolean = false) {
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) { httpServer.start(port) }
      result.fold(
        onSuccess = {
          val current = _uiState.value.services["apache"]
          if (current != null) {
            val updated = current.copy(running = true, port = port, pid = Process.myPid())
            _uiState.update { it.copy(services = it.services + ("apache" to updated)) }
          }
          if (!silent) {
            appendLog(LogLevel.INFO, "apache", "HTTP Web Server berjalan pada http://127.0.0.1:$port/")
            emitToast("HTTP Web Server aktif di port $port.")
            DevicePermissionsHelper.postServerNotification(
              getApplication(),
              "DroidXAMPP HTTP Server Aktif",
              "Melayani proyek lokal pada port $port",
            )
          }
          persistMeta()
        },
        onFailure = { err ->
          val current = _uiState.value.services["apache"]
          if (current != null) {
            val updated = current.copy(running = false, pid = null)
            _uiState.update { it.copy(services = it.services + ("apache" to updated)) }
          }
          appendLog(
            LogLevel.ERROR,
            "apache",
            "Gagal membuka port $port: ${err.message ?: "Port sudah dipakai atau tidak diizinkan (gunakan >= 1024)."}",
          )
          emitToast("Gagal membuka port $port. Gunakan port >= 1024.")
          persistMeta()
        },
      )
    }
  }

  private fun startMysqlServerInternal(port: Int, silent: Boolean = false) {
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) { mysqlServer.start(port) }
      result.fold(
        onSuccess = {
          val current = _uiState.value.services["mysql"]
          if (current != null) {
            val updated = current.copy(running = true, port = port, pid = Process.myPid())
            _uiState.update { it.copy(services = it.services + ("mysql" to updated)) }
          }
          if (!silent) {
            appendLog(LogLevel.INFO, "mysql", "MySQL Engine v8.0 aktif pada 127.0.0.1:$port & phpMyAdmin siap.")
            emitToast("MySQL Engine aktif di port $port.")
          }
          persistMeta()
        },
        onFailure = { err ->
          val current = _uiState.value.services["mysql"]
          if (current != null) {
            val updated = current.copy(running = false, pid = null)
            _uiState.update { it.copy(services = it.services + ("mysql" to updated)) }
          }
          appendLog(
            LogLevel.ERROR,
            "mysql",
            "Gagal membuka port MySQL $port: ${err.message ?: "Gunakan port >= 1024."}",
          )
          emitToast("Gagal membuka port MySQL $port.")
          persistMeta()
        },
      )
    }
  }

  private fun persistMeta() {
    persistMetaJob?.cancel()
    persistMetaJob =
      viewModelScope.launch(Dispatchers.IO) {
        delay(350)
        val s = _uiState.value
        repository.saveMetadata(s.services, s.logs, s.prefs, s.fs, syncedDevicePaths)
      }
  }

  private suspend fun refreshDatabasesFromSqliteAsync() {
    val snapshot = withContext(Dispatchers.IO) { repository.sqlDbManager.readAllSnapshot() }
    _uiState.update { s ->
      val nextDb = if (snapshot.containsKey(s.activeDb)) s.activeDb else snapshot.keys.firstOrNull().orEmpty()
      val nextTbl =
        if (snapshot[nextDb]?.containsKey(s.activeTable) == true) s.activeTable
        else snapshot[nextDb]?.keys?.firstOrNull().orEmpty()
      s.copy(databases = snapshot, activeDb = nextDb, activeTable = nextTbl)
    }
  }

  private fun emitToast(msg: String) {
    _toastEvents.tryEmit(msg)
  }

  fun appendLog(level: LogLevel, service: String, message: String) {
    val entry =
      ServerLog(
        id = logIdGen.incrementAndGet(),
        ts = SeedDefaults.currentTimeFormatted(),
        level = level,
        service = service,
        message = message,
      )
    _uiState.update { state ->
      val nextLogs = (state.logs + entry).takeLast(200)
      state.copy(logs = nextLogs)
    }
    persistMeta()
  }

  /* ==================== SAF DEVICE FOLDER SYNC ==================== */

  fun refreshPermissionStatuses() {
    val appCtx = getApplication<Application>()
    val treeUriStr = _uiState.value.prefs.deviceTreeUri
    val hasTree =
      treeUriStr != null &&
        repository.deviceFolderSync.hasPersistedReadWritePermission(Uri.parse(treeUriStr))
    val hasNotif = DevicePermissionsHelper.hasNotificationPermission(appCtx)
    viewModelScope.launch {
      val netSnapshot = withContext(Dispatchers.IO) { DevicePermissionsHelper.readNetworkStatus(appCtx) }
      _uiState.update {
        it.copy(
          hasDeviceFolderPermission = hasTree,
          hasNotificationPermission = hasNotif,
          networkStatus = netSnapshot,
        )
      }
    }
  }

  fun onNotificationPermissionResult(granted: Boolean) {
    val appCtx = getApplication<Application>()
    if (granted) {
      DevicePermissionsHelper.ensureNotificationChannel(appCtx)
    }
    _uiState.update { it.copy(hasNotificationPermission = DevicePermissionsHelper.hasNotificationPermission(appCtx)) }
    if (granted) {
      appendLog(LogLevel.INFO, "system", "Izin notifikasi sistem (POST_NOTIFICATIONS) diaktifkan.")
      emitToast("Izin notifikasi diaktifkan.")
    } else {
      appendLog(LogLevel.INFO, "system", "Izin notifikasi tidak diberikan oleh pengguna.")
      emitToast("Izin notifikasi belum aktif. Status tetap tampil di dalam aplikasi.")
    }
  }

  fun onAppResumed() {
    refreshPermissionStatuses()
    val prefs = _uiState.value.prefs
    val uriStr = prefs.deviceTreeUri ?: return
    val treeUri = Uri.parse(uriStr)
    val hasPerm = repository.deviceFolderSync.hasPersistedReadWritePermission(treeUri)
    _uiState.update { it.copy(hasDeviceFolderPermission = hasPerm) }
    if (hasPerm && prefs.autoSyncDeviceFolder && !_uiState.value.isLoadingInitial) {
      syncAllToDeviceFolder(silent = true)
    }
  }

  fun connectDeviceFolder(treeUri: Uri) {
    viewModelScope.launch {
      val appCtx = getApplication<Application>()
      runCatching {
        appCtx.contentResolver.takePersistableUriPermission(
          treeUri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      }
      val hasPerm = repository.deviceFolderSync.hasPersistedReadWritePermission(treeUri)
      val folderName = withContext(Dispatchers.IO) { repository.deviceFolderSync.getFolderDisplayName(treeUri) }
      // Reset sync manifest on newly chosen folder so existing device files are read into workspace
      syncedDevicePaths = emptySet()
      _uiState.update { state ->
        state.copy(
          prefs =
            state.prefs.copy(
              deviceTreeUri = treeUri.toString(),
              deviceFolderName = folderName,
              autoSyncDeviceFolder = true,
            ),
          hasDeviceFolderPermission = hasPerm,
        )
      }
      persistMeta()
      syncAllToDeviceFolder(silent = false, customBanner = "Terhubung ke '$folderName'")
    }
  }

  fun disconnectDeviceFolder() {
    deviceSyncJob?.cancel()
    syncedDevicePaths = emptySet()
    _uiState.update { state ->
      state.copy(
        prefs =
          state.prefs.copy(
            deviceTreeUri = null,
            deviceFolderName = null,
          ),
        hasDeviceFolderPermission = false,
        isSyncingDeviceFolder = false,
      )
    }
    persistMeta()
    emitToast("Koneksi folder perangkat dilepas.")
  }

  fun toggleAutoSyncDeviceFolder() {
    _uiState.update { state ->
      state.copy(prefs = state.prefs.copy(autoSyncDeviceFolder = !state.prefs.autoSyncDeviceFolder))
    }
    persistMeta()
  }

  fun syncAllToDeviceFolder(silent: Boolean = false, customBanner: String? = null) {
    val uriStr = _uiState.value.prefs.deviceTreeUri ?: return
    val treeUri = Uri.parse(uriStr)
    if (!repository.deviceFolderSync.hasPersistedReadWritePermission(treeUri)) {
      _uiState.update { it.copy(hasDeviceFolderPermission = false) }
      if (!silent) {
        emitToast("Izin baca/tulis folder perangkat belum aktif. Pilih ulang folder untuk memberi izin.")
      }
      return
    }
    if (deviceSyncJob?.isActive == true) return
    deviceSyncJob =
      viewModelScope.launch {
        _uiState.update { it.copy(isSyncingDeviceFolder = true, hasDeviceFolderPermission = true) }
        val appFsSnapshot = _uiState.value.fs
        val lastSyncedSnapshot = syncedDevicePaths
        val res =
          withContext(Dispatchers.IO) {
            repository.deviceFolderSync.syncBidirectionalWithDeviceTree(
              treeUri = treeUri,
              workspaceRoot = repository.workspaceRoot,
              appFs = appFsSnapshot,
              lastSyncedPaths = lastSyncedSnapshot,
            )
          }
        res.fold(
          onSuccess = { outcome ->
            syncedDevicePaths = outcome.nextSyncedPaths
            if (outcome.fsMutated) {
              val permsMap = _uiState.value.fs.mapValues { it.value.perm }
              val rescanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
              _uiState.update { state ->
                val removed = outcome.removedAppPaths
                val nextTabs =
                  state.openTabs.filterNot { tab ->
                    removed.any { r -> tab == r || tab.startsWith("$r/") }
                  }
                val nextUnsaved =
                  state.unsavedBuffers.filterKeys { key ->
                    removed.none { r -> key == r || key.startsWith("$r/") }
                  }
                val nextActive =
                  if (state.activeEditorTab in nextTabs) state.activeEditorTab else nextTabs.firstOrNull()
                state.copy(
                  fs = rescanned,
                  openTabs = nextTabs,
                  unsavedBuffers = nextUnsaved,
                  activeEditorTab = nextActive,
                  isSyncingDeviceFolder = false,
                )
              }
            } else {
              _uiState.update { it.copy(isSyncingDeviceFolder = false) }
            }
            persistMeta()

            if (!silent || outcome.deletedFromApp > 0 || outcome.pulledFromDevice > 0) {
              val parts = mutableListOf<String>()
              if (outcome.pulledFromDevice > 0) parts.add("${outcome.pulledFromDevice} dibaca dari perangkat")
              if (outcome.pushedToDevice > 0 && !silent) parts.add("${outcome.pushedToDevice} ditulis ke perangkat")
              if (outcome.deletedFromApp > 0) parts.add("${outcome.deletedFromApp} dihapus di app")
              if (outcome.deletedFromDevice > 0 && !silent) parts.add("${outcome.deletedFromDevice} dihapus di perangkat")
              val summary =
                if (parts.isEmpty()) "Folder perangkat sudah sinkron."
                else parts.joinToString(", ") + "."
              val prefix = customBanner?.let { "$it: " } ?: "Sinkron perangkat: "
              emitToast("$prefix$summary")
            }
          },
          onFailure = { err ->
            _uiState.update { it.copy(isSyncingDeviceFolder = false) }
            if (!silent) {
              emitToast("Gagal sinkron folder perangkat: ${err.message}")
            }
          },
        )
      }
  }

  private fun autoMirrorNodeIfEnabled(node: FsNode) {
    val prefs = _uiState.value.prefs
    val uriStr = prefs.deviceTreeUri ?: return
    if (!prefs.autoSyncDeviceFolder) return
    val treeUri = Uri.parse(uriStr)
    val diskFile = repository.resolveWorkspaceFile(node.path)
    viewModelScope.launch(Dispatchers.IO) {
      val res = repository.deviceFolderSync.writeSingleNodeToDeviceTree(treeUri, node, diskFile)
      if (res.isSuccess) {
        val nextSet = syncedDevicePaths.toMutableSet()
        nextSet.add(node.path)
        var parent = node.parentPath
        while (parent.isNotEmpty() && parent != "/") {
          nextSet.add(parent)
          val idx = parent.lastIndexOf('/')
          parent = if (idx <= 0) "/" else parent.substring(0, idx)
        }
        syncedDevicePaths = nextSet
        persistMeta()
      }
    }
  }

  private fun autoDeletePathsOnDeviceIfEnabled(paths: Collection<String>) {
    val prefs = _uiState.value.prefs
    val uriStr = prefs.deviceTreeUri ?: return
    if (!prefs.autoSyncDeviceFolder) return
    val treeUri = Uri.parse(uriStr)
    viewModelScope.launch(Dispatchers.IO) {
      paths.forEach { p -> repository.deviceFolderSync.deleteNodeFromDeviceTree(treeUri, p) }
      syncedDevicePaths =
        syncedDevicePaths.filterNot { existing ->
          paths.any { del -> existing == del || existing.startsWith("$del/") }
        }.toSet()
      persistMeta()
    }
  }

  /* ==================== NAVIGATION & PREFS ==================== */

  fun selectTab(tab: AppTab) {
    _uiState.update { it.copy(activeTab = tab) }
    if (tab == AppTab.FILES && _uiState.value.prefs.autoSyncDeviceFolder && _uiState.value.prefs.deviceTreeUri != null) {
      syncAllToDeviceFolder(silent = true)
    }
  }

  fun toggleTheme() {
    _uiState.update { it.copy(prefs = it.prefs.copy(darkTheme = !it.prefs.darkTheme)) }
    persistMeta()
  }

  fun toggleRailCollapsed() {
    _uiState.update { it.copy(prefs = it.prefs.copy(railCollapsed = !it.prefs.railCollapsed)) }
    persistMeta()
  }

  fun resetAllData() {
    viewModelScope.launch {
      httpServer.stop()
      mysqlServer.stop()
      syncedDevicePaths = emptySet()
      val fresh = withContext(Dispatchers.IO) { repository.resetAll() }
      undoStacks.clear()
      redoStacks.clear()
      val firstDb = fresh.databases.keys.firstOrNull().orEmpty()
      val firstTbl = fresh.databases[firstDb]?.keys?.firstOrNull().orEmpty()
      val port = fresh.services["apache"]?.port ?: 8080
      val mysqlPort = fresh.services["mysql"]?.port ?: 3306
      _uiState.value =
        DroidXamppUiState(
          fs = fresh.fs,
          services = fresh.services,
          logs = fresh.logs,
          databases = fresh.databases,
          prefs = fresh.prefs,
          isLoadingInitial = false,
          previewUrl = "http://127.0.0.1:$port/index.html",
          activeDb = firstDb,
          activeTable = firstTbl,
        )
      if (fresh.services["apache"]?.running == true) {
        startHttpServerInternal(port, silent = true)
      }
      if (fresh.services["mysql"]?.running == true) {
        startMysqlServerInternal(mysqlPort, silent = true)
      }
      emitToast("Data awal DroidXAMPP dipulihkan.")
    }
  }

  /* ==================== 1. SERVER CONTROL ==================== */

  fun toggleService(id: String, start: Boolean) {
    val current = _uiState.value.services[id] ?: return
    if (id == "apache") {
      if (start) {
        startHttpServerInternal(current.port)
      } else {
        viewModelScope.launch(Dispatchers.IO) { httpServer.stop() }
        val updated = current.copy(running = false, pid = null)
        _uiState.update { it.copy(services = it.services + (id to updated)) }
        appendLog(LogLevel.INFO, "apache", "HTTP Web Server dihentikan.")
        emitToast("${current.name} dihentikan.")
        persistMeta()
      }
      return
    }
    if (id == "mysql") {
      if (start) {
        startMysqlServerInternal(current.port)
      } else {
        viewModelScope.launch(Dispatchers.IO) { mysqlServer.stop() }
        val updated = current.copy(running = false, pid = null)
        _uiState.update { it.copy(services = it.services + (id to updated)) }
        appendLog(LogLevel.INFO, "mysql", "MySQL / MariaDB Engine dihentikan.")
        emitToast("${current.name} dihentikan.")
        persistMeta()
      }
      return
    }

    val newPid = if (start) Process.myPid() else null
    val updated = current.copy(running = start, pid = newPid)
    _uiState.update { it.copy(services = it.services + (id to updated)) }
    appendLog(
      LogLevel.INFO,
      id,
      if (start) "${current.name} dijalankan pada port ${current.port}."
      else "${current.name} dihentikan.",
    )
    emitToast("${current.name} ${if (start) "dinyalakan" else "dihentikan"}.")
    persistMeta()
  }

  fun restartService(id: String) {
    viewModelScope.launch {
      toggleService(id, false)
      delay(160)
      toggleService(id, true)
    }
  }

  fun startAllServices() {
    _uiState.value.services.forEach { (id, svc) ->
      if (!svc.running) toggleService(id, true)
    }
  }

  fun stopAllServices() {
    _uiState.value.services.forEach { (id, svc) ->
      if (svc.running) toggleService(id, false)
    }
  }

  fun updatePorts(apachePort: Int, mysqlPort: Int, ftpPort: Int) {
    val safeApachePort = apachePort.coerceIn(1024, 65535)
    val safeMysqlPort = mysqlPort.coerceIn(1024, 65535)
    val wasApacheRunning = _uiState.value.isApacheRunning
    val wasMysqlRunning = _uiState.value.isMysqlRunning
    _uiState.update { state ->
      val next = state.services.toMutableMap()
      next["apache"]?.let { next["apache"] = it.copy(port = safeApachePort) }
      next["mysql"]?.let { next["mysql"] = it.copy(port = safeMysqlPort) }
      next["ftp"]?.let { next["ftp"] = it.copy(port = ftpPort) }
      val currentPath = state.previewUrl.replace(Regex("^https?://[^/]+"), "")
      state.copy(
        services = next,
        previewUrl = "http://127.0.0.1:$safeApachePort${currentPath.ifBlank { "/index.html" }}",
      )
    }
    if (wasApacheRunning) {
      startHttpServerInternal(safeApachePort)
    }
    if (wasMysqlRunning) {
      startMysqlServerInternal(safeMysqlPort)
    }
    appendLog(
      LogLevel.INFO,
      "system",
      "Port diperbarui (HTTP:$safeApachePort, MySQL:$safeMysqlPort, FTP:$ftpPort).",
    )
    emitToast("Pengaturan port disimpan.")
  }

  fun setLogFilter(level: LogLevel?) {
    _uiState.update { it.copy(logFilterLevel = level) }
  }

  fun setLogSearch(query: String) {
    _uiState.update { it.copy(logSearchQuery = query) }
  }

  fun clearLogs() {
    _uiState.update { it.copy(logs = emptyList()) }
    persistMeta()
    emitToast("Log dibersihkan.")
  }

  /* ==================== 2. FILE MANAGER ==================== */

  fun goToDir(dir: String) {
    _uiState.update { it.copy(currentDir = dir, fmSelectedPaths = emptySet()) }
  }

  fun toggleTreeDrawer() {
    _uiState.update { it.copy(fmShowTree = !it.fmShowTree) }
  }

  fun setFmSearch(query: String) {
    _uiState.update { it.copy(fmSearchQuery = query) }
  }

  fun setFmSearchContent(enabled: Boolean) {
    _uiState.update { it.copy(fmSearchInContent = enabled) }
  }

  fun setFmSort(mode: SortMode) {
    _uiState.update { it.copy(fmSortMode = mode) }
  }

  fun toggleSelectPath(path: String) {
    _uiState.update { state ->
      val next = state.fmSelectedPaths.toMutableSet()
      if (!next.add(path)) next.remove(path)
      state.copy(fmSelectedPaths = next)
    }
  }

  fun toggleSelectAllInCurrentDir(visiblePaths: List<String>) {
    _uiState.update { state ->
      val allSelected = visiblePaths.isNotEmpty() && visiblePaths.all { it in state.fmSelectedPaths }
      state.copy(fmSelectedPaths = if (allSelected) emptySet() else visiblePaths.toSet())
    }
  }

  fun createNewFile(rawName: String, template: FileTemplate) {
    val cleanName = rawName.trim().trim('/')
    if (cleanName.isBlank()) {
      emitToast("Masukkan nama file.")
      return
    }
    val dir = _uiState.value.currentDir
    val fullPath = joinPath(dir, cleanName)
    if (_uiState.value.fs.containsKey(fullPath)) {
      emitToast("File sudah ada.")
      return
    }
    val content = SeedDefaults.templateContent(template)
    val bytesLen = content.toByteArray(Charsets.UTF_8).size.toLong()
    val node =
      FsNode(
        path = fullPath,
        isDir = false,
        perm = "0644",
        mtimeMillis = System.currentTimeMillis(),
        content = content,
        sizeBytes = bytesLen,
      )
    _uiState.update { it.copy(fs = it.fs + (fullPath to node)) }
    viewModelScope.launch(Dispatchers.IO) {
      repository.writeFileOnDisk(fullPath, content)
    }
    autoMirrorNodeIfEnabled(node)
    persistMeta()
    emitToast("File $cleanName dibuat.")
    openFileInEditor(fullPath)
  }

  fun createNewFolder(rawName: String) {
    val cleanName = rawName.trim().trim('/')
    if (cleanName.isBlank()) {
      emitToast("Masukkan nama folder.")
      return
    }
    val fullPath = joinPath(_uiState.value.currentDir, cleanName)
    if (_uiState.value.fs.containsKey(fullPath)) {
      emitToast("Folder sudah ada.")
      return
    }
    val node = FsNode(path = fullPath, isDir = true, perm = "0755", mtimeMillis = System.currentTimeMillis())
    _uiState.update { it.copy(fs = it.fs + (fullPath to node)) }
    viewModelScope.launch(Dispatchers.IO) {
      repository.createDirOnDisk(fullPath)
    }
    autoMirrorNodeIfEnabled(node)
    persistMeta()
    emitToast("Folder $cleanName dibuat.")
  }

  fun renamePath(oldPath: String, rawNewName: String) {
    val newName = rawNewName.trim().trim('/')
    val node = _uiState.value.fs[oldPath] ?: return
    if (newName.isBlank() || newName == node.name) return
    val newPath = joinPath(node.parentPath, newName)
    if (_uiState.value.fs.containsKey(newPath)) {
      emitToast("Nama sudah digunakan.")
      return
    }
    viewModelScope.launch(Dispatchers.IO) {
      repository.renameOnDisk(oldPath, newPath)
    }
    _uiState.update { state ->
      val nextFs = state.fs.toMutableMap()
      if (node.isDir) {
        val keys = nextFs.keys.filter { it == oldPath || it.startsWith("$oldPath/") }
        keys.forEach { k ->
          val moved = nextFs.remove(k) ?: return@forEach
          val targetPath = newPath + k.removePrefix(oldPath)
          nextFs[targetPath] = moved.copy(path = targetPath, mtimeMillis = System.currentTimeMillis())
        }
      } else {
        nextFs.remove(oldPath)
        nextFs[newPath] = node.copy(path = newPath, mtimeMillis = System.currentTimeMillis())
      }
      val nextTabs = state.openTabs.map { if (it == oldPath) newPath else it }
      val nextActive = if (state.activeEditorTab == oldPath) newPath else state.activeEditorTab
      state.copy(fs = nextFs, openTabs = nextTabs, activeEditorTab = nextActive)
    }
    autoDeletePathsOnDeviceIfEnabled(listOf(oldPath))
    _uiState.value.fs[newPath]?.let { autoMirrorNodeIfEnabled(it) }
    persistMeta()
    emitToast("Berhasil diubah nama.")
  }

  fun updatePermissions(path: String, newPerm: String) {
    val node = _uiState.value.fs[path] ?: return
    viewModelScope.launch(Dispatchers.IO) {
      repository.applyChmodOnDisk(path, newPerm)
    }
    _uiState.update { it.copy(fs = it.fs + (path to node.copy(perm = newPerm))) }
    persistMeta()
    emitToast("Izin diperbarui ke $newPerm.")
  }

  fun deletePaths(paths: Collection<String>) {
    if (paths.isEmpty()) return
    val pathsCopy = paths.toList()
    viewModelScope.launch(Dispatchers.IO) {
      pathsCopy.forEach { repository.deleteOnDisk(it) }
    }
    _uiState.update { state ->
      val nextFs = state.fs.toMutableMap()
      val removedFiles = mutableSetOf<String>()
      pathsCopy.forEach { p ->
        val node = nextFs[p]
        if (node?.isDir == true) {
          val keys = nextFs.keys.filter { it == p || it.startsWith("$p/") }
          keys.forEach { k ->
            nextFs.remove(k)
            removedFiles.add(k)
          }
        } else {
          nextFs.remove(p)
          removedFiles.add(p)
        }
      }
      val nextTabs = state.openTabs.filterNot { it in removedFiles }
      val nextActive =
        if (state.activeEditorTab in removedFiles) nextTabs.firstOrNull() else state.activeEditorTab
      state.copy(
        fs = nextFs,
        openTabs = nextTabs,
        activeEditorTab = nextActive,
        fmSelectedPaths = state.fmSelectedPaths - pathsCopy.toSet(),
      )
    }
    autoDeletePathsOnDeviceIfEnabled(pathsCopy)
    persistMeta()
    emitToast("${pathsCopy.size} item dihapus.")
  }

  fun copyOrCutToClipboard(mode: ClipboardMode, paths: List<String>) {
    if (paths.isEmpty()) return
    _uiState.update { it.copy(fmClipboard = ClipboardState(mode, paths)) }
    emitToast(
      "${if (mode == ClipboardMode.CUT) "Siap dipotong" else "Siap disalin"}: ${paths.size} item",
    )
  }

  fun clearClipboard() {
    _uiState.update { it.copy(fmClipboard = null) }
  }

  fun pasteClipboard() {
    val clip = _uiState.value.fmClipboard ?: return
    val destDir = _uiState.value.currentDir
    val opsToRunOnDisk = mutableListOf<Triple<String, String, Boolean>>() // src, dest, isCut

    _uiState.update { state ->
      val nextFs = state.fs.toMutableMap()
      val now = System.currentTimeMillis()
      clip.paths.forEach { src ->
        val srcNode = nextFs[src] ?: return@forEach
        var destPath = joinPath(destDir, srcNode.name)
        if (destPath == src && clip.mode == ClipboardMode.COPY) {
          destPath = joinPath(destDir, "salinan_${srcNode.name}")
        }
        opsToRunOnDisk.add(Triple(src, destPath, clip.mode == ClipboardMode.CUT && destPath != src))
        if (srcNode.isDir) {
          val keys = nextFs.keys.filter { it == src || it.startsWith("$src/") }
          keys.forEach { k ->
            val target = destPath + k.removePrefix(src)
            nextFs[target] = nextFs[k]!!.copy(path = target, mtimeMillis = now)
          }
        } else {
          nextFs[destPath] = srcNode.copy(path = destPath, mtimeMillis = now)
        }
        if (clip.mode == ClipboardMode.CUT && destPath != src) {
          if (srcNode.isDir) {
            nextFs.keys.filter { it == src || it.startsWith("$src/") }.forEach { nextFs.remove(it) }
          } else {
            nextFs.remove(src)
          }
        }
      }
      state.copy(fs = nextFs, fmClipboard = null)
    }

    viewModelScope.launch(Dispatchers.IO) {
      opsToRunOnDisk.forEach { (src, dest, deleteSrc) ->
        repository.copyOnDisk(src, dest)
        if (deleteSrc) repository.deleteOnDisk(src)
      }
    }
    persistMeta()
    emitToast("Berhasil ditempel ke $destDir.")
  }

  fun importDeviceFiles(uris: List<Uri>) {
    if (uris.isEmpty()) return
    val dir = _uiState.value.currentDir
    viewModelScope.launch {
      var regularCount = 0
      var zipFilesExtracted = 0
      var zipDirsExtracted = 0
      val writtenNodes = mutableListOf<FsNode>()

      withContext(Dispatchers.IO) {
        uris.forEach { uri ->
          try {
            val name = repository.getDisplayNameFromUri(uri)
            if (name.lowercase().endsWith(".zip")) {
              val report = repository.importAndExtractZip(uri, dir)
              zipFilesExtracted += report.extractedFiles
              zipDirsExtracted += report.extractedDirs
            } else {
              val (fileName, content) = repository.readFileFromUri(uri)
              val full = joinPath(dir, fileName)
              val mtime = repository.writeFileOnDisk(full, content)
              writtenNodes.add(
                FsNode(
                  path = full,
                  isDir = false,
                  perm = "0644",
                  mtimeMillis = mtime,
                  content = content,
                  sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
                )
              )
              regularCount++
            }
          } catch (_: Exception) {
          }
        }
      }

      if (regularCount == 0 && zipFilesExtracted == 0 && zipDirsExtracted == 0) {
        emitToast("Gagal membaca file terpilih.")
        return@launch
      }

      val permsMap = _uiState.value.fs.mapValues { it.value.perm }
      val rescanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
      _uiState.update { it.copy(fs = rescanned) }
      writtenNodes.forEach { autoMirrorNodeIfEnabled(it) }
      if (zipFilesExtracted > 0 || zipDirsExtracted > 0) {
        syncAllToDeviceFolder(silent = true)
      }
      persistMeta()

      val msg =
        when {
          zipFilesExtracted > 0 && regularCount > 0 ->
            "$regularCount file diunggah & $zipFilesExtracted file diekstrak dari ZIP ke $dir."
          zipFilesExtracted > 0 || zipDirsExtracted > 0 ->
            "ZIP diekstrak ke $dir ($zipFilesExtracted file, $zipDirsExtracted folder)."
          else -> "$regularCount file berhasil diunggah ke $dir."
        }
      emitToast(msg)
    }
  }

  fun importMediaFiles(uris: List<Uri>) {
    if (uris.isEmpty()) return
    val curDir = _uiState.value.currentDir
    val targetDir = if (curDir.startsWith("/htdocs")) curDir else "/htdocs/assets"
    viewModelScope.launch {
      var savedCount = 0
      withContext(Dispatchers.IO) {
        repository.createDirOnDisk(targetDir)
        uris.forEach { uri ->
          runCatching {
            val (fileName, bytes) = repository.readBytesFromUri(uri)
            val full = joinPath(targetDir, fileName)
            repository.writeBytesOnDisk(full, bytes)
            savedCount++
          }
        }
      }
      if (savedCount == 0) {
        emitToast("Tidak ada media yang berhasil diimpor.")
        return@launch
      }
      val permsMap = _uiState.value.fs.mapValues { it.value.perm }
      val rescanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
      _uiState.update { it.copy(fs = rescanned) }
      syncAllToDeviceFolder(silent = true)
      persistMeta()
      appendLog(LogLevel.INFO, "files", "$savedCount file media diimpor via Photo Picker ke $targetDir.")
      emitToast("$savedCount file media diimpor ke $targetDir.")
    }
  }

  fun uploadAndExtractZip(uri: Uri) {
    val dir = _uiState.value.currentDir
    viewModelScope.launch {
      val result =
        withContext(Dispatchers.IO) {
          runCatching { repository.importAndExtractZip(uri, dir) }
        }
      result.fold(
        onSuccess = { report ->
          val permsMap = _uiState.value.fs.mapValues { it.value.perm }
          val rescanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
          _uiState.update { it.copy(fs = rescanned) }
          persistMeta()
          if (_uiState.value.prefs.autoSyncDeviceFolder && _uiState.value.prefs.deviceTreeUri != null) {
            syncAllToDeviceFolder(silent = true)
          }
          val extra = if (report.skippedUnsafe > 0) " (${report.skippedUnsafe} file berisiko dilewati)" else ""
          emitToast("ZIP diekstrak ke $dir: ${report.extractedFiles} file, ${report.extractedDirs} folder$extra.")
        },
        onFailure = { err ->
          emitToast("Gagal mengekstrak ZIP: ${err.message}")
        },
      )
    }
  }

  fun extractWorkspaceZipFile(zipPath: String) {
    val node = _uiState.value.fs[zipPath] ?: return
    val targetDir = node.parentPath
    viewModelScope.launch {
      val result =
        withContext(Dispatchers.IO) {
          runCatching { repository.extractWorkspaceZip(zipPath, targetDir) }
        }
      result.fold(
        onSuccess = { report ->
          val permsMap = _uiState.value.fs.mapValues { it.value.perm }
          val rescanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
          _uiState.update { it.copy(fs = rescanned) }
          persistMeta()
          if (_uiState.value.prefs.autoSyncDeviceFolder && _uiState.value.prefs.deviceTreeUri != null) {
            syncAllToDeviceFolder(silent = true)
          }
          emitToast("${node.name} diekstrak ke $targetDir (${report.extractedFiles} file).")
        },
        onFailure = { err ->
          emitToast("Gagal mengekstrak ${node.name}: ${err.message}")
        },
      )
    }
  }

  fun exportZipToUri(uri: Uri) {
    val fsSnapshot = _uiState.value.fs
    viewModelScope.launch {
      val ok = withContext(Dispatchers.IO) {
        try {
          repository.exportZip(uri, fsSnapshot)
          true
        } catch (_: Exception) {
          false
        }
      }
      emitToast(if (ok) "Proyek diekspor ke .ZIP." else "Gagal mengekspor .ZIP.")
    }
  }

  fun exportSingleFileToUri(path: String, uri: Uri) {
    val content = _uiState.value.fs[path]?.content ?: return
    viewModelScope.launch {
      val ok = withContext(Dispatchers.IO) {
        try {
          repository.writeTextToUri(uri, content)
          true
        } catch (_: Exception) {
          false
        }
      }
      emitToast(if (ok) "File disimpan ke perangkat." else "Gagal menyimpan file.")
    }
  }

  fun exportJsonBackup(uri: Uri) {
    val state = _uiState.value
    viewModelScope.launch {
      val ok = withContext(Dispatchers.IO) {
        try {
          repository.exportBackupJson(uri, state.fs, state.databases)
          true
        } catch (_: Exception) {
          false
        }
      }
      emitToast(if (ok) "Backup JSON diekspor." else "Gagal mengekspor backup JSON.")
    }
  }

  fun importJsonBackup(uri: Uri) {
    viewModelScope.launch {
      val result = withContext(Dispatchers.IO) {
        try {
          repository.importBackupJson(uri)
        } catch (_: Exception) {
          null
        }
      }
      if (result == null || (result.first == null && result.second == null)) {
        emitToast("File JSON tidak valid.")
        return@launch
      }
      _uiState.update { state ->
        val nextFs = result.first ?: state.fs
        val nextDb = result.second ?: state.databases
        val firstDb = nextDb.keys.firstOrNull().orEmpty()
        val firstTbl = nextDb[firstDb]?.keys?.firstOrNull().orEmpty()
        state.copy(fs = nextFs, databases = nextDb, activeDb = firstDb, activeTable = firstTbl)
      }
      persistMeta()
      emitToast("Backup JSON berhasil diimpor.")
    }
  }

  /* ==================== 3. CODE EDITOR ==================== */

  fun openFileInEditor(path: String) {
    val node = _uiState.value.fs[path] ?: return
    if (node.isDir) {
      goToDir(path)
      return
    }
    _uiState.update { state ->
      val tabs = if (path in state.openTabs) state.openTabs else state.openTabs + path
      state.copy(openTabs = tabs, activeEditorTab = path, activeTab = AppTab.EDITOR)
    }
  }

  fun selectEditorTab(path: String) {
    _uiState.update { it.copy(activeEditorTab = path) }
  }

  fun closeEditorTab(path: String) {
    _uiState.update { state ->
      val nextTabs = state.openTabs.filterNot { it == path }
      val nextUnsaved = state.unsavedBuffers - path
      val nextActive =
        if (state.activeEditorTab == path) nextTabs.firstOrNull() else state.activeEditorTab
      state.copy(openTabs = nextTabs, unsavedBuffers = nextUnsaved, activeEditorTab = nextActive)
    }
  }

  fun updateEditorText(newText: String, cursorOffset: Int? = null) {
    val path = _uiState.value.activeEditorTab ?: return
    val currentText =
      _uiState.value.unsavedBuffers[path] ?: _uiState.value.fs[path]?.content.orEmpty()
    if (newText != currentText) {
      val stack = undoStacks.getOrPut(path) { ArrayDeque() }
      stack.addLast(currentText)
      if (stack.size > 50) stack.removeFirst()
      redoStacks[path]?.clear()
    }
    _uiState.update { state ->
      state.copy(
        unsavedBuffers = state.unsavedBuffers + (path to newText),
        editorCursorOffset = cursorOffset ?: state.editorCursorOffset,
      )
    }
  }

  fun updateEditorCursor(cursorOffset: Int) {
    _uiState.update { it.copy(editorCursorOffset = cursorOffset) }
  }

  fun saveActiveEditorFile() {
    val state = _uiState.value
    val path = state.activeEditorTab ?: return
    val node = state.fs[path] ?: return
    val content = state.unsavedBuffers[path] ?: node.content
    val updatedNode =
      node.copy(
        content = content,
        mtimeMillis = System.currentTimeMillis(),
        sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong(),
      )
    _uiState.update { s ->
      s.copy(
        fs = s.fs + (path to updatedNode),
        unsavedBuffers = s.unsavedBuffers - path,
      )
    }
    viewModelScope.launch(Dispatchers.IO) {
      repository.writeFileOnDisk(path, content)
    }
    autoMirrorNodeIfEnabled(updatedNode)
    persistMeta()
    emitToast("Tersimpan: ${node.name}")
  }

  fun undoEditor() {
    val path = _uiState.value.activeEditorTab ?: return
    val stack = undoStacks[path] ?: return
    if (stack.isEmpty()) return
    val currentText =
      _uiState.value.unsavedBuffers[path] ?: _uiState.value.fs[path]?.content.orEmpty()
    redoStacks.getOrPut(path) { ArrayDeque() }.addLast(currentText)
    val prev = stack.removeLast()
    _uiState.update { it.copy(unsavedBuffers = it.unsavedBuffers + (path to prev)) }
  }

  fun redoEditor() {
    val path = _uiState.value.activeEditorTab ?: return
    val stack = redoStacks[path] ?: return
    if (stack.isEmpty()) return
    val currentText =
      _uiState.value.unsavedBuffers[path] ?: _uiState.value.fs[path]?.content.orEmpty()
    undoStacks.getOrPut(path) { ArrayDeque() }.addLast(currentText)
    val next = stack.removeLast()
    _uiState.update { it.copy(unsavedBuffers = it.unsavedBuffers + (path to next)) }
  }

  fun toggleWordWrap() {
    _uiState.update { it.copy(prefs = it.prefs.copy(wordWrap = !it.prefs.wordWrap)) }
    persistMeta()
  }

  fun changeEditorFontSize(delta: Float) {
    _uiState.update { state ->
      val next = (state.prefs.fontSizeSp + delta).coerceIn(10f, 22f)
      state.copy(prefs = state.prefs.copy(fontSizeSp = next))
    }
    persistMeta()
  }

  fun toggleFindBar() {
    _uiState.update { it.copy(findBarVisible = !it.findBarVisible) }
  }

  fun setFindQuery(q: String) {
    _uiState.update { it.copy(findQuery = q) }
  }

  fun setReplaceQuery(q: String) {
    _uiState.update { it.copy(replaceQuery = q) }
  }

  fun replaceFirstInEditor() {
    val state = _uiState.value
    val path = state.activeEditorTab ?: return
    val q = state.findQuery
    if (q.isEmpty()) return
    val content = state.unsavedBuffers[path] ?: state.fs[path]?.content.orEmpty()
    if (!content.contains(q)) {
      emitToast("Teks tidak ditemukan.")
      return
    }
    updateEditorText(content.replaceFirst(q, state.replaceQuery))
  }

  fun replaceAllInEditor() {
    val state = _uiState.value
    val path = state.activeEditorTab ?: return
    val q = state.findQuery
    if (q.isEmpty()) return
    val content = state.unsavedBuffers[path] ?: state.fs[path]?.content.orEmpty()
    if (!content.contains(q)) {
      emitToast("Teks tidak ditemukan.")
      return
    }
    updateEditorText(content.replace(q, state.replaceQuery))
    emitToast("Semua kecocokan diganti.")
  }

  fun insertSnippet(snippet: CodeSnippet) {
    val state = _uiState.value
    val path = state.activeEditorTab ?: return
    val content = state.unsavedBuffers[path] ?: state.fs[path]?.content.orEmpty()
    val pos = state.editorCursorOffset.coerceIn(0, content.length)
    val insert = SeedDefaults.snippetContent(snippet)
    val next = content.substring(0, pos) + insert + content.substring(pos)
    updateEditorText(next, pos + insert.length)
  }

  fun formatActiveJson() {
    val state = _uiState.value
    val path = state.activeEditorTab ?: return
    val ext = path.substringAfterLast('.', "").lowercase()
    if (ext != "json") {
      emitToast("Format otomatis penuh tersedia untuk file JSON.")
      return
    }
    val content = (state.unsavedBuffers[path] ?: state.fs[path]?.content.orEmpty()).trim()
    try {
      val formatted =
        if (content.startsWith("[")) JSONArray(content).toString(2)
        else JSONObject(content).toString(2)
      updateEditorText(formatted)
      emitToast("JSON dirapikan.")
    } catch (_: Exception) {
      emitToast("JSON tidak valid.")
    }
  }

  fun saveAndPreviewActiveFile() {
    saveActiveEditorFile()
    val path = _uiState.value.activeEditorTab
    val port = _uiState.value.apachePort
    val url =
      if (path != null && path.startsWith("/htdocs/")) {
        "http://127.0.0.1:$port${path.removePrefix("/htdocs")}"
      } else {
        "http://127.0.0.1:$port/index.html"
      }
    _uiState.update {
      it.copy(
        previewUrl = url,
        activeTab = AppTab.PREVIEW,
        previewReloadKey = it.previewReloadKey + 1,
      )
    }
  }

  /* ==================== 4. PREVIEW LOCALHOST ==================== */

  fun setPreviewUrl(url: String) {
    _uiState.update { it.copy(previewUrl = url) }
  }

  fun reloadPreview() {
    _uiState.update { it.copy(previewReloadKey = it.previewReloadKey + 1) }
  }

  fun setPreviewViewport(vp: PreviewViewport) {
    _uiState.update { it.copy(previewViewport = vp) }
  }

  fun startApacheAndReloadPreview() {
    toggleService("apache", true)
    reloadPreview()
  }

  fun openPhpMyAdmin() {
    if (!_uiState.value.isApacheRunning) {
      toggleService("apache", true)
    }
    if (!_uiState.value.isMysqlRunning) {
      toggleService("mysql", true)
    }
    val port = _uiState.value.apachePort
    _uiState.update {
      it.copy(
        previewUrl = "http://127.0.0.1:$port/phpmyadmin/",
        activeTab = AppTab.PREVIEW,
        previewReloadKey = it.previewReloadKey + 1,
      )
    }
  }

  /* ==================== 5. DATABASE MINI & MYSQL ENGINE ==================== */

  fun selectDatabase(dbName: String) {
    val firstTbl = _uiState.value.databases[dbName]?.keys?.firstOrNull().orEmpty()
    _uiState.update { it.copy(activeDb = dbName, activeTable = firstTbl) }
  }

  fun selectTable(tableName: String) {
    _uiState.update { it.copy(activeTable = tableName) }
  }

  fun setDbSqlTab(isSql: Boolean) {
    _uiState.update { it.copy(dbSqlTabSelected = isSql) }
  }

  fun createDatabase(rawName: String) {
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { repository.sqlDbManager.createDatabase(rawName) }
      res.fold(
        onSuccess = { created ->
          refreshDatabasesFromSqliteAsync()
          _uiState.update { it.copy(activeDb = created, activeTable = "") }
          emitToast("Database $created dibuat.")
        },
        onFailure = { emitToast(it.message ?: "Gagal membuat database.") },
      )
    }
  }

  fun dropActiveDatabase() {
    val dbName = _uiState.value.activeDb
    if (dbName.isBlank()) return
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { repository.sqlDbManager.dropDatabase(dbName) }
      res.fold(
        onSuccess = { deleted ->
          refreshDatabasesFromSqliteAsync()
          emitToast("Database $deleted dihapus.")
        },
        onFailure = { emitToast(it.message ?: "Gagal menghapus database.") },
      )
    }
  }

  fun createTable(rawName: String, columnsCsv: String) {
    val dbName = _uiState.value.activeDb
    if (dbName.isBlank()) return
    val cols = columnsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    viewModelScope.launch {
      val res = withContext(Dispatchers.IO) { repository.sqlDbManager.createTable(dbName, rawName, cols) }
      res.fold(
        onSuccess = { created ->
          refreshDatabasesFromSqliteAsync()
          _uiState.update { it.copy(activeTable = created) }
          emitToast("Tabel $created dibuat.")
        },
        onFailure = { emitToast(it.message ?: "Gagal membuat tabel.") },
      )
    }
  }

  fun dropActiveTable() {
    val dbName = _uiState.value.activeDb
    val tblName = _uiState.value.activeTable
    if (dbName.isBlank() || tblName.isBlank()) return
    viewModelScope.launch {
      withContext(Dispatchers.IO) { repository.sqlDbManager.dropTable(dbName, tblName) }
      refreshDatabasesFromSqliteAsync()
      emitToast("Tabel $tblName dihapus.")
    }
  }

  fun truncateActiveTable() {
    val dbName = _uiState.value.activeDb
    val tblName = _uiState.value.activeTable
    if (dbName.isBlank() || tblName.isBlank()) return
    viewModelScope.launch {
      withContext(Dispatchers.IO) { repository.sqlDbManager.truncateTable(dbName, tblName) }
      refreshDatabasesFromSqliteAsync()
      emitToast("Tabel $tblName dikosongkan.")
    }
  }

  fun addRowToActiveTable(rowValues: Map<String, String>) {
    val dbName = _uiState.value.activeDb
    val tblName = _uiState.value.activeTable
    if (dbName.isBlank() || tblName.isBlank()) return
    viewModelScope.launch {
      val err =
        withContext(Dispatchers.IO) {
          runCatching { repository.sqlDbManager.insertRow(dbName, tblName, rowValues) }.exceptionOrNull()
        }
      if (err == null) {
        refreshDatabasesFromSqliteAsync()
        emitToast("Baris disimpan.")
      } else {
        emitToast("Gagal menyimpan baris: ${err.message}")
      }
    }
  }

  fun updateRowInActiveTable(index: Int, rowValues: Map<String, String>) {
    val dbName = _uiState.value.activeDb
    val tblName = _uiState.value.activeTable
    if (dbName.isBlank() || tblName.isBlank()) return
    viewModelScope.launch {
      val err =
        withContext(Dispatchers.IO) {
          runCatching { repository.sqlDbManager.updateRowAt(dbName, tblName, index, rowValues) }.exceptionOrNull()
        }
      if (err == null) {
        refreshDatabasesFromSqliteAsync()
        emitToast("Baris diperbarui.")
      } else {
        emitToast("Gagal memperbarui baris: ${err.message}")
      }
    }
  }

  fun deleteRowFromActiveTable(index: Int) {
    val dbName = _uiState.value.activeDb
    val tblName = _uiState.value.activeTable
    if (dbName.isBlank() || tblName.isBlank()) return
    viewModelScope.launch {
      withContext(Dispatchers.IO) { repository.sqlDbManager.deleteRowAt(dbName, tblName, index) }
      refreshDatabasesFromSqliteAsync()
      emitToast("Baris dihapus.")
    }
  }

  fun exportActiveDbSqlToUri(uri: Uri) {
    val dbName = _uiState.value.activeDb
    if (dbName.isBlank()) return
    viewModelScope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          val sql = repository.sqlDbManager.exportDatabaseSql(dbName)
          repository.writeTextToUri(uri, sql)
        }
      }.onSuccess {
        emitToast("Dump $dbName.sql berhasil diekspor.")
      }.onFailure {
        emitToast("Gagal ekspor SQL: ${it.message}")
      }
    }
  }

  fun importSqlFileFromUri(uri: Uri) {
    val initialDb = _uiState.value.activeDb
    viewModelScope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          val (fileName, sqlText) = repository.readSqlFileFromUri(uri)
          if (sqlText.isBlank()) {
            throw IllegalArgumentException("File $fileName kosong atau tidak berisi perintah SQL.")
          }
          val report = repository.sqlDbManager.importSqlScript(sqlText, initialDb)
          val snapshot = repository.sqlDbManager.readAllSnapshot()
          Triple(fileName, report, snapshot)
        }
      }.onSuccess { (fileName, report, snapshot) ->
        val nextDb =
          report.activeDbAfter.takeIf { it.isNotBlank() && snapshot.containsKey(it) }
            ?: initialDb.takeIf { snapshot.containsKey(it) }
            ?: snapshot.keys.firstOrNull().orEmpty()
        val nextTable =
          _uiState.value.activeTable.takeIf { snapshot[nextDb]?.containsKey(it) == true }
            ?: snapshot[nextDb]?.keys?.firstOrNull().orEmpty()

        _uiState.update {
          it.copy(
            databases = snapshot,
            activeDb = nextDb,
            activeTable = nextTable,
            sqlResult = report.lastResult,
          )
        }

        when (val res = report.lastResult) {
          is SqlExecutionResult.ErrorResult -> {
            appendLog(LogLevel.ERROR, "mysql", "Impor $fileName gagal: ${res.error}")
            emitToast("Impor SQL gagal: ${res.error}")
          }
          else -> {
            val tblCount = snapshot[nextDb]?.size ?: 0
            appendLog(
              LogLevel.INFO,
              "mysql",
              "Impor $fileName selesai ke '$nextDb' (${report.statementsExecuted} statement, $tblCount tabel).",
            )
            emitToast("Impor $fileName berhasil (${report.statementsExecuted} perintah ke $nextDb).")
          }
        }
      }.onFailure { err ->
        appendLog(LogLevel.ERROR, "mysql", "Gagal membaca/impor file SQL: ${err.message}")
        emitToast("Gagal impor SQL: ${err.message ?: "kesalahan tidak diketahui"}")
      }
    }
  }

  fun setSqlQuery(sql: String) {
    _uiState.update { it.copy(sqlQueryText = sql) }
  }

  fun runSqlQuery() {
    val state = _uiState.value
    viewModelScope.launch {
      val report =
        withContext(Dispatchers.IO) {
          repository.sqlDbManager.executeScript(state.sqlQueryText, state.activeDb)
        }
      refreshDatabasesFromSqliteAsync()
      _uiState.update {
        it.copy(
          activeDb = if (report.activeDbAfter.isNotBlank()) report.activeDbAfter else it.activeDb,
          sqlResult = report.lastResult,
        )
      }
    }
  }

  /* ==================== 6. TERMINAL & LIBRARY INSTALLER ==================== */

  fun setTerminalInput(text: String) {
    _uiState.update { it.copy(terminalCommandInput = text) }
  }

  fun clearTerminal() {
    _uiState.update {
      it.copy(
        terminalLines = listOf(
          TerminalLine(
            termLineIdGen.incrementAndGet(),
            "Terminal dibersihkan. Direktori aktif: ${it.terminalCwd}",
            TerminalLineKind.INFO,
          )
        )
      )
    }
  }

  fun cancelTerminalCommand() {
    terminalEngine.cancelActiveExecution()
    terminalJob?.cancel()
    terminalJob = null
    _uiState.update { s ->
      s.copy(
        terminalIsRunning = false,
        terminalLines =
          (s.terminalLines + TerminalLine(termLineIdGen.incrementAndGet(), "^C Dibatalkan oleh pengguna.", TerminalLineKind.STDERR))
            .takeLast(400),
      )
    }
  }

  fun runTerminalCommand(commandOverride: String? = null) {
    val state = _uiState.value
    val cmd = (commandOverride ?: state.terminalCommandInput).trim()
    if (cmd.isEmpty() || state.terminalIsRunning) return

    val promptLine =
      TerminalLine(
        termLineIdGen.incrementAndGet(),
        "root@droidxampp:${state.terminalCwd}$ $cmd",
        TerminalLineKind.COMMAND,
      )
    _uiState.update { s ->
      val nextHist = (s.terminalHistory.filterNot { it == cmd } + cmd).takeLast(50)
      s.copy(
        terminalCommandInput = if (commandOverride == null) "" else s.terminalCommandInput,
        terminalHistory = nextHist,
        terminalIsRunning = true,
        terminalLines = (s.terminalLines + promptLine).takeLast(400),
      )
    }

    terminalJob =
      viewModelScope.launch {
        val currentCwd = _uiState.value.terminalCwd
        val currentEnv = _uiState.value.terminalEnv

        val outcome =
          withContext(Dispatchers.IO) {
            terminalEngine.execute(cmd, currentCwd, currentEnv) { kind, text ->
              val entry = TerminalLine(termLineIdGen.incrementAndGet(), text, kind)
              _uiState.update { s ->
                s.copy(terminalLines = (s.terminalLines + entry).takeLast(400))
              }
            }
          }

        if (outcome.requestClear) {
          clearTerminal()
          _uiState.update { it.copy(terminalIsRunning = false) }
          return@launch
        }

        if (outcome.fsMutated) {
          val permsMap = _uiState.value.fs.mapValues { it.value.perm }
          val scanned = withContext(Dispatchers.IO) { repository.scanWorkspaceFs(permsMap) }
          _uiState.update { it.copy(fs = scanned) }
          persistMeta()
          if (_uiState.value.prefs.autoSyncDeviceFolder && _uiState.value.prefs.deviceTreeUri != null) {
            syncAllToDeviceFolder()
          }
        }

        if (outcome.dbMutated) {
          refreshDatabasesFromSqliteAsync()
        }

        if (outcome.requestSyncDevice) {
          syncAllToDeviceFolder()
        }

        val ollamaUpdated =
          outcome.nextOllamaBaseUrl != null || outcome.nextOllamaModel != null || outcome.switchToOllamaProvider
        _uiState.update { s ->
          val updatedPrefs =
            if (ollamaUpdated) {
              s.prefs.copy(
                aiProvider = if (outcome.switchToOllamaProvider) AiProvider.OLLAMA else s.prefs.aiProvider,
                ollamaBaseUrl = outcome.nextOllamaBaseUrl ?: s.prefs.ollamaBaseUrl,
                ollamaModel = outcome.nextOllamaModel ?: s.prefs.ollamaModel,
              )
            } else {
              s.prefs
            }
          s.copy(
            prefs = updatedPrefs,
            terminalCwd = outcome.nextWorkspaceCwd,
            terminalEnv = outcome.nextEnv,
            terminalIsRunning = false,
          )
        }
        if (ollamaUpdated) {
          persistMeta()
        }
      }
  }

  /* ==================== 7. ASISTEN AI DROIDXAMPP ==================== */

  fun openAiAssistant(initialPrompt: String? = null) {
    _uiState.update { state ->
      state.copy(
        aiAssistantVisible = true,
        aiInput = initialPrompt ?: state.aiInput,
        aiError = null,
      )
    }
  }

  fun closeAiAssistant() {
    _uiState.update { it.copy(aiAssistantVisible = false) }
  }

  fun setAiInput(text: String) {
    _uiState.update { it.copy(aiInput = text) }
  }

  fun toggleAiIncludeContext() {
    _uiState.update { it.copy(aiIncludeContext = !it.aiIncludeContext) }
  }

  fun dismissAiError() {
    _uiState.update { it.copy(aiError = null) }
  }

  fun selectAiProvider(provider: AiProvider) {
    _uiState.update { state ->
      state.copy(
        prefs = state.prefs.copy(aiProvider = provider),
        aiError = null,
        aiDiscoveredModels = emptyList(),
        aiProbeOk = null,
        aiProbeMessage = null,
        aiLocalConfigExpanded = provider != AiProvider.GEMINI,
      )
    }
    persistMeta()
  }

  fun setActiveLocalBaseUrl(url: String) {
    _uiState.update { state ->
      val updatedPrefs =
        when (state.prefs.aiProvider) {
          AiProvider.OLLAMA -> state.prefs.copy(ollamaBaseUrl = url)
          AiProvider.LM_STUDIO -> state.prefs.copy(lmStudioBaseUrl = url)
          AiProvider.GEMINI -> state.prefs
        }
      val nextEnv =
        if (state.prefs.aiProvider == AiProvider.OLLAMA && url.isNotBlank()) {
          state.terminalEnv + ("OLLAMA_HOST" to url)
        } else {
          state.terminalEnv
        }
      state.copy(prefs = updatedPrefs, terminalEnv = nextEnv, aiProbeOk = null, aiProbeMessage = null)
    }
    persistMeta()
  }

  fun setActiveLocalModel(model: String) {
    _uiState.update { state ->
      val updatedPrefs =
        when (state.prefs.aiProvider) {
          AiProvider.OLLAMA -> state.prefs.copy(ollamaModel = model)
          AiProvider.LM_STUDIO -> state.prefs.copy(lmStudioModel = model)
          AiProvider.GEMINI -> state.prefs
        }
      state.copy(prefs = updatedPrefs)
    }
    persistMeta()
  }

  fun toggleAiLocalConfigExpanded() {
    _uiState.update { it.copy(aiLocalConfigExpanded = !it.aiLocalConfigExpanded) }
  }

  fun probeLocalAiServer() {
    val snapshot = _uiState.value
    val provider = snapshot.prefs.aiProvider
    if (provider == AiProvider.GEMINI || snapshot.aiIsProbing) return
    val baseUrl = snapshot.activeAiBaseUrl
    viewModelScope.launch {
      _uiState.update { it.copy(aiIsProbing = true, aiProbeMessage = null, aiProbeOk = null) }
      val res = aiRepository.probeLocalModels(provider, baseUrl)
      _uiState.update { state ->
        var nextPrefs = state.prefs
        if (res.ok && res.models.isNotEmpty()) {
          val curModel = state.activeAiModelName
          if (curModel.isBlank() || (curModel !in res.models && curModel == "local-model")) {
            nextPrefs =
              when (provider) {
                AiProvider.OLLAMA -> nextPrefs.copy(ollamaModel = res.models.first())
                AiProvider.LM_STUDIO -> nextPrefs.copy(lmStudioModel = res.models.first())
                AiProvider.GEMINI -> nextPrefs
              }
          }
        }
        state.copy(
          prefs = nextPrefs,
          aiIsProbing = false,
          aiDiscoveredModels = res.models,
          aiProbeOk = res.ok,
          aiProbeMessage = res.message,
        )
      }
      persistMeta()
    }
  }

  fun clearAiChat() {
    aiChatJob?.cancel()
    aiChatJob = null
    _uiState.update {
      it.copy(
        aiMessages = defaultAiWelcomeMessages(),
        aiIsGenerating = false,
        aiError = null,
      )
    }
  }

  fun cancelAiGeneration() {
    aiChatJob?.cancel()
    aiChatJob = null
    _uiState.update { state ->
      val updatedMsgs =
        state.aiMessages.map { msg ->
          if (msg.isStreaming) {
            val suffix = if (msg.text.isBlank()) "[Dihentikan oleh pengguna]" else "${msg.text}\n\n[Dihentikan]"
            msg.copy(text = suffix, isStreaming = false)
          } else {
            msg
          }
        }
      state.copy(aiIsGenerating = false, aiMessages = updatedMsgs)
    }
  }

  fun sendAiMessage(promptOverride: String? = null) {
    val stateSnapshot = _uiState.value
    val prompt = (promptOverride ?: stateSnapshot.aiInput).trim()
    if (prompt.isEmpty() || stateSnapshot.aiIsGenerating) return

    val activeProvider = stateSnapshot.prefs.aiProvider
    val activeUrl = stateSnapshot.activeAiBaseUrl
    val activeModel = stateSnapshot.activeAiModelName
    val providerBadge = "${activeProvider.label} • $activeModel"

    val historyBeforeUser = stateSnapshot.aiMessages.drop(1) // Skip static welcome banner in chat history
    val userMsgId = aiMsgIdGen.incrementAndGet()
    val assistantMsgId = aiMsgIdGen.incrementAndGet()

    val userMessage = AiChatMessage(id = userMsgId, isUser = true, text = prompt)
    val assistantPlaceholder =
      AiChatMessage(
        id = assistantMsgId,
        isUser = false,
        text = "",
        isStreaming = true,
        providerLabel = providerBadge,
      )

    val fullPrompt =
      if (stateSnapshot.aiIncludeContext) {
        buildAiPromptWithContext(prompt, stateSnapshot)
      } else {
        prompt
      }

    _uiState.update { s ->
      s.copy(
        aiInput = if (promptOverride == null) "" else s.aiInput,
        aiIsGenerating = true,
        aiError = null,
        aiMessages = s.aiMessages + userMessage + assistantPlaceholder,
      )
    }

    aiChatJob =
      viewModelScope.launch {
        try {
          val finalText =
            aiRepository.streamChatReply(
              provider = activeProvider,
              baseUrl = activeUrl,
              modelName = activeModel,
              history = historyBeforeUser,
              userPromptWithContext = fullPrompt,
              onStreamingDelta = { accumulated ->
                _uiState.update { s ->
                  s.copy(
                    aiMessages =
                      s.aiMessages.map { msg ->
                        if (msg.id == assistantMsgId) msg.copy(text = accumulated) else msg
                      }
                  )
                }
              },
            )
          val safeText =
            finalText.ifBlank { "Maaf, tidak ada respons teks yang diterima dari model." }
          _uiState.update { s ->
            s.copy(
              aiIsGenerating = false,
              aiMessages =
                s.aiMessages.map { msg ->
                  if (msg.id == assistantMsgId) msg.copy(text = safeText, isStreaming = false)
                  else msg
                },
            )
          }
        } catch (e: TimeoutCancellationException) {
          Log.w("DroidXamppVM", "AI chat request timed out", e)
          val errText = "Waktu permintaan AI habis. Periksa koneksi internet dan coba lagi."
          _uiState.update { s ->
            s.copy(
              aiIsGenerating = false,
              aiError = errText,
              aiMessages =
                s.aiMessages.map { msg ->
                  if (msg.id == assistantMsgId) {
                    msg.copy(text = errText, isStreaming = false, isError = true)
                  } else {
                    msg
                  }
                },
            )
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.e("DroidXamppVM", "AI chat request failed", e)
          val rawDetail = e.localizedMessage?.trim().orEmpty()
          val lower = rawDetail.lowercase()
          val errText =
            when {
              "free tier is not available" in lower || "aistudio.google.com/billing" in lower ->
                "Tier gratis Gemini API tidak tersedia untuk proyek Firebase ini. Aktifkan penagihan (billing) di https://aistudio.google.com/billing atau gunakan akun/proyek yang mendukung free tier.\n\nDetail: $rawDetail"
              "app check" in lower || "403" in lower ->
                "Verifikasi App Check / otorisasi ditolak (403). Pastikan debug token atau konfigurasi Firebase App Check aktif.\n\nDetail: $rawDetail"
              rawDetail.isNotBlank() ->
                "Gagal menghubungi Asisten AI: ${rawDetail.take(500)}"
              else ->
                "Gagal menghubungi Asisten AI. Pastikan koneksi internet aktif."
            }
          _uiState.update { s ->
            s.copy(
              aiIsGenerating = false,
              aiError = errText,
              aiMessages =
                s.aiMessages.map { msg ->
                  if (msg.id == assistantMsgId) {
                    msg.copy(text = errText, isStreaming = false, isError = true)
                  } else {
                    msg
                  }
                },
            )
          }
        }
      }
  }

  private fun buildAiPromptWithContext(prompt: String, state: DroidXamppUiState): String {
    val activePath = state.activeEditorTab
    val editorSnippet =
      if (activePath != null) {
        val raw = state.unsavedBuffers[activePath] ?: state.fs[activePath]?.content.orEmpty()
        val trimmed = if (raw.length > 4000) raw.take(4000) + "\n... [terpotong]" else raw
        "File Editor Aktif ($activePath):\n```\n$trimmed\n```"
      } else {
        "Tidak ada file yang sedang terbuka di Editor."
      }

    val servicesSummary =
      state.services.values.joinToString(", ") { svc ->
        "${svc.id}:${if (svc.running) "AKTIF(${svc.port})" else "MATI"}"
      }

    val dbSummary =
      if (state.databases.isEmpty()) {
        "Belum ada database."
      } else {
        state.databases.entries.joinToString("\n") { (dbName, tables) ->
          val tblInfo =
            tables.entries.joinToString(", ") { (tName, tbl) ->
              "$tName(${tbl.columns.joinToString(",")})"
            }
          "- $dbName: $tblInfo"
        }
      }

    val recentLogs =
      state.logs.takeLast(5).joinToString("\n") { "[${it.level.name}/${it.service}] ${it.message}" }

    return """
      [KONTEKS WORKSPACE DROIDXAMPP]
      Layanan: $servicesSummary
      Direktori Terminal: ${state.terminalCwd}
      Database Aktif: ${state.activeDb}
      Skema Database:
      $dbSummary
      $editorSnippet
      Log Terbaru:
      ${recentLogs.ifBlank { "(kosong)" }}
      [/KONTEKS]

      Pertanyaan / Permintaan Pengguna:
      $prompt
    """.trimIndent()
  }

  fun applyAiCodeToActiveEditor(code: String, langHint: String) {
    val activePath = _uiState.value.activeEditorTab
    if (activePath == null) {
      createNewFileFromAiCode(code, langHint)
      return
    }
    updateEditorText(code, cursorOffset = 0)
    _uiState.update { it.copy(aiAssistantVisible = false, activeTab = AppTab.EDITOR) }
    emitToast("Kode diterapkan ke ${activePath.substringAfterLast('/')}.")
  }

  fun createNewFileFromAiCode(code: String, langHint: String) {
    val ext =
      when (langHint.lowercase()) {
        "php" -> "php"
        "html", "htm" -> "html"
        "css" -> "css"
        "js", "javascript" -> "js"
        "sql", "mysql" -> "sql"
        "json" -> "json"
        "sh", "bash" -> "sh"
        else -> "php"
      }
    val fileName = "ai_${System.currentTimeMillis() % 100000}.$ext"
    val fullPath = joinPath("/htdocs", fileName)
    val bytesLen = code.toByteArray(Charsets.UTF_8).size.toLong()
    val node =
      FsNode(
        path = fullPath,
        isDir = false,
        perm = "0644",
        mtimeMillis = System.currentTimeMillis(),
        content = code,
        sizeBytes = bytesLen,
      )
    _uiState.update { state ->
      val nextTabs = if (fullPath in state.openTabs) state.openTabs else state.openTabs + fullPath
      state.copy(
        fs = state.fs + (fullPath to node),
        openTabs = nextTabs,
        activeEditorTab = fullPath,
        activeTab = AppTab.EDITOR,
        aiAssistantVisible = false,
      )
    }
    viewModelScope.launch(Dispatchers.IO) { repository.writeFileOnDisk(fullPath, code) }
    autoMirrorNodeIfEnabled(node)
    persistMeta()
    emitToast("File baru $fullPath dibuat & dibuka di Editor.")
  }

  fun runAiSqlInConsole(sql: String) {
    _uiState.update {
      it.copy(
        sqlQueryText = sql,
        dbSqlTabSelected = true,
        activeTab = AppTab.DB,
        aiAssistantVisible = false,
      )
    }
    runSqlQuery()
    emitToast("Menjalankan SQL di Konsol Database.")
  }

  fun runAiCommandInTerminal(command: String) {
    val cleanCmd =
      command
        .lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .joinToString(" && ")
    if (cleanCmd.isBlank()) return
    _uiState.update {
      it.copy(
        activeTab = AppTab.TERMINAL,
        aiAssistantVisible = false,
      )
    }
    runTerminalCommand(cleanCmd)
  }

  fun joinPath(dir: String, name: String): String {
    val clean = name.trim('/')
    return if (dir == "/") "/$clean" else "$dir/$clean"
  }
}

private fun defaultAiWelcomeMessages(): List<AiChatMessage> =
  listOf(
    AiChatMessage(
      id = 1L,
      isUser = false,
      text =
        "Halo! Saya Asisten AI DroidXAMPP. Tanyakan apa saja tentang HTML/CSS/JS, PHP, MySQL, phpMyAdmin, atau instalasi paket npm/Composer. Kode dan perintah yang saya buat bisa langsung Anda terapkan ke Editor, Konsol SQL, atau Terminal.",
      isStreaming = false,
    )
  )
