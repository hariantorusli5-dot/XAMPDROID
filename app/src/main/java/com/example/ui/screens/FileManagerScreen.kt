package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ClipboardMode
import com.example.model.FileTemplate
import com.example.model.FsNode
import com.example.model.SortMode
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDateShort
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@Composable
fun FileManagerScreen(
  state: DroidXamppUiState,
  onGoToDir: (String) -> Unit,
  onOpenNode: (FsNode) -> Unit,
  onToggleTree: () -> Unit,
  onSearchChange: (String) -> Unit,
  onSearchContentChange: (Boolean) -> Unit,
  onSortChange: (SortMode) -> Unit,
  onToggleSelect: (String) -> Unit,
  onToggleSelectAll: (List<String>) -> Unit,
  onCreateFile: (String, FileTemplate) -> Unit,
  onCreateFolder: (String) -> Unit,
  onRename: (String, String) -> Unit,
  onUpdatePerm: (String, String) -> Unit,
  onDeletePaths: (Collection<String>) -> Unit,
  onClip: (ClipboardMode, List<String>) -> Unit,
  onClearClipboard: () -> Unit,
  onPasteClipboard: () -> Unit,
  onImportDeviceFiles: (List<Uri>) -> Unit,
  onUploadAndExtractZip: (Uri) -> Unit,
  onExtractWorkspaceZip: (String) -> Unit,
  onExportZip: (Uri) -> Unit,
  onExportSingleFile: (String, Uri) -> Unit,
  onExportJsonBackup: (Uri) -> Unit,
  onImportJsonBackup: (Uri) -> Unit,
  onConnectDeviceFolder: (Uri) -> Unit,
  onDisconnectDeviceFolder: () -> Unit,
  onToggleAutoSyncDeviceFolder: () -> Unit,
  onSyncNowDeviceFolder: () -> Unit,
) {
  val colors = DroidXamppColors.current

  var showNewFileDialog by remember { mutableStateOf(false) }
  var showNewFolderDialog by remember { mutableStateOf(false) }
  var showDeviceFolderDialog by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<FsNode?>(null) }
  var propsTarget by remember { mutableStateOf<FsNode?>(null) }
  var deleteTarget by remember { mutableStateOf<List<String>?>(null) }
  var pendingDownloadPath by remember { mutableStateOf<String?>(null) }
  var sortMenuExpanded by remember { mutableStateOf(false) }

  val uploadLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) onImportDeviceFiles(uris)
    }
  val uploadExtractZipLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onUploadAndExtractZip(uri)
    }
  val deviceFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) onConnectDeviceFolder(uri)
    }
  val zipLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
      if (uri != null) onExportZip(uri)
    }
  val backupJsonLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
      if (uri != null) onExportJsonBackup(uri)
    }
  val importJsonLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportJsonBackup(uri)
    }
  val singleExportLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
      val p = pendingDownloadPath
      if (uri != null && p != null) onExportSingleFile(p, uri)
      pendingDownloadPath = null
    }

  val visibleItems =
    remember(state.fs, state.currentDir, state.fmSearchQuery, state.fmSearchInContent, state.fmSortMode) {
      val q = state.fmSearchQuery.trim().lowercase()
      val base =
        if (q.isNotEmpty()) {
          state.fs.values.filter { node ->
            node.name.lowercase().contains(q) ||
              (state.fmSearchInContent && !node.isDir && node.content.lowercase().contains(q))
          }
        } else {
          val dir = state.currentDir
          val prefix = if (dir == "/") "/" else "$dir/"
          state.fs.values.filter { node ->
            if (node.path == dir) false
            else if (dir == "/") node.path.trimStart('/').count { it == '/' } == 0
            else node.path.startsWith(prefix) && !node.path.removePrefix(prefix).contains('/')
          }
        }
      base.sortedWith(
        compareBy<FsNode> { !it.isDir }
          .thenComparator { a, b ->
            when (state.fmSortMode) {
              SortMode.NAME -> a.name.compareTo(b.name, ignoreCase = true)
              SortMode.TYPE -> a.extension.compareTo(b.extension)
              SortMode.SIZE -> b.sizeBytes.compareTo(a.sizeBytes)
              SortMode.MTIME -> b.mtimeMillis.compareTo(a.mtimeMillis)
            }
          }
      )
    }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val isWide = maxWidth >= 820.dp
    Row(modifier = Modifier.fillMaxSize()) {
      // Folder Tree Sidebar
      if (isWide || state.fmShowTree) {
        FolderTreePane(
          fs = state.fs,
          currentDir = state.currentDir,
          onSelectDir = onGoToDir,
          modifier = Modifier.width(if (isWide) 220.dp else 185.dp).fillMaxHeight(),
        )
      }

      Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
        // Toolbar
        Surface(color = MaterialTheme.colorScheme.surface) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            // Breadcrumb & tree toggle
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (!isWide) {
                OutlinedButton(
                  onClick = onToggleTree,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Icon(Icons.Rounded.AccountTree, contentDescription = "Pohon Folder", modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Pohon", style = MaterialTheme.typography.labelMedium)
                }
              }
              BreadcrumbRow(
                currentDir = state.currentDir,
                onGoToDir = onGoToDir,
                modifier = Modifier.weight(1f),
              )
            }

            // Search & Sort row
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedTextField(
                value = state.fmSearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Cari file...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                  Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onSearchContentChange(!state.fmSearchInContent) }
                    .padding(end = 6.dp),
              ) {
                Checkbox(
                  checked = state.fmSearchInContent,
                  onCheckedChange = onSearchContentChange,
                )
                Text("Isi", style = MaterialTheme.typography.bodySmall)
              }
              Box {
                OutlinedButton(
                  onClick = { sortMenuExpanded = true },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                  shape = RoundedCornerShape(10.dp),
                ) {
                  Icon(Icons.Rounded.Sort, contentDescription = "Urutkan", modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text(state.fmSortMode.label, style = MaterialTheme.typography.labelMedium)
                }
                DropdownMenu(
                  expanded = sortMenuExpanded,
                  onDismissRequest = { sortMenuExpanded = false },
                ) {
                  SortMode.entries.forEach { mode ->
                    DropdownMenuItem(
                      text = { Text(mode.label) },
                      onClick = {
                        onSortChange(mode)
                        sortMenuExpanded = false
                      },
                    )
                  }
                }
              }
            }

            // Action Buttons row
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Button(
                onClick = { showNewFileDialog = true },
                modifier = Modifier.testTag("new_file_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("+ File", style = MaterialTheme.typography.labelMedium)
              }
              FilledTonalButton(
                onClick = { showNewFolderDialog = true },
                modifier = Modifier.testTag("new_folder_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("+ Folder", style = MaterialTheme.typography.labelMedium)
              }
              OutlinedButton(
                onClick = { uploadLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.testTag("upload_files_button"),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Upload", style = MaterialTheme.typography.labelMedium)
              }
              FilledTonalButton(
                onClick = {
                  uploadExtractZipLauncher.launch(
                    arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                  )
                },
                modifier = Modifier.testTag("upload_extract_zip_button"),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Upload & Ekstrak ZIP", style = MaterialTheme.typography.labelMedium)
              }
              FilledTonalButton(
                onClick = {
                  if (state.prefs.deviceTreeUri == null || !state.hasDeviceFolderPermission) {
                    deviceFolderLauncher.launch(null)
                  } else {
                    showDeviceFolderDialog = true
                  }
                },
                modifier = Modifier.testTag("device_folder_button"),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(
                  imageVector =
                    if (state.prefs.deviceTreeUri == null || !state.hasDeviceFolderPermission) Icons.Rounded.LockOpen
                    else Icons.Rounded.FolderCopy,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                  text =
                    when {
                      state.prefs.deviceTreeUri == null -> "Izin Folder Perangkat"
                      !state.hasDeviceFolderPermission -> "Beri Izin Ulang"
                      else -> "Folder: ${state.prefs.deviceFolderName ?: "Terhubung"}"
                    },
                  style = MaterialTheme.typography.labelMedium,
                )
              }
              OutlinedButton(
                onClick = { zipLauncher.launch("droidxampp-proyek.zip") },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Ekspor .ZIP", style = MaterialTheme.typography.labelMedium)
              }
              OutlinedButton(
                onClick = { backupJsonLauncher.launch("droidxampp-backup.json") },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Text("Backup JSON", style = MaterialTheme.typography.labelMedium)
              }
              OutlinedButton(
                onClick = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Text("Impor JSON", style = MaterialTheme.typography.labelMedium)
              }
              if (state.fmSelectedPaths.isNotEmpty()) {
                OutlinedButton(
                  onClick = {
                    onClip(ClipboardMode.COPY, state.fmSelectedPaths.toList())
                  },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text("Salin (${state.fmSelectedPaths.size})", style = MaterialTheme.typography.labelMedium)
                }
                Button(
                  onClick = { deleteTarget = state.fmSelectedPaths.toList() },
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = colors.dangerBg,
                      contentColor = colors.danger,
                    ),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text("Hapus (${state.fmSelectedPaths.size})", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }
        HorizontalDivider(color = colors.border)

        // Device Folder Two-Way Sync Banner
        if (state.prefs.deviceTreeUri != null) {
          val hasPerm = state.hasDeviceFolderPermission
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .background(if (hasPerm) colors.successBg else colors.warningBg)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              modifier = Modifier.weight(1f),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(
                imageVector = if (hasPerm) Icons.Rounded.Sync else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (hasPerm) colors.success else colors.warning,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text =
                  if (hasPerm) {
                    "Sinkron 2-Arah: '${state.prefs.deviceFolderName ?: "Perangkat"}' (baca, tulis & hapus otomatis)"
                  } else {
                    "Izin baca/tulis folder perangkat diperlukan ulang."
                  },
                style = MaterialTheme.typography.labelSmall,
                color = if (hasPerm) colors.success else colors.warning,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              if (hasPerm) {
                OutlinedButton(
                  onClick = onSyncNowDeviceFolder,
                  enabled = !state.isSyncingDeviceFolder,
                  modifier = Modifier.testTag("sync_now_banner_button"),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text(
                    text = if (state.isSyncingDeviceFolder) "Menyinkron..." else "Baca & Sinkron",
                    style = MaterialTheme.typography.labelSmall,
                  )
                }
              } else {
                Button(
                  onClick = { deviceFolderLauncher.launch(null) },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text("Izinkan", style = MaterialTheme.typography.labelSmall)
                }
              }
            }
          }
          HorizontalDivider(color = colors.border)
        }

        // Clipboard Banner
        AnimatedVisibility(visible = state.fmClipboard != null) {
          val clip = state.fmClipboard
          if (clip != null) {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .background(MaterialTheme.colorScheme.primaryContainer)
                  .padding(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text =
                  "${if (clip.mode == ClipboardMode.CUT) "Potong" else "Salin"} ${clip.paths.size} item ke clipboard",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                  onClick = onPasteClipboard,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Tempel", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                  onClick = onClearClipboard,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text("Batal", style = MaterialTheme.typography.labelMedium)
                }
              }
            }
          }
        }

        // Select All Header
        val visiblePaths = visibleItems.map { it.path }
        val allChecked = visiblePaths.isNotEmpty() && visiblePaths.all { it in state.fmSelectedPaths }
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .background(colors.surface2.copy(alpha = 0.55f))
              .padding(horizontal = 10.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Checkbox(
            checked = allChecked,
            onCheckedChange = { onToggleSelectAll(visiblePaths) },
          )
          Text(
            text = "Nama (${visibleItems.size} item)",
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
            modifier = Modifier.weight(1f),
          )
          Text(
            text = "Ukuran • Izin",
            style = MaterialTheme.typography.labelMedium,
            color = colors.textMuted,
          )
        }
        HorizontalDivider(color = colors.border)

        if (visibleItems.isEmpty()) {
          Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(
                Icons.Rounded.Folder,
                contentDescription = null,
                tint = colors.textSoft,
                modifier = Modifier.size(44.dp),
              )
              Text("Folder ini kosong.", color = colors.textSoft, style = MaterialTheme.typography.bodyMedium)
            }
          }
        } else {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
          ) {
            items(visibleItems, key = { it.path }, contentType = { it.isDir }) { node ->
              FileItemRow(
                node = node,
                selected = node.path in state.fmSelectedPaths,
                onToggleSelect = { onToggleSelect(node.path) },
                onClick = { onOpenNode(node) },
                onCopy = { onClip(ClipboardMode.COPY, listOf(node.path)) },
                onCut = { onClip(ClipboardMode.CUT, listOf(node.path)) },
                onRename = { renameTarget = node },
                onProps = { propsTarget = node },
                onDownload = {
                  pendingDownloadPath = node.path
                  singleExportLauncher.launch(node.name)
                },
                onExtractZip = { onExtractWorkspaceZip(node.path) },
                onDelete = { deleteTarget = listOf(node.path) },
              )
              HorizontalDivider(color = colors.border.copy(alpha = 0.6f))
            }
          }
        }
      }
    }
  }

  if (showNewFileDialog) {
    NewFileDialog(
      currentDir = state.currentDir,
      onDismiss = { showNewFileDialog = false },
      onCreate = { name, tpl ->
        onCreateFile(name, tpl)
        showNewFileDialog = false
      },
    )
  }

  if (showNewFolderDialog) {
    NewFolderDialog(
      currentDir = state.currentDir,
      onDismiss = { showNewFolderDialog = false },
      onCreate = { name ->
        onCreateFolder(name)
        showNewFolderDialog = false
      },
    )
  }

  renameTarget?.let { target ->
    RenameDialog(
      node = target,
      onDismiss = { renameTarget = null },
      onConfirm = { newName ->
        onRename(target.path, newName)
        renameTarget = null
      },
    )
  }

  propsTarget?.let { target ->
    PropertiesDialog(
      node = target,
      onDismiss = { propsTarget = null },
      onSavePerm = { newPerm ->
        onUpdatePerm(target.path, newPerm)
        propsTarget = null
      },
    )
  }

  deleteTarget?.let { targets ->
    AlertDialog(
      onDismissRequest = { deleteTarget = null },
      title = { Text("Konfirmasi Hapus") },
      text = {
        val label = if (targets.size == 1) targets.first() else "${targets.size} item terpilih"
        Text("Hapus $label? Tindakan ini tidak dapat dibatalkan.")
      },
      confirmButton = {
        Button(
          onClick = {
            onDeletePaths(targets)
            deleteTarget = null
          },
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.danger,
              contentColor = Color.White,
            ),
        ) {
          Text("Hapus")
        }
      },
      dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Batal") } },
    )
  }

  if (showDeviceFolderDialog) {
    AlertDialog(
      onDismissRequest = { showDeviceFolderDialog = false },
      title = { Text("Folder Perangkat Terhubung") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            text = "Folder aktif: ${state.prefs.deviceFolderName ?: "Folder Perangkat"}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Sinkronisasi 2-arah aktif: membaca folder/file di perangkat, menulis perubahan dari DroidXAMPP, dan menghapus file di aplikasi otomatis jika file dihapus di perangkat.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable { onToggleAutoSyncDeviceFolder() },
          ) {
            Checkbox(
              checked = state.prefs.autoSyncDeviceFolder,
              onCheckedChange = { onToggleAutoSyncDeviceFolder() },
            )
            Text("Sinkron 2-arah otomatis saat buka/edit/hapus", style = MaterialTheme.typography.bodySmall)
          }
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
              onClick = {
                onSyncNowDeviceFolder()
                showDeviceFolderDialog = false
              },
            ) {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Baca & Sinkron Sekarang")
            }
            OutlinedButton(
              onClick = {
                showDeviceFolderDialog = false
                deviceFolderLauncher.launch(null)
              },
            ) {
              Text("Ganti Folder")
            }
          }
        }
      },
      confirmButton = {
        Button(onClick = { showDeviceFolderDialog = false }) { Text("Tutup") }
      },
      dismissButton = {
        TextButton(
          onClick = {
            onDisconnectDeviceFolder()
            showDeviceFolderDialog = false
          },
        ) {
          Text("Putuskan", color = colors.danger)
        }
      },
    )
  }
}

@Composable
private fun FolderTreePane(
  fs: Map<String, FsNode>,
  currentDir: String,
  onSelectDir: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = DroidXamppColors.current
  val dirs = remember(fs) { fs.values.filter { it.isDir }.map { it.path }.sorted() }
  Surface(
    modifier = modifier.border(1.dp, colors.border),
    color = MaterialTheme.colorScheme.surface,
  ) {
    Column(
      modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = "STRUKTUR FOLDER",
        style = MaterialTheme.typography.labelSmall,
        color = colors.textSoft,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
      )
      TreeRow(
        label = "/ (root)",
        depth = 0,
        active = currentDir == "/",
        onClick = { onSelectDir("/") },
      )
      dirs.forEach { d ->
        val depth = d.trim('/').split('/').size
        val name = d.substringAfterLast('/')
        TreeRow(
          label = name,
          depth = depth,
          active = currentDir == d,
          onClick = { onSelectDir(d) },
        )
      }
    }
  }
}

@Composable
private fun TreeRow(
  label: String,
  depth: Int,
  active: Boolean,
  onClick: () -> Unit,
) {
  val colors = DroidXamppColors.current
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(8.dp))
        .background(if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .clickable(onClick = onClick)
        .padding(start = (8 + depth * 12).dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(7.dp),
  ) {
    Icon(
      Icons.Rounded.Folder,
      contentDescription = null,
      tint = colors.warning,
      modifier = Modifier.size(17.dp),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
      color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else colors.textMuted,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun BreadcrumbRow(
  currentDir: String,
  onGoToDir: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = DroidXamppColors.current
  val parts = currentDir.trim('/').split('/').filter { it.isNotEmpty() }
  Row(
    modifier = modifier.horizontalScroll(rememberScrollState()),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    TextButton(
      onClick = { onGoToDir("/") },
      contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
      Text(
        text = "/",
        fontFamily = JetBrainsMono,
        fontWeight = if (parts.isEmpty()) FontWeight.Bold else FontWeight.Normal,
        color = if (parts.isEmpty()) MaterialTheme.colorScheme.primary else colors.textMuted,
      )
    }
    var acc = ""
    parts.forEachIndexed { idx, part ->
      acc += "/$part"
      val target = acc
      Text("/", fontFamily = JetBrainsMono, color = colors.textSoft)
      TextButton(
        onClick = { onGoToDir(target) },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
      ) {
        Text(
          text = part,
          fontFamily = JetBrainsMono,
          fontWeight = if (idx == parts.lastIndex) FontWeight.Bold else FontWeight.Normal,
          color = if (idx == parts.lastIndex) MaterialTheme.colorScheme.primary else colors.textMuted,
        )
      }
    }
  }
}

@Composable
private fun FileItemRow(
  node: FsNode,
  selected: Boolean,
  onToggleSelect: () -> Unit,
  onClick: () -> Unit,
  onCopy: () -> Unit,
  onCut: () -> Unit,
  onRename: () -> Unit,
  onProps: () -> Unit,
  onDownload: () -> Unit,
  onExtractZip: () -> Unit,
  onDelete: () -> Unit,
) {
  val colors = DroidXamppColors.current
  var menuOpen by remember { mutableStateOf(false) }

  val iconTint =
    if (node.isDir) colors.warning
    else {
      when (node.extension) {
        "html", "htm" -> colors.tokTag
        "css" -> MaterialTheme.colorScheme.primary
        "js" -> colors.tokAttr
        "php" -> colors.tokKeyword
        "json" -> colors.success
        "sql" -> colors.info
        else -> colors.textMuted
      }
    }

  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clickable(onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
    Icon(
      imageVector = if (node.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
      contentDescription = if (node.isDir) "Folder" else "File",
      tint = iconTint,
      modifier = Modifier.size(22.dp),
    )
    Spacer(Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = node.name,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      val meta =
        if (node.isDir) "${node.perm} • ${formatDateShort(node.mtimeMillis)}"
        else "${formatBytes(node.sizeBytes)} • ${node.perm} • ${formatDateShort(node.mtimeMillis)}"
      Text(
        text = meta,
        fontFamily = JetBrainsMono,
        fontSize = 11.sp,
        color = colors.textMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    Box {
      IconButton(onClick = { menuOpen = true }) {
        Icon(Icons.Rounded.MoreVert, contentDescription = "Opsi ${node.name}", tint = colors.textMuted)
      }
      DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
        DropdownMenuItem(
          text = { Text("Salin") },
          leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
          onClick = { menuOpen = false; onCopy() },
        )
        DropdownMenuItem(
          text = { Text("Potong") },
          leadingIcon = { Icon(Icons.Rounded.ContentCut, contentDescription = null) },
          onClick = { menuOpen = false; onCut() },
        )
        DropdownMenuItem(
          text = { Text("Ubah Nama") },
          leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
          onClick = { menuOpen = false; onRename() },
        )
        DropdownMenuItem(
          text = { Text("Properti (chmod)") },
          leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
          onClick = { menuOpen = false; onProps() },
        )
        if (!node.isDir && node.extension == "zip") {
          DropdownMenuItem(
            text = { Text("Ekstrak .ZIP di Sini") },
            leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null) },
            onClick = { menuOpen = false; onExtractZip() },
          )
        }
        if (!node.isDir) {
          DropdownMenuItem(
            text = { Text("Unduh / Simpan") },
            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
            onClick = { menuOpen = false; onDownload() },
          )
        }
        DropdownMenuItem(
          text = { Text("Hapus", color = colors.danger) },
          leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = colors.danger) },
          onClick = { menuOpen = false; onDelete() },
        )
      }
    }
  }
}

@Composable
private fun NewFileDialog(
  currentDir: String,
  onDismiss: () -> Unit,
  onCreate: (String, FileTemplate) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var selectedTpl by remember { mutableStateOf(FileTemplate.HTML) }
  var tplMenu by remember { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("File Baru") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Folder: $currentDir", fontFamily = JetBrainsMono, fontSize = 12.sp)
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama File (misal: kontak.html)") },
          singleLine = true,
        )
        Box {
          OutlinedButton(onClick = { tplMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Template: ${selectedTpl.label}")
          }
          DropdownMenu(expanded = tplMenu, onDismissRequest = { tplMenu = false }) {
            FileTemplate.entries.forEach { tpl ->
              DropdownMenuItem(
                text = { Text(tpl.label) },
                onClick = {
                  selectedTpl = tpl
                  tplMenu = false
                },
              )
            }
          }
        }
      }
    },
    confirmButton = {
      Button(onClick = { onCreate(name, selectedTpl) }) { Text("Buat File") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
  )
}

@Composable
private fun NewFolderDialog(
  currentDir: String,
  onDismiss: () -> Unit,
  onCreate: (String) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Folder Baru") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Induk: $currentDir", fontFamily = JetBrainsMono, fontSize = 12.sp)
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("Nama Folder (misal: assets)") },
          singleLine = true,
        )
      }
    },
    confirmButton = { Button(onClick = { onCreate(name) }) { Text("Buat Folder") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
  )
}

@Composable
private fun RenameDialog(
  node: FsNode,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var name by remember { mutableStateOf(node.name) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Ubah Nama") },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Nama Baru") },
        singleLine = true,
      )
    },
    confirmButton = { Button(onClick = { onConfirm(name) }) { Text("Simpan") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
  )
}

@Composable
private fun PropertiesDialog(
  node: FsNode,
  onDismiss: () -> Unit,
  onSavePerm: (String) -> Unit,
) {
  var perm by remember { mutableStateOf(node.perm) }
  var menuOpen by remember { mutableStateOf(false) }
  val lines = if (node.isDir) "-" else node.content.lines().size.toString()
  val size = if (node.isDir) "-" else formatBytes(node.content.toByteArray().size.toLong())

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Properti File / Folder") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Path: ${node.path}", fontFamily = JetBrainsMono, fontSize = 12.sp)
        Text("Ukuran: $size • $lines baris", style = MaterialTheme.typography.bodySmall)
        Text("Diubah: ${formatDateShort(node.mtimeMillis)}", style = MaterialTheme.typography.bodySmall)
        Box {
          OutlinedButton(onClick = { menuOpen = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Izin Unix (chmod): $perm")
          }
          DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            listOf("0644", "0755", "0777").forEach { p ->
              DropdownMenuItem(
                text = { Text(p) },
                onClick = { perm = p; menuOpen = false },
              )
            }
          }
        }
      }
    },
    confirmButton = { Button(onClick = { onSavePerm(perm) }) { Text("Simpan Izin") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } },
  )
}
