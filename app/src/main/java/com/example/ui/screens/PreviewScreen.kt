package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.PreviewViewport
import com.example.ui.components.IdeCard
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(
  state: DroidXamppUiState,
  onUrlChange: (String) -> Unit,
  onReload: () -> Unit,
  onViewportChange: (PreviewViewport) -> Unit,
  onStartApache: () -> Unit,
  onOpenPhpMyAdmin: () -> Unit,
) {
  val colors = DroidXamppColors.current
  val context = LocalContext.current

  var fileMenuOpen by remember { mutableStateOf(false) }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

  val webFilePickerLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      pendingFileCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
      pendingFileCallback = null
    }

  val htdocsFiles =
    remember(state.fs) {
      state.fs.values
        .filter { !it.isDir && it.path.startsWith("/htdocs/") }
        .map { it.path }
        .sorted()
    }

  Column(modifier = Modifier.fillMaxSize()) {
    // Browser Bar
    Surface(color = MaterialTheme.colorScheme.surface) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = state.previewUrl,
            onValueChange = onUrlChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.5.sp),
            modifier = Modifier.weight(1f).testTag("preview_url_input"),
            shape = RoundedCornerShape(10.dp),
          )
          Button(
            onClick = onReload,
            modifier = Modifier.testTag("reload_preview_button"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            shape = RoundedCornerShape(10.dp),
          ) {
            Icon(Icons.Rounded.Refresh, contentDescription = "Muat Ulang", modifier = Modifier.size(18.dp))
          }
          OutlinedButton(
            onClick = {
              runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.previewUrl)))
              }
            },
            enabled = state.isApacheRunning,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            shape = RoundedCornerShape(10.dp),
          ) {
            Icon(
              Icons.AutoMirrored.Rounded.OpenInNew,
              contentDescription = "Buka di Browser Eksternal",
              modifier = Modifier.size(18.dp),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(modifier = Modifier.weight(1f)) {
            OutlinedButton(
              onClick = { fileMenuOpen = true },
              modifier = Modifier.fillMaxWidth(),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              val currentSub = state.previewUrl.replace(Regex("^https?://[^/]+"), "").ifBlank { "/index.html" }
              Text(
                text = currentSub,
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
              Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Pilih File")
            }
            DropdownMenu(expanded = fileMenuOpen, onDismissRequest = { fileMenuOpen = false }) {
              htdocsFiles.forEach { fullPath ->
                val rel = fullPath.removePrefix("/htdocs")
                DropdownMenuItem(
                  text = { Text(rel, fontFamily = JetBrainsMono, fontSize = 12.5.sp) },
                  onClick = {
                    onUrlChange("http://127.0.0.1:${state.apachePort}$rel")
                    onReload()
                    fileMenuOpen = false
                  },
                )
              }
            }
          }

          FilledTonalButton(
            onClick = onOpenPhpMyAdmin,
            modifier = Modifier.testTag("preview_phpmyadmin_button"),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Text("phpMyAdmin", fontFamily = JetBrainsMono, fontSize = 11.5.sp)
          }

          if (state.previewViewport == PreviewViewport.MOBILE) {
            FilledTonalButton(
              onClick = { onViewportChange(PreviewViewport.MOBILE) },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.PhoneAndroid, contentDescription = "Mode Mobile", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Mobile", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
              onClick = { onViewportChange(PreviewViewport.DESKTOP) },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.DesktopWindows, contentDescription = "Mode Desktop", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Desktop", style = MaterialTheme.typography.labelMedium)
            }
          } else {
            OutlinedButton(
              onClick = { onViewportChange(PreviewViewport.MOBILE) },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.PhoneAndroid, contentDescription = "Mode Mobile", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Mobile", style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(
              onClick = { onViewportChange(PreviewViewport.DESKTOP) },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.DesktopWindows, contentDescription = "Mode Desktop", modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Desktop", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
    }
    HorizontalDivider(color = colors.border)

    // Stage
    Box(
      modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(10.dp),
      contentAlignment = Alignment.Center,
    ) {
      if (!state.isApacheRunning) {
        IdeCard(modifier = Modifier.padding(12.dp)) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Icon(
              Icons.Rounded.WarningAmber,
              contentDescription = null,
              tint = colors.warning,
              modifier = Modifier.size(44.dp),
            )
            Text(
              "HTTP Web Server Mati",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              "Nyalakan layanan HTTP Web Server terlebih dahulu untuk mengakses http://127.0.0.1:${state.apachePort}/.",
              style = MaterialTheme.typography.bodySmall,
              color = colors.textMuted,
              textAlign = TextAlign.Center,
            )
            Button(
              onClick = onStartApache,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = colors.successBg,
                  contentColor = colors.success,
                ),
            ) {
              Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Nyalakan Server Sekarang")
            }
          }
        }
      } else {
        val frameModifier =
          if (state.previewViewport == PreviewViewport.MOBILE) {
            Modifier.width(380.dp).fillMaxHeight()
          } else {
            Modifier.fillMaxSize()
          }

        Box(
          modifier =
            frameModifier
              .clip(RoundedCornerShape(14.dp))
              .border(1.dp, colors.border, RoundedCornerShape(14.dp))
              .background(Color.White),
        ) {
          AndroidView(
            modifier = Modifier.fillMaxSize().testTag("localhost_webview"),
            factory = { ctx ->
              WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                  settings.safeBrowsingEnabled = false
                }
                webChromeClient =
                  object : WebChromeClient() {
                    override fun onShowFileChooser(
                      webView: WebView?,
                      filePathCallback: ValueCallback<Array<Uri>>?,
                      fileChooserParams: FileChooserParams?,
                    ): Boolean {
                      pendingFileCallback?.onReceiveValue(null)
                      pendingFileCallback = filePathCallback
                      webFilePickerLauncher.launch(arrayOf("*/*"))
                      return true
                    }
                  }
                webViewClient = WebViewClient()
                webViewRef = this
              }
            },
          )
        }

        LaunchedEffect(state.previewUrl, state.previewReloadKey, state.isApacheRunning) {
          if (state.isApacheRunning) {
            webViewRef?.clearCache(true)
            webViewRef?.loadUrl(state.previewUrl)
          }
        }
      }
    }
  }
}
