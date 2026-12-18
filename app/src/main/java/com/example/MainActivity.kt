package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.model.AppTab
import com.example.ui.screens.AiAssistantScreen
import com.example.ui.screens.CodeEditorScreen
import com.example.ui.screens.DatabaseScreen
import com.example.ui.screens.FileManagerScreen
import com.example.ui.screens.PreviewScreen
import com.example.ui.screens.ServerControlScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.DroidXamppTheme
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    configureAppCheck(this, intent)
    enableEdgeToEdge()
    setContent {
      val vm: DroidXamppViewModel = viewModel()
      val state by vm.uiState.collectAsStateWithLifecycle()
      DroidXamppTheme(darkTheme = state.prefs.darkTheme) {
        DroidXamppApp(vm = vm)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroidXamppApp(vm: DroidXamppViewModel) {
  val state by vm.uiState.collectAsStateWithLifecycle()
  val colors = DroidXamppColors.current
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  var showAboutDialog by remember { mutableStateOf(false) }
  val density = LocalDensity.current
  val isImeOpen =
    WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)

  val lifecycleOwner = LocalLifecycleOwner.current
  DisposableEffect(lifecycleOwner) {
    val observer =
      LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME) {
          vm.onAppResumed()
        }
      }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  LaunchedEffect(Unit) {
    vm.toastEvents.collect { msg ->
      snackbarHostState.currentSnackbarData?.dismiss()
      snackbarHostState.showSnackbar(msg)
    }
  }

  BackHandler(enabled = state.activeTab != AppTab.SERVER) {
    vm.selectTab(AppTab.SERVER)
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val isWideScreen = maxWidth >= 840.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      snackbarHost = { SnackbarHost(snackbarHostState) },
      topBar = {
        Column {
          TopAppBar(
            colors =
              TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
              ),
            navigationIcon = {
              if (isWideScreen) {
                IconButton(onClick = vm::toggleRailCollapsed) {
                  Icon(Icons.Rounded.Menu, contentDescription = "Ciutkan atau perluas menu")
                }
              }
            },
            title = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Box(
                  modifier =
                    Modifier
                      .size(32.dp)
                      .clip(RoundedCornerShape(10.dp))
                      .background(
                        Brush.linearGradient(
                          listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
                        )
                      ),
                  contentAlignment = Alignment.Center,
                ) {
                  Text(
                    text = "X",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                  )
                }
                Text(
                  text = "DroidXAMPP",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Box(
                  modifier =
                    Modifier
                      .clip(RoundedCornerShape(999.dp))
                      .background(if (state.isApacheRunning) colors.successBg else colors.surface3)
                      .border(
                        0.5.dp,
                        (if (state.isApacheRunning) colors.success else colors.border).copy(alpha = 0.45f),
                        RoundedCornerShape(999.dp),
                      )
                      .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                  Text(
                    text = if (state.isApacheRunning) "Server Aktif" else "Offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.isApacheRunning) colors.success else colors.textMuted,
                    fontWeight = FontWeight.Bold,
                  )
                }
              }
            },
            actions = {
              if (isWideScreen) {
                Row(
                  modifier =
                    Modifier
                      .minimumInteractiveComponentSize()
                      .clip(RoundedCornerShape(999.dp))
                      .background(colors.surface2)
                      .border(1.dp, colors.border, RoundedCornerShape(999.dp))
                      .clickable { vm.selectTab(AppTab.PREVIEW) }
                      .padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Box(
                    modifier =
                      Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (state.isApacheRunning) colors.success else colors.textSoft)
                  )
                  Text(
                    text = "http://127.0.0.1:${state.apachePort}/",
                    fontFamily = JetBrainsMono,
                    fontSize = 12.sp,
                  )
                }
                Spacer(Modifier.width(4.dp))
              }
              IconButton(
                onClick = { vm.openAiAssistant() },
                modifier = Modifier.testTag("open_ai_assistant_button"),
              ) {
                Icon(
                  imageVector = Icons.Rounded.AutoAwesome,
                  contentDescription = "Buka Asisten AI DroidXAMPP",
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
              IconButton(
                onClick = vm::toggleTheme,
                modifier = Modifier.testTag("theme_toggle_button"),
              ) {
                Icon(
                  imageVector =
                    if (state.prefs.darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                  contentDescription = "Ganti Tema Terang atau Gelap",
                )
              }
              IconButton(
                onClick = { showAboutDialog = true },
                modifier = Modifier.testTag("about_settings_button"),
              ) {
                Icon(Icons.Rounded.Settings, contentDescription = "Pengaturan dan Tentang")
              }
            },
          )
          HorizontalDivider(color = colors.border)
        }
      },
      bottomBar = {
        if (!isWideScreen && !isImeOpen) {
          NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            windowInsets = WindowInsets.navigationBars,
          ) {
            AppTab.entries.forEach { tab ->
              NavigationBarItem(
                selected = state.activeTab == tab,
                onClick = { vm.selectTab(tab) },
                icon = {
                  Icon(imageVector = tabIcon(tab), contentDescription = tab.label)
                },
                label = {
                  Text(
                    text = tab.label,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)) {
        if (isWideScreen) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxHeight().border(0.5.dp, colors.border),
          ) {
            Spacer(Modifier.padding(top = 6.dp))
            AppTab.entries.forEach { tab ->
              NavigationRailItem(
                selected = state.activeTab == tab,
                onClick = { vm.selectTab(tab) },
                icon = { Icon(imageVector = tabIcon(tab), contentDescription = tab.label) },
                label = if (!state.prefs.railCollapsed) {
                  { Text(tab.label) }
                } else null,
                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
          when (state.activeTab) {
            AppTab.SERVER ->
              ServerControlScreen(
                state = state,
                onStartAll = vm::startAllServices,
                onStopAll = vm::stopAllServices,
                onToggleService = vm::toggleService,
                onRestartService = vm::restartService,
                onUpdatePorts = vm::updatePorts,
                onOpenFileInEditor = vm::openFileInEditor,
                onOpenPreview = { vm.selectTab(AppTab.PREVIEW) },
                onOpenPhpMyAdmin = vm::openPhpMyAdmin,
                onOpenAiAssistant = { vm.openAiAssistant() },
                onSetLogFilter = vm::setLogFilter,
                onSetLogSearch = vm::setLogSearch,
                onClearLogs = vm::clearLogs,
                onShowToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
              )
            AppTab.FILES ->
              FileManagerScreen(
                state = state,
                onGoToDir = vm::goToDir,
                onOpenNode = { node ->
                  if (node.isDir) vm.goToDir(node.path) else vm.openFileInEditor(node.path)
                },
                onToggleTree = vm::toggleTreeDrawer,
                onSearchChange = vm::setFmSearch,
                onSearchContentChange = vm::setFmSearchContent,
                onSortChange = vm::setFmSort,
                onToggleSelect = vm::toggleSelectPath,
                onToggleSelectAll = vm::toggleSelectAllInCurrentDir,
                onCreateFile = vm::createNewFile,
                onCreateFolder = vm::createNewFolder,
                onRename = vm::renamePath,
                onUpdatePerm = vm::updatePermissions,
                onDeletePaths = vm::deletePaths,
                onClip = vm::copyOrCutToClipboard,
                onClearClipboard = vm::clearClipboard,
                onPasteClipboard = vm::pasteClipboard,
                onImportDeviceFiles = vm::importDeviceFiles,
                onUploadAndExtractZip = vm::uploadAndExtractZip,
                onExtractWorkspaceZip = vm::extractWorkspaceZipFile,
                onExportZip = vm::exportZipToUri,
                onExportSingleFile = vm::exportSingleFileToUri,
                onExportJsonBackup = vm::exportJsonBackup,
                onImportJsonBackup = vm::importJsonBackup,
                onConnectDeviceFolder = vm::connectDeviceFolder,
                onDisconnectDeviceFolder = vm::disconnectDeviceFolder,
                onToggleAutoSyncDeviceFolder = vm::toggleAutoSyncDeviceFolder,
                onSyncNowDeviceFolder = { vm.syncAllToDeviceFolder(silent = false) },
              )
            AppTab.EDITOR ->
              CodeEditorScreen(
                state = state,
                onSelectTab = vm::selectEditorTab,
                onCloseTab = vm::closeEditorTab,
                onTextChange = vm::updateEditorText,
                onCursorChange = vm::updateEditorCursor,
                onSave = vm::saveActiveEditorFile,
                onUndo = vm::undoEditor,
                onRedo = vm::redoEditor,
                onToggleFindBar = vm::toggleFindBar,
                onFindQueryChange = vm::setFindQuery,
                onReplaceQueryChange = vm::setReplaceQuery,
                onReplaceFirst = vm::replaceFirstInEditor,
                onReplaceAll = vm::replaceAllInEditor,
                onToggleWrap = vm::toggleWordWrap,
                onChangeFontSize = vm::changeEditorFontSize,
                onInsertSnippet = vm::insertSnippet,
                onFormatJson = vm::formatActiveJson,
                onRunPreview = vm::saveAndPreviewActiveFile,
                onOpenStarterFile = { vm.openFileInEditor("/htdocs/index.html") },
                onAskAiAboutCode = { path ->
                  vm.openAiAssistant("Tolong periksa, jelaskan, atau perbaiki kode pada file $path.")
                },
              )
            AppTab.PREVIEW ->
              PreviewScreen(
                state = state,
                onUrlChange = vm::setPreviewUrl,
                onReload = vm::reloadPreview,
                onViewportChange = vm::setPreviewViewport,
                onStartApache = vm::startApacheAndReloadPreview,
                onOpenPhpMyAdmin = vm::openPhpMyAdmin,
              )
            AppTab.DB ->
              DatabaseScreen(
                state = state,
                onStartMysql = { vm.toggleService("mysql", true) },
                onOpenPhpMyAdmin = vm::openPhpMyAdmin,
                onSelectDb = vm::selectDatabase,
                onSelectTable = vm::selectTable,
                onSetSqlTab = vm::setDbSqlTab,
                onCreateDb = vm::createDatabase,
                onDropDb = vm::dropActiveDatabase,
                onCreateTable = vm::createTable,
                onDropTable = vm::dropActiveTable,
                onTruncateTable = vm::truncateActiveTable,
                onAddRow = vm::addRowToActiveTable,
                onUpdateRow = vm::updateRowInActiveTable,
                onDeleteRow = vm::deleteRowFromActiveTable,
                onImportSql = vm::importSqlFileFromUri,
                onExportSql = vm::exportActiveDbSqlToUri,
                onSqlChange = vm::setSqlQuery,
                onRunSql = vm::runSqlQuery,
              )
            AppTab.TERMINAL ->
              TerminalScreen(
                state = state,
                onInputChange = vm::setTerminalInput,
                onRunCommand = vm::runTerminalCommand,
                onClear = vm::clearTerminal,
                onCancel = vm::cancelTerminalCommand,
                onShowToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
              )
          }
        }
      }
    }

    if (state.aiAssistantVisible) {
      AiAssistantScreen(
        state = state,
        onClose = vm::closeAiAssistant,
        onSelectProvider = vm::selectAiProvider,
        onLocalBaseUrlChange = vm::setActiveLocalBaseUrl,
        onLocalModelChange = vm::setActiveLocalModel,
        onToggleLocalConfigExpanded = vm::toggleAiLocalConfigExpanded,
        onProbeLocalServer = vm::probeLocalAiServer,
        onInputChange = vm::setAiInput,
        onSend = vm::sendAiMessage,
        onCancelGeneration = vm::cancelAiGeneration,
        onClearChat = vm::clearAiChat,
        onToggleContext = vm::toggleAiIncludeContext,
        onDismissError = vm::dismissAiError,
        onApplyToEditor = vm::applyAiCodeToActiveEditor,
        onCreateNewFile = vm::createNewFileFromAiCode,
        onRunSql = vm::runAiSqlInConsole,
        onRunTerminal = vm::runAiCommandInTerminal,
        onShowToast = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
      )
    }
  }

  if (showAboutDialog) {
    AlertDialog(
      onDismissRequest = { showAboutDialog = false },
      title = { Text("Tentang & Pengaturan DroidXAMPP") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "DroidXAMPP adalah aplikasi Web IDE & simulator panel kontrol XAMPP bergaya Material 3 yang bekerja penuh secara offline.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )
          Surface(
            color = colors.infoBg,
            shape = RoundedCornerShape(10.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.info.copy(alpha = 0.35f)),
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "Arsitektur Mesin Lokal",
                style = MaterialTheme.typography.labelMedium,
                color = colors.info,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "Server HTTP/1.1 berjalan nyata di socket 127.0.0.1 (dapat dibuka di browser eksternal), file disimpan langsung di disk, dan database memakai SQLite3 native. PHP menggunakan interpreter bawaan Kotlin (variabel, \$_GET, echo, date, phpinfo, mysqli).",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
              )
            }
          }
        }
      },
      confirmButton = {
        Button(onClick = { showAboutDialog = false }) { Text("Tutup") }
      },
      dismissButton = {
        Button(
          onClick = {
            vm.resetAllData()
            showAboutDialog = false
          },
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.dangerBg,
              contentColor = colors.danger,
            ),
        ) {
          Text("Reset Data Awal")
        }
      },
    )
  }
}

private fun tabIcon(tab: AppTab): ImageVector =
  when (tab) {
    AppTab.SERVER -> Icons.Rounded.Dns
    AppTab.FILES -> Icons.Rounded.Folder
    AppTab.EDITOR -> Icons.Rounded.Code
    AppTab.PREVIEW -> Icons.Rounded.Public
    AppTab.DB -> Icons.Rounded.Storage
    AppTab.TERMINAL -> Icons.Rounded.Terminal
  }
