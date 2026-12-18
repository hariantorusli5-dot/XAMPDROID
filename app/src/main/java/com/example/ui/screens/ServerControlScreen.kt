package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LogLevel
import com.example.model.ServiceStatus
import com.example.ui.components.IdeCard
import com.example.ui.components.LevelBadge
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerControlScreen(
  state: DroidXamppUiState,
  onStartAll: () -> Unit,
  onStopAll: () -> Unit,
  onToggleService: (String, Boolean) -> Unit,
  onRestartService: (String) -> Unit,
  onUpdatePorts: (Int, Int, Int) -> Unit,
  onOpenFileInEditor: (String) -> Unit,
  onOpenPreview: () -> Unit,
  onOpenPhpMyAdmin: () -> Unit,
  onOpenAiAssistant: () -> Unit,
  onOpenPermissionsDialog: () -> Unit,
  onSetLogFilter: (LogLevel?) -> Unit,
  onSetLogSearch: (String) -> Unit,
  onClearLogs: () -> Unit,
  onShowToast: (String) -> Unit,
) {
  val colors = DroidXamppColors.current
  val clipboard = LocalClipboardManager.current
  var showPortDialog by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Hero Control Header Card
    IdeCard {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Panel Kontrol Server",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
        )
        Text(
          text = "Kelola layanan HTTP Web Server, MySQL Engine, phpMyAdmin, PHP Engine, dan transfer lokal di perangkat Anda.",
          style = MaterialTheme.typography.bodySmall,
          color = colors.textMuted,
        )
      }
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Button(
          onClick = onStartAll,
          modifier = Modifier.testTag("start_all_button"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.successBg,
              contentColor = colors.success,
            ),
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Mulai Semua")
        }
        Button(
          onClick = onStopAll,
          modifier = Modifier.testTag("stop_all_button"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.dangerBg,
              contentColor = colors.danger,
            ),
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Hentikan Semua")
        }
        OutlinedButton(
          onClick = { showPortDialog = true },
          modifier = Modifier.testTag("port_settings_button"),
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Atur Port")
        }
        FilledTonalButton(
          onClick = onOpenPermissionsDialog,
          modifier = Modifier.testTag("server_permissions_button"),
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Izin & Akses")
        }
      }
    }

    // 4 Services Responsive Grid
    val orderedServices = listOf("apache", "mysql", "php", "ftp").mapNotNull { state.services[it] }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val cols =
        when {
          maxWidth >= 960.dp -> 4
          maxWidth >= 560.dp -> 2
          else -> 1
        }
      val rows = orderedServices.chunked(cols)
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { rowItems ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            rowItems.forEach { svc ->
              ServiceCard(
                service = svc,
                modifier = Modifier.weight(1f),
                onToggle = { start -> onToggleService(svc.id, start) },
                onRestart = { onRestartService(svc.id) },
              )
            }
            repeat(cols - rowItems.size) { Spacer(modifier = Modifier.weight(1f)) }
          }
        }
      }
    }

    // Config Shortcuts & Storage Row
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
      val isWide = maxWidth >= 680.dp
      if (isWide) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ConfigShortcutsCard(
            modifier = Modifier.weight(1f),
            onOpenFileInEditor = onOpenFileInEditor,
            onOpenPreview = onOpenPreview,
            onOpenPhpMyAdmin = onOpenPhpMyAdmin,
            onOpenAiAssistant = onOpenAiAssistant,
          )
          StorageInfoCard(
            modifier = Modifier.weight(1f),
            usedBytes = state.totalStorageBytes,
            fileCount = state.fileCount,
            dirCount = state.dirCount,
          )
        }
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          ConfigShortcutsCard(
            onOpenFileInEditor = onOpenFileInEditor,
            onOpenPreview = onOpenPreview,
            onOpenPhpMyAdmin = onOpenPhpMyAdmin,
            onOpenAiAssistant = onOpenAiAssistant,
          )
          StorageInfoCard(
            usedBytes = state.totalStorageBytes,
            fileCount = state.fileCount,
            dirCount = state.dirCount,
          )
        }
      }
    }

    // Live Server Logs Card
    IdeCard {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Log Server Langsung",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedButton(
            onClick = {
              val text =
                state.logs.joinToString("\n") {
                  "[${it.ts}] [${it.level.name}] [${it.service}] ${it.message}"
                }
              clipboard.setText(AnnotatedString(text))
              onShowToast("Log disalin ke clipboard.")
            },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Log", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Salin", style = MaterialTheme.typography.labelMedium)
          }
          Button(
            onClick = onClearLogs,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = colors.dangerBg,
                contentColor = colors.danger,
              ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan Log", modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Bersihkan", style = MaterialTheme.typography.labelMedium)
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = state.logFilterLevel == null,
          onClick = { onSetLogFilter(null) },
          label = { Text("Semua") },
        )
        LogLevel.entries.forEach { lvl ->
          FilterChip(
            selected = state.logFilterLevel == lvl,
            onClick = { onSetLogFilter(lvl) },
            label = { Text(lvl.label) },
          )
        }
      }

      OutlinedTextField(
        value = state.logSearchQuery,
        onValueChange = onSetLogSearch,
        placeholder = { Text("Cari log server...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("log_search_input"),
        shape = RoundedCornerShape(10.dp),
      )

      val filteredLogs =
        remember(state.logs, state.logFilterLevel, state.logSearchQuery) {
          val q = state.logSearchQuery.trim().lowercase()
          state.logs
            .filter { log ->
              (state.logFilterLevel == null || log.level == state.logFilterLevel) &&
                (q.isEmpty() ||
                  log.message.lowercase().contains(q) ||
                  log.service.lowercase().contains(q))
            }
            .reversed()
        }

      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(min = 140.dp, max = 280.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.codeBg)
            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
            .padding(10.dp),
      ) {
        if (filteredLogs.isEmpty()) {
          Text(
            text = "Belum ada log yang sesuai.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSoft,
            modifier = Modifier.align(Alignment.Center),
          )
        } else {
          Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            filteredLogs.forEach { log ->
              val (lvlColor, lvlBg) =
                when (log.level) {
                  LogLevel.INFO -> colors.info to colors.infoBg
                  LogLevel.ACCESS -> colors.success to colors.successBg
                  LogLevel.ERROR -> colors.danger to colors.dangerBg
                }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Text(
                  text = log.ts,
                  fontFamily = JetBrainsMono,
                  fontSize = 11.sp,
                  color = colors.textSoft,
                )
                LevelBadge(text = log.level.name, color = lvlColor, bgColor = lvlBg)
                Text(
                  text = "[${log.service}] ${log.message}",
                  fontFamily = JetBrainsMono,
                  fontSize = 11.5.sp,
                  color = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
      }
    }

    Spacer(Modifier.height(8.dp))
  }

  if (showPortDialog) {
    PortSettingsDialog(
      apachePort = state.services["apache"]?.port ?: 8080,
      mysqlPort = state.services["mysql"]?.port ?: 3306,
      ftpPort = state.services["ftp"]?.port ?: 2121,
      onDismiss = { showPortDialog = false },
      onSave = { a, m, f ->
        onUpdatePorts(a, m, f)
        showPortDialog = false
      },
    )
  }
}

@Composable
private fun ServiceCard(
  service: ServiceStatus,
  modifier: Modifier = Modifier,
  onToggle: (Boolean) -> Unit,
  onRestart: () -> Unit,
) {
  val colors = DroidXamppColors.current
  val borderColor by
    animateColorAsState(
      targetValue = if (service.running) colors.success.copy(alpha = 0.45f) else colors.border,
      label = "svcBorder",
    )
  val icon: ImageVector =
    when (service.id) {
      "apache" -> Icons.Rounded.Dns
      "mysql" -> Icons.Rounded.Storage
      "php" -> Icons.Rounded.Code
      else -> Icons.Rounded.FolderShared
    }

  IdeCard(modifier = modifier, borderColor = borderColor) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.Top,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = colors.surface2,
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = icon,
              contentDescription = service.name,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(21.dp),
            )
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = service.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = service.info,
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      Spacer(Modifier.width(6.dp))
      StatusPill(
        text = if (service.running) "Aktif" else "Mati",
        active = service.running,
      )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      Text(
        text = "Port: ${service.port}",
        fontFamily = JetBrainsMono,
        fontSize = 12.sp,
        color = colors.textMuted,
      )
      Text(
        text = "PID: ${if (service.running) service.pid?.toString() ?: "-" else "-"}",
        fontFamily = JetBrainsMono,
        fontSize = 12.sp,
        color = colors.textMuted,
      )
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      if (service.running) {
        Button(
          onClick = { onToggle(false) },
          modifier = Modifier.testTag("svc_stop_${service.id}"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.dangerBg,
              contentColor = colors.danger,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Hentikan", style = MaterialTheme.typography.labelMedium)
        }
        Button(
          onClick = onRestart,
          modifier = Modifier.testTag("svc_restart_${service.id}"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.warningBg,
              contentColor = colors.warning,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Restart", style = MaterialTheme.typography.labelMedium)
        }
      } else {
        Button(
          onClick = { onToggle(true) },
          modifier = Modifier.testTag("svc_start_${service.id}"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.successBg,
              contentColor = colors.success,
            ),
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Mulai", style = MaterialTheme.typography.labelMedium)
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConfigShortcutsCard(
  modifier: Modifier = Modifier,
  onOpenFileInEditor: (String) -> Unit,
  onOpenPreview: () -> Unit,
  onOpenPhpMyAdmin: () -> Unit,
  onOpenAiAssistant: () -> Unit,
) {
  val colors = DroidXamppColors.current
  IdeCard(modifier = modifier) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("Pintasan Konfigurasi", style = MaterialTheme.typography.titleMedium)
      Text("Buka di Editor", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      listOf(
        "httpd.conf" to "/config/httpd.conf",
        "php.ini" to "/config/php.ini",
        "my.cnf" to "/config/my.cnf",
      ).forEach { (label, path) ->
        FilledTonalButton(
          onClick = { onOpenFileInEditor(path) },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.SettingsEthernet, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(5.dp))
          Text(label, fontFamily = JetBrainsMono, fontSize = 12.sp)
        }
      }
      OutlinedButton(
        onClick = onOpenPreview,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(8.dp),
      ) {
        Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text("Buka Localhost", style = MaterialTheme.typography.labelMedium)
      }
      Button(
        onClick = onOpenPhpMyAdmin,
        modifier = Modifier.testTag("open_phpmyadmin_button"),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = colors.warningBg,
            contentColor = colors.warning,
          ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(8.dp),
      ) {
        Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text("Buka phpMyAdmin", style = MaterialTheme.typography.labelMedium)
      }
      Button(
        onClick = onOpenAiAssistant,
        modifier = Modifier.testTag("server_open_ai_button"),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(8.dp),
      ) {
        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text("Asisten AI", style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

@Composable
private fun StorageInfoCard(
  modifier: Modifier = Modifier,
  usedBytes: Long,
  fileCount: Int,
  dirCount: Int,
) {
  val colors = DroidXamppColors.current
  val maxBytes = 5f * 1024f * 1024f
  val progress = (usedBytes.toFloat() / maxBytes).coerceIn(0.01f, 1f)
  IdeCard(modifier = modifier) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("Penyimpanan Lokal", style = MaterialTheme.typography.titleMedium)
      Text(
        text = "${formatBytes(usedBytes)} / 5 MB",
        fontFamily = JetBrainsMono,
        fontSize = 12.sp,
        color = colors.textMuted,
      )
    }
    LinearProgressIndicator(
      progress = { progress },
      modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(999.dp)),
      color = MaterialTheme.colorScheme.primary,
      trackColor = colors.surface3,
      strokeCap = StrokeCap.Round,
    )
    Text(
      text = "$fileCount file, $dirCount folder tersimpan di perangkat.",
      style = MaterialTheme.typography.bodySmall,
      color = colors.textMuted,
    )
  }
}

@Composable
private fun PortSettingsDialog(
  apachePort: Int,
  mysqlPort: Int,
  ftpPort: Int,
  onDismiss: () -> Unit,
  onSave: (Int, Int, Int) -> Unit,
) {
  var aText by remember { mutableStateOf(apachePort.toString()) }
  var mText by remember { mutableStateOf(mysqlPort.toString()) }
  var fText by remember { mutableStateOf(ftpPort.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Pengaturan Port Layanan") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = aText,
          onValueChange = { aText = it.filter(Char::isDigit) },
          label = { Text("Port Apache Web Server") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
        )
        OutlinedTextField(
          value = mText,
          onValueChange = { mText = it.filter(Char::isDigit) },
          label = { Text("Port MySQL / MariaDB") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
        )
        OutlinedTextField(
          value = fText,
          onValueChange = { fText = it.filter(Char::isDigit) },
          label = { Text("Port FTP Server") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          singleLine = true,
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            aText.toIntOrNull()?.coerceIn(1, 65535) ?: 8080,
            mText.toIntOrNull()?.coerceIn(1, 65535) ?: 3306,
            fText.toIntOrNull()?.coerceIn(1, 65535) ?: 2121,
          )
        }
      ) {
        Text("Simpan Port")
      }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } },
  )
}
