package com.example.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import java.net.Inet4Address
import java.net.NetworkInterface

data class NetworkStatusSnapshot(
  val hasInternetPermission: Boolean = true,
  val isConnected: Boolean = false,
  val transportLabel: String = "Offline",
  val lanIpAddress: String? = null,
)

object DevicePermissionsHelper {

  const val SERVER_CHANNEL_ID = "droidxampp_server_status"
  private const val SERVER_NOTIFICATION_ID = 1042

  fun isInstallPermissionGranted(context: Context, permission: String): Boolean {
    if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
      return true
    }
    return runCatching {
      @Suppress("DEPRECATION")
      val pkgInfo = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
      pkgInfo.requestedPermissions?.contains(permission) == true
    }.getOrDefault(false)
  }

  fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
    } else {
      NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
  }

  fun readNetworkStatus(context: Context): NetworkStatusSnapshot {
    val internetDeclared = isInstallPermissionGranted(context, Manifest.permission.INTERNET)
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    var connected = false
    var transport = "Offline"

    if (cm != null && isInstallPermissionGranted(context, Manifest.permission.ACCESS_NETWORK_STATE)) {
      val network = cm.activeNetwork
      val caps = if (network != null) cm.getNetworkCapabilities(network) else null
      if (caps != null) {
        val hasNet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        connected = hasNet
        transport =
          when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Data Seluler"
            hasNet -> "Jaringan Aktif"
            else -> "Terbatas / Lokal"
          }
      }
    }

    return NetworkStatusSnapshot(
      hasInternetPermission = internetDeclared,
      isConnected = connected,
      transportLabel = transport,
      lanIpAddress = findLocalLanIpv4Address(),
    )
  }

  fun findLocalLanIpv4Address(): String? {
    return runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
      val list = interfaces.toList()
      list
        .asSequence()
        .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        .flatMap { it.inetAddresses.toList().asSequence() }
        .filterIsInstance<Inet4Address>()
        .mapNotNull { it.hostAddress }
        .firstOrNull { addr ->
          addr != "127.0.0.1" && !addr.startsWith("169.254.")
        }
    }.getOrNull()
  }

  fun ensureNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
      val existing = nm.getNotificationChannel(SERVER_CHANNEL_ID)
      if (existing == null) {
        val channel =
          NotificationChannel(
            SERVER_CHANNEL_ID,
            "Layanan Server DroidXAMPP",
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = "Menampilkan status server lokal HTTP/MySQL, impor SQL, dan sinkronisasi folder."
          }
        nm.createNotificationChannel(channel)
      }
    }
  }

  @SuppressLint("MissingPermission")
  fun postServerNotification(context: Context, title: String, message: String) {
    if (!hasNotificationPermission(context)) return
    runCatching {
      ensureNotificationChannel(context)
      val intent =
        Intent(context, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      val pendingIntent =
        PendingIntent.getActivity(
          context,
          0,
          intent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      val notification =
        NotificationCompat.Builder(context, SERVER_CHANNEL_ID)
          .setSmallIcon(android.R.drawable.stat_notify_sync)
          .setContentTitle(title)
          .setContentText(message)
          .setPriority(NotificationCompat.PRIORITY_LOW)
          .setAutoCancel(true)
          .setContentIntent(pendingIntent)
          .build()
      NotificationManagerCompat.from(context).notify(SERVER_NOTIFICATION_ID, notification)
    }
  }

  fun openAppSettings(context: Context) {
    val intent =
      Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    runCatching { context.startActivity(intent) }
  }
}
