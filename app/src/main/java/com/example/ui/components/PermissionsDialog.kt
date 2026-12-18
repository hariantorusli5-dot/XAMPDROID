package com.example.ui.components

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DevicePermissionsHelper
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionsAndSettingsDialog(
  state: DroidXamppUiState,
  onDismiss: () -> Unit,
  onRefreshStatuses: () -> Unit,
  onConnectDeviceFolder: (Uri) -> Unit,
  onImportMedia: (List<Uri>) -> Unit,
  onNotificationPermissionResult: (Boolean) -> Unit,
  onResetAllData: () -> Unit,
) {
  val colors = DroidXamppColors.current
  val context = LocalContext.current

  val folderTreeLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
      if (uri != null) onConnectDeviceFolder(uri)
    }

  val photoPickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { uris ->
      if (uris.isNotEmpty()) onImportMedia(uris)
    }

  val notificationLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      onNotificationPermissionResult(granted)
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Izin & Pengaturan Perangkat", fontWeight = FontWeight.Bold)
        TextButton(
          onClick = onRefreshStatuses,
          modifier = Modifier.testTag("permissions_refresh_button"),
        ) {
          Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Segarkan")
        }
      }
    },
    text = {
      Column(
        modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // 1. Internet & Network Permission
        PermissionCard(
          icon = Icons.Rounded.Public,
          title = "Izin Internet & Jaringan",
          badgeText =
            if (state.networkStatus.isConnected) "Aktif (${state.networkStatus.transportLabel})"
            else "Izin Siap (Offline)",
          isGranted = state.networkStatus.hasInternetPermission,
          description =
            buildString {
              append("INTERNET, ACCESS_NETWORK_STATE, dan ACCESS_WIFI_STATE aktif untuk server lokal, Ollama LAN/Cloud, Gemini API, dan penginstalan paket.")
              val lanIp = state.networkStatus.lanIpAddress
              if (!lanIp.isNullOrBlank()) {
                append("\nIP Lokal LAN: http://$lanIp:${state.apachePort}/")
              }
            },
        )

        // 2. External File & Folder Permission (Google Play Compliant SAF + Photo Picker)
        PermissionCard(
          icon = Icons.Rounded.FolderOpen,
          title = "Izin File & Folder Eksternal",
          badgeText =
            when {
              state.prefs.deviceTreeUri != null && state.hasDeviceFolderPermission -> "Terhubung"
              state.prefs.deviceTreeUri != null -> "Perlu Izin Ulang"
              else -> "Pilih Folder"
            },
          isGranted = state.hasDeviceFolderPermission,
          description =
            if (state.hasDeviceFolderPermission) {
              "Sinkron 2-arah aktif dengan folder '${state.prefs.deviceFolderName ?: "Perangkat"}' (baca, tulis, hapus otomatis)."
            } else {
              "Menggunakan Storage Access Framework (aman & patuh kebijakan Android terbaru) untuk akses baca/tulis folder perangkat dan Photo Picker untuk media."
            },
          actions = {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                onClick = { folderTreeLauncher.launch(null) },
                modifier = Modifier.testTag("dialog_grant_folder_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                  if (state.hasDeviceFolderPermission) "Ganti Folder Eksternal" else "Beri Izin Folder Eksternal",
                  style = MaterialTheme.typography.labelMedium,
                )
              }
              OutlinedButton(
                onClick = {
                  photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                  )
                },
                modifier = Modifier.testTag("dialog_photo_picker_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Pilih Foto/Media", style = MaterialTheme.typography.labelMedium)
              }
            }
          },
        )

        // 3. Notifications Runtime Permission
        PermissionCard(
          icon = Icons.Rounded.NotificationsActive,
          title = "Izin Notifikasi Layanan",
          badgeText = if (state.hasNotificationPermission) "Diizinkan" else "Belum Diizinkan",
          isGranted = state.hasNotificationPermission,
          description =
            "Menampilkan status saat server HTTP/MySQL dijalankan atau sinkronisasi selesai.",
          actions = {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.hasNotificationPermission) {
                FilledTonalButton(
                  onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                  modifier = Modifier.testTag("dialog_request_notification_button"),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Text("Minta Izin Notifikasi", style = MaterialTheme.typography.labelMedium)
                }
              }
              OutlinedButton(
                onClick = { DevicePermissionsHelper.openAppSettings(context) },
                modifier = Modifier.testTag("dialog_open_app_settings_button"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text("Pengaturan Sistem", style = MaterialTheme.typography.labelMedium)
              }
            }
          },
        )

        // 4. Other System Permissions (Wake Lock, Multicast, Vibrate)
        PermissionCard(
          icon = Icons.Rounded.BatteryChargingFull,
          title = "Izin Sistem Lainnya",
          badgeText = "Aktif",
          isGranted = true,
          description =
            "WAKE_LOCK, CHANGE_WIFI_MULTICAST_STATE, dan VIBRATE terdaftar otomatis untuk kestabilan server lokal, terminal, dan pencarian perangkat LAN.",
        )

        // Architecture Info
        Surface(
          color = colors.infoBg,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, colors.info.copy(alpha = 0.35f)),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = "Arsitektur Mesin Lokal DroidXAMPP",
              style = MaterialTheme.typography.labelMedium,
              color = colors.info,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "HTTP Server berjalan di socket 127.0.0.1:${state.apachePort}, MySQL compat memakai SQLite3 native + transpiler dump MySQL, dan PHP dijalankan oleh interpreter Kotlin bawaan.",
              style = MaterialTheme.typography.bodySmall,
              color = colors.textMuted,
            )
          }
        }
      }
    },
    confirmButton = {
      Button(onClick = onDismiss) { Text("Tutup") }
    },
    dismissButton = {
      Button(
        onClick = {
          onResetAllData()
          onDismiss()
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

@Composable
private fun PermissionCard(
  icon: ImageVector,
  title: String,
  badgeText: String,
  isGranted: Boolean,
  description: String,
  actions: (@Composable () -> Unit)? = null,
) {
  val colors = DroidXamppColors.current
  Surface(
    color = colors.surface2,
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(1.dp, colors.border),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isGranted) colors.success else colors.warning,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
        Surface(
          color = if (isGranted) colors.successBg else colors.warningBg,
          shape = RoundedCornerShape(999.dp),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
              contentDescription = null,
              tint = if (isGranted) colors.success else colors.warning,
              modifier = Modifier.size(12.dp),
            )
            Text(
              text = badgeText,
              fontFamily = JetBrainsMono,
              fontSize = 10.sp,
              color = if (isGranted) colors.success else colors.warning,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
      Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = colors.textMuted,
      )
      if (actions != null) {
        actions()
      }
    }
  }
}
