package com.example

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import com.example.data.DevicePermissionsHelper
import com.example.data.NetworkStatusSnapshot
import com.example.ui.components.PermissionsAndSettingsDialog
import com.example.ui.theme.DroidXamppTheme
import com.example.viewmodel.DroidXamppUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionsSupportTest {

  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `manifest declares Play-compliant internet, wifi, wake_lock, vibrate, and notifications without broad storage`() {
    val context = RuntimeEnvironment.getApplication()
    val pkgInfo =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS,
      )
    val requested = pkgInfo.requestedPermissions?.toSet().orEmpty()

    assertTrue(requested.contains(Manifest.permission.INTERNET))
    assertTrue(requested.contains(Manifest.permission.ACCESS_NETWORK_STATE))
    assertTrue(requested.contains(Manifest.permission.ACCESS_WIFI_STATE))
    assertTrue(requested.contains(Manifest.permission.CHANGE_WIFI_MULTICAST_STATE))
    assertTrue(requested.contains(Manifest.permission.WAKE_LOCK))
    assertTrue(requested.contains(Manifest.permission.VIBRATE))
    assertTrue(requested.contains(Manifest.permission.POST_NOTIFICATIONS))

    // Play-policy compliance: broad storage permissions must NOT be requested
    assertFalse(requested.contains("android.permission.READ_EXTERNAL_STORAGE"))
    assertFalse(requested.contains("android.permission.WRITE_EXTERNAL_STORAGE"))
    assertFalse(requested.contains("android.permission.MANAGE_EXTERNAL_STORAGE"))
    assertFalse(requested.contains("android.permission.READ_MEDIA_IMAGES"))
    assertFalse(requested.contains("android.permission.READ_MEDIA_VIDEO"))
  }

  @Test
  fun `DevicePermissionsHelper reads network status cleanly`() {
    val context = RuntimeEnvironment.getApplication()
    val snapshot = DevicePermissionsHelper.readNetworkStatus(context)
    assertTrue(snapshot.hasInternetPermission)
  }

  @Test
  fun `PermissionsAndSettingsDialog renders internet, external file, notification, and system cards`() {
    composeRule.setContent {
      DroidXamppTheme {
        PermissionsAndSettingsDialog(
          state =
            DroidXamppUiState(
              hasDeviceFolderPermission = false,
              hasNotificationPermission = false,
              networkStatus =
                NetworkStatusSnapshot(
                  hasInternetPermission = true,
                  isConnected = true,
                  transportLabel = "Wi-Fi",
                  lanIpAddress = "192.168.1.50",
                ),
            ),
          onDismiss = {},
          onRefreshStatuses = {},
          onConnectDeviceFolder = {},
          onImportMedia = {},
          onNotificationPermissionResult = {},
          onResetAllData = {},
        )
      }
    }

    composeRule.onNodeWithTag("permissions_refresh_button").assertIsDisplayed()
    composeRule.onNodeWithTag("dialog_grant_folder_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("dialog_photo_picker_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("dialog_request_notification_button").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("dialog_open_app_settings_button").performScrollTo().assertIsDisplayed()
  }
}
