package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.AiChatMessage
import com.example.model.AiProvider
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

private sealed interface MarkdownSegment {
  data class Prose(val text: String) : MarkdownSegment
  data class CodeBlock(val lang: String, val code: String, val isClosed: Boolean) : MarkdownSegment
}

private data class AiStarterPrompt(
  val label: String,
  val prompt: String,
)

private val STARTER_PROMPTS =
  listOf(
    AiStarterPrompt(
      label = "Buat CRUD PHP + MySQL",
      prompt = "Buatkan file PHP lengkap untuk menampilkan dan menambah data tabel produk di database db_toko menggunakan mysqli.",
    ),
    AiStarterPrompt(
      label = "Periksa Kode Editor",
      prompt = "Tolong periksa kode yang sedang terbuka di Editor, jelaskan fungsinya, dan perbaiki jika ada bug.",
    ),
    AiStarterPrompt(
      label = "Buat API JSON",
      prompt = "Buatkan endpoint PHP untuk mengembalikan daftar produk dari db_toko dalam format JSON.",
    ),
    AiStarterPrompt(
      label = "Kueri SQL Analitik",
      prompt = "Buatkan kueri SQL untuk melihat ringkasan stok dan nilai total produk di tabel produk.",
    ),
    AiStarterPrompt(
      label = "Perintah npm / Composer",
      prompt = "Berikan contoh perintah Terminal DroidXAMPP untuk menginstal library via npm atau Composer.",
    ),
  )

private val OLLAMA_RECOMMENDED_MODELS =
  listOf(
    "qwen2.5-coder:7b",
    "qwen2.5-coder:1.5b",
    "llama3.2:3b",
    "deepseek-r1:7b",
    "gemma3:4b",
  )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAssistantScreen(
  state: DroidXamppUiState,
  onClose: () -> Unit,
  onSelectProvider: (AiProvider) -> Unit,
  onLocalBaseUrlChange: (String) -> Unit,
  onLocalModelChange: (String) -> Unit,
  onToggleLocalConfigExpanded: () -> Unit,
  onProbeLocalServer: () -> Unit,
  onInputChange: (String) -> Unit,
  onSend: (String?) -> Unit,
  onCancelGeneration: () -> Unit,
  onClearChat: () -> Unit,
  onToggleContext: () -> Unit,
  onDismissError: () -> Unit,
  onApplyToEditor: (code: String, lang: String) -> Unit,
  onCreateNewFile: (code: String, lang: String) -> Unit,
  onRunSql: (sql: String) -> Unit,
  onRunTerminal: (cmd: String) -> Unit,
  onShowToast: (String) -> Unit,
) {
  BackHandler(onBack = onClose)

  val colors = DroidXamppColors.current
  val clipboard = LocalClipboardManager.current
  val uriHandler = LocalUriHandler.current
  val listState = rememberLazyListState()
  var showLocalGuide by remember { mutableStateOf(false) }

  val provider = state.prefs.aiProvider
  val lastMsgTextLen = state.aiMessages.lastOrNull()?.text?.length ?: 0
  LaunchedEffect(state.aiMessages.size, lastMsgTextLen) {
    if (state.aiMessages.isNotEmpty()) {
      listState.animateScrollToItem(state.aiMessages.lastIndex)
    }
  }

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxSize()
          .statusBarsPadding()
          .navigationBarsPadding()
          .imePadding(),
    ) {
      // Header Bar
      Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(40.dp),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = if (provider == AiProvider.GEMINI) Icons.Rounded.AutoAwesome else Icons.Rounded.Computer,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
              )
            }
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Asisten AI DroidXAMPP",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${provider.label} • ${state.activeAiModelName} • ${provider.badge}",
              style = MaterialTheme.typography.labelSmall,
              color = colors.textMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          IconButton(
            onClick = onClearChat,
            modifier = Modifier.testTag("ai_clear_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.DeleteOutline,
              contentDescription = "Bersihkan percakapan AI",
              tint = colors.textMuted,
            )
          }
          IconButton(
            onClick = onClose,
            modifier = Modifier.testTag("ai_close_button"),
          ) {
            Icon(
              imageVector = Icons.Rounded.Close,
              contentDescription = "Tutup Asisten AI",
            )
          }
        }
      }
      HorizontalDivider(color = colors.border)

      // Provider Switcher & Context Bar
      Surface(color = colors.surface2) {
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 12.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          AiProvider.entries.forEach { entry ->
            FilterChip(
              selected = provider == entry,
              onClick = { onSelectProvider(entry) },
              modifier = Modifier.testTag("ai_provider_${entry.name.lowercase()}"),
              label = {
                Text(
                  text = entry.label,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = if (provider == entry) FontWeight.Bold else FontWeight.Normal,
                )
              },
            )
          }
          if (provider != AiProvider.GEMINI) {
            FilterChip(
              selected = state.aiLocalConfigExpanded,
              onClick = onToggleLocalConfigExpanded,
              modifier = Modifier.testTag("ai_local_config_toggle"),
              leadingIcon = {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
              },
              trailingIcon = {
                Icon(
                  imageVector = if (state.aiLocalConfigExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              },
              label = {
                Text("Atur Server Lokal", style = MaterialTheme.typography.labelSmall)
              },
            )
          }
          FilterChip(
            selected = state.aiIncludeContext,
            onClick = onToggleContext,
            modifier = Modifier.testTag("ai_context_toggle"),
            label = {
              Text(
                text = if (state.aiIncludeContext) "Konteks: ON" else "Konteks: OFF",
                style = MaterialTheme.typography.labelSmall,
              )
            },
          )
        }
      }
      HorizontalDivider(color = colors.border)

      // Local Model Configuration Panel (Ollama / LM Studio — Jalur A Gratis & Offline)
      AnimatedVisibility(visible = provider != AiProvider.GEMINI && state.aiLocalConfigExpanded) {
        LocalAiConfigPanel(
          provider = provider,
          baseUrl = state.activeAiBaseUrl,
          modelName = state.activeAiModelName,
          discoveredModels = state.aiDiscoveredModels,
          isProbing = state.aiIsProbing,
          probeOk = state.aiProbeOk,
          probeMessage = state.aiProbeMessage,
          showGuide = showLocalGuide,
          onToggleGuide = { showLocalGuide = !showLocalGuide },
          onBaseUrlChange = onLocalBaseUrlChange,
          onModelChange = onLocalModelChange,
          onProbe = onProbeLocalServer,
          onCopyCommand = { cmd ->
            clipboard.setText(AnnotatedString(cmd))
            onShowToast("Perintah disalin ke clipboard.")
          },
        )
      }

      // Chat Messages List
      LazyColumn(
        state = listState,
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        items(state.aiMessages, key = { it.id }) { msg ->
          AiMessageBubble(
            msg = msg,
            hasActiveEditorTab = state.activeEditorTab != null,
            onCopyCode = { code ->
              clipboard.setText(AnnotatedString(code))
              onShowToast("Kode disalin ke clipboard.")
            },
            onApplyToEditor = onApplyToEditor,
            onCreateNewFile = onCreateNewFile,
            onRunSql = onRunSql,
            onRunTerminal = onRunTerminal,
          )
        }

        if (state.aiMessages.size <= 1 && !state.aiIsGenerating) {
          item {
            Column(
              modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "Contoh Permintaan Cepat:",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                STARTER_PROMPTS.forEach { starter ->
                  FilledTonalButton(
                    onClick = { onSend(starter.prompt) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.AutoAwesome,
                      contentDescription = null,
                      modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(starter.label, style = MaterialTheme.typography.labelMedium)
                  }
                }
              }
            }
          }
        }
      }

      // Error Banner
      if (state.aiError != null) {
        val isBillingError = state.aiError.contains("aistudio.google.com/billing", ignoreCase = true)
        Surface(
          color = colors.dangerBg,
          border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(10.dp),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = colors.danger,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = state.aiError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.danger,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onDismissError) {
                Text("Tutup", color = colors.danger)
              }
            }
            if (isBillingError) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                FilledTonalButton(
                  onClick = { onSelectProvider(AiProvider.OLLAMA) },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Icon(Icons.Rounded.Computer, contentDescription = null, modifier = Modifier.size(15.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Gunakan Ollama Lokal (Gratis)", style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                  onClick = { uriHandler.openUri("https://aistudio.google.com/billing") },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  shape = RoundedCornerShape(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = colors.danger,
                    modifier = Modifier.size(15.dp),
                  )
                  Spacer(Modifier.width(6.dp))
                  Text(
                    text = "Buka AI Studio Billing",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.danger,
                  )
                }
              }
            }
          }
        }
      }

      // Composer Input Bar
      HorizontalDivider(color = colors.border)
      Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
          verticalAlignment = Alignment.Bottom,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = state.aiInput,
            onValueChange = onInputChange,
            placeholder = {
              Text("Tanya ${provider.label} soal PHP, HTML, MySQL, atau terminal...")
            },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions =
              KeyboardActions(
                onSend = {
                  if (!state.aiIsGenerating && state.aiInput.isNotBlank()) {
                    onSend(null)
                  }
                }
              ),
            modifier = Modifier.weight(1f).testTag("ai_prompt_input"),
            shape = RoundedCornerShape(14.dp),
          )
          if (state.aiIsGenerating) {
            Button(
              onClick = onCancelGeneration,
              modifier = Modifier.height(48.dp).testTag("ai_stop_button"),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = colors.dangerBg,
                  contentColor = colors.danger,
                ),
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
              Icon(Icons.Rounded.Stop, contentDescription = "Hentikan AI")
            }
          } else {
            Button(
              onClick = { onSend(null) },
              enabled = state.aiInput.isNotBlank(),
              modifier = Modifier.height(48.dp).testTag("ai_send_button"),
              shape = RoundedCornerShape(12.dp),
              contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Kirim pertanyaan ke AI")
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalAiConfigPanel(
  provider: AiProvider,
  baseUrl: String,
  modelName: String,
  discoveredModels: List<String>,
  isProbing: Boolean,
  probeOk: Boolean?,
  probeMessage: String?,
  showGuide: Boolean,
  onToggleGuide: () -> Unit,
  onBaseUrlChange: (String) -> Unit,
  onModelChange: (String) -> Unit,
  onProbe: () -> Unit,
  onCopyCommand: (String) -> Unit,
) {
  val colors = DroidXamppColors.current
  val defaultPort = if (provider == AiProvider.OLLAMA) 11434 else 1234
  val modelChips =
    remember(provider, discoveredModels) {
      when {
        discoveredModels.isNotEmpty() -> discoveredModels
        provider == AiProvider.OLLAMA -> OLLAMA_RECOMMENDED_MODELS
        else -> listOf("local-model")
      }
    }

  Surface(color = MaterialTheme.colorScheme.surface) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Jalur A: Model Lokal Gratis & Tanpa Batas (${provider.label})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = colors.success,
          )
          Text(
            text = "Jalankan open-weight model di PC/laptop tanpa kuota token & bisa offline.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )
        }
        TextButton(
          onClick = onToggleGuide,
          modifier = Modifier.testTag("ai_local_guide_button"),
        ) {
          Icon(Icons.Rounded.HelpOutline, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (showGuide) "Tutup Panduan" else "Panduan", style = MaterialTheme.typography.labelSmall)
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = baseUrl,
          onValueChange = onBaseUrlChange,
          label = { Text("URL Server (${provider.label})") },
          placeholder = { Text("http://10.0.2.2:$defaultPort") },
          singleLine = true,
          modifier = Modifier.weight(1.2f).testTag("ai_local_url_input"),
          shape = RoundedCornerShape(10.dp),
        )
        OutlinedTextField(
          value = modelName,
          onValueChange = onModelChange,
          label = { Text("Nama Model") },
          placeholder = {
            Text(if (provider == AiProvider.OLLAMA) "qwen2.5-coder:7b" else "local-model")
          },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("ai_local_model_input"),
          shape = RoundedCornerShape(10.dp),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedButton(
          onClick = { onBaseUrlChange("http://10.0.2.2:$defaultPort") },
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Emulator -> PC", style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(
          onClick = { onBaseUrlChange("http://127.0.0.1:$defaultPort") },
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("HP / Termux (127.0.0.1)", style = MaterialTheme.typography.labelSmall)
        }
        OutlinedButton(
          onClick = { onBaseUrlChange("http://192.168.1.10:$defaultPort") },
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Wi-Fi LAN PC", style = MaterialTheme.typography.labelSmall)
        }
        FilledTonalButton(
          onClick = onProbe,
          enabled = !isProbing,
          modifier = Modifier.testTag("ai_probe_local_button"),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          if (isProbing) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
          }
          Spacer(Modifier.width(5.dp))
          Text("Uji & Muat Model", style = MaterialTheme.typography.labelSmall)
        }
      }

      if (probeMessage != null) {
        val ok = probeOk == true
        Surface(
          color = if (ok) colors.successBg else colors.warningBg,
          shape = RoundedCornerShape(8.dp),
          border = BorderStroke(1.dp, (if (ok) colors.success else colors.warning).copy(alpha = 0.4f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = if (ok) Icons.Rounded.CheckCircleOutline else Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = if (ok) colors.success else colors.warning,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = probeMessage,
              style = MaterialTheme.typography.labelSmall,
              color = if (ok) colors.success else colors.warning,
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = if (discoveredModels.isNotEmpty()) "Model Server:" else "Saran Model:",
          style = MaterialTheme.typography.labelSmall,
          color = colors.textMuted,
        )
        modelChips.forEach { m ->
          FilterChip(
            selected = modelName == m,
            onClick = { onModelChange(m) },
            label = {
              Text(
                text = m,
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
              )
            },
          )
        }
      }

      AnimatedVisibility(visible = showGuide) {
        Surface(
          color = colors.codeBg,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            if (provider == AiProvider.OLLAMA) {
              Text(
                text = "Cara Cepat Ollama (Terminal PC / Termux):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "1. Pasang Ollama lalu unduh model coding open-weight:\n   ollama pull qwen2.5-coder:7b\n2. Jalankan agar bisa diakses Emulator/HP via jaringan lokal:\n   OLLAMA_HOST=0.0.0.0 ollama serve",
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface,
              )
              OutlinedButton(
                onClick = { onCopyCommand("ollama pull qwen2.5-coder:7b && OLLAMA_HOST=0.0.0.0 ollama serve") },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text("Salin Perintah Ollama", style = MaterialTheme.typography.labelSmall)
              }
            } else {
              Text(
                text = "Cara Cepat LM Studio (Antarmuka GUI):",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "1. Unduh model GGUF/MLX (misal Qwen2.5-Coder) di tab Discover.\n2. Buka tab Developer / Local Server.\n3. Muat model, aktifkan opsi 'Serve on Local Network' (port 1234), lalu klik Start Server.\n4. Klik 'Uji & Muat Model' di atas.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted,
              )
            }
          }
        }
      }
    }
  }
  HorizontalDivider(color = colors.border)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiMessageBubble(
  msg: AiChatMessage,
  hasActiveEditorTab: Boolean,
  onCopyCode: (String) -> Unit,
  onApplyToEditor: (code: String, lang: String) -> Unit,
  onCreateNewFile: (code: String, lang: String) -> Unit,
  onRunSql: (sql: String) -> Unit,
  onRunTerminal: (cmd: String) -> Unit,
) {
  val colors = DroidXamppColors.current
  val isUser = msg.isUser
  val segments = remember(msg.text) { parseMarkdownSegments(msg.text) }

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
  ) {
    Surface(
      shape =
        RoundedCornerShape(
          topStart = 16.dp,
          topEnd = 16.dp,
          bottomStart = if (isUser) 16.dp else 4.dp,
          bottomEnd = if (isUser) 4.dp else 16.dp,
        ),
      color =
        when {
          msg.isError -> colors.dangerBg
          isUser -> MaterialTheme.colorScheme.primaryContainer
          else -> MaterialTheme.colorScheme.surface
        },
      border =
        BorderStroke(
          1.dp,
          when {
            msg.isError -> colors.danger.copy(alpha = 0.4f)
            isUser -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else -> colors.border
          },
        ),
      modifier = Modifier.widthIn(max = 680.dp),
    ) {
      Column(
        modifier = Modifier.padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (!isUser) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.AutoAwesome,
              contentDescription = null,
              tint = if (msg.isError) colors.danger else MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp),
            )
            Text(
              text =
                when {
                  msg.isError -> "Kesalahan AI"
                  !msg.providerLabel.isNullOrBlank() -> "Asisten AI (${msg.providerLabel})"
                  else -> "Asisten AI"
                },
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = if (msg.isError) colors.danger else MaterialTheme.colorScheme.primary,
            )
            if (msg.isStreaming) {
              CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                strokeWidth = 2.dp,
              )
            }
          }
        }

        if (msg.text.isBlank() && msg.isStreaming) {
          Text(
            text = "Sedang berpikir & menyusun jawaban...",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )
        } else {
          segments.forEach { seg ->
            when (seg) {
              is MarkdownSegment.Prose -> {
                if (seg.text.isNotBlank()) {
                  val formatted =
                    remember(seg.text, colors) {
                      formatInlineMarkdown(seg.text, colors.surface2)
                    }
                  Text(
                    text = formatted,
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                      when {
                        msg.isError -> colors.danger
                        isUser -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                      },
                  )
                }
              }
              is MarkdownSegment.CodeBlock -> {
                val langLower = seg.lang.lowercase()
                val isSql = langLower in setOf("sql", "mysql", "sqlite")
                val isShell = langLower in setOf("bash", "sh", "shell", "zsh", "console")
                Surface(
                  color = colors.codeBg,
                  shape = RoundedCornerShape(10.dp),
                  border = BorderStroke(1.dp, colors.border),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column {
                    Row(
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .background(colors.surface2)
                          .padding(horizontal = 10.dp, vertical = 4.dp),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = seg.lang.ifBlank { "code" }.uppercase(),
                        fontFamily = JetBrainsMono,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                      )
                      OutlinedButton(
                        onClick = { onCopyCode(seg.code) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.ContentCopy,
                          contentDescription = null,
                          modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Salin", style = MaterialTheme.typography.labelSmall)
                      }
                    }
                    HorizontalDivider(color = colors.border)
                    Box(
                      modifier =
                        Modifier
                          .fillMaxWidth()
                          .horizontalScroll(rememberScrollState())
                          .padding(10.dp),
                    ) {
                      Text(
                        text = seg.code,
                        fontFamily = JetBrainsMono,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                    }

                    if (!msg.isStreaming && seg.isClosed && seg.code.isNotBlank()) {
                      HorizontalDivider(color = colors.border)
                      FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                      ) {
                        if (isSql) {
                          FilledTonalButton(
                            onClick = { onRunSql(seg.code) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                          ) {
                            Icon(Icons.Rounded.Storage, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Jalankan SQL", style = MaterialTheme.typography.labelSmall)
                          }
                        }
                        if (isShell) {
                          FilledTonalButton(
                            onClick = { onRunTerminal(seg.code) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                          ) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Jalankan di Terminal", style = MaterialTheme.typography.labelSmall)
                          }
                        }
                        if (!isShell && hasActiveEditorTab) {
                          FilledTonalButton(
                            onClick = { onApplyToEditor(seg.code, seg.lang) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                          ) {
                            Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Terapkan ke Editor", style = MaterialTheme.typography.labelSmall)
                          }
                        }
                        if (!isShell) {
                          OutlinedButton(
                            onClick = { onCreateNewFile(seg.code, seg.lang) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(8.dp),
                          ) {
                            Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Buat File Baru", style = MaterialTheme.typography.labelSmall)
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

private fun parseMarkdownSegments(text: String): List<MarkdownSegment> {
  if (!text.contains("```")) {
    return listOf(MarkdownSegment.Prose(text))
  }
  val result = mutableListOf<MarkdownSegment>()
  val lines = text.lines()
  val proseBuf = StringBuilder()
  val codeBuf = StringBuilder()
  var inCode = false
  var currentLang = ""

  for (line in lines) {
    val trimmed = line.trimStart()
    if (trimmed.startsWith("```")) {
      if (!inCode) {
        if (proseBuf.isNotEmpty()) {
          result.add(MarkdownSegment.Prose(proseBuf.toString().trimEnd('\n')))
          proseBuf.clear()
        }
        currentLang = trimmed.removePrefix("```").trim()
        inCode = true
      } else {
        result.add(MarkdownSegment.CodeBlock(currentLang, codeBuf.toString().trimEnd('\n'), isClosed = true))
        codeBuf.clear()
        currentLang = ""
        inCode = false
      }
    } else if (inCode) {
      if (codeBuf.isNotEmpty()) codeBuf.append('\n')
      codeBuf.append(line)
    } else {
      if (proseBuf.isNotEmpty()) proseBuf.append('\n')
      proseBuf.append(line)
    }
  }

  if (inCode) {
    result.add(MarkdownSegment.CodeBlock(currentLang, codeBuf.toString().trimEnd('\n'), isClosed = false))
  } else if (proseBuf.isNotEmpty()) {
    result.add(MarkdownSegment.Prose(proseBuf.toString().trimEnd('\n')))
  }
  return result
}

private fun formatInlineMarkdown(text: String, codePillBg: androidx.compose.ui.graphics.Color): AnnotatedString {
  return buildAnnotatedString {
    var i = 0
    while (i < text.length) {
      if (i + 1 < text.length && text[i] == '*' && text[i + 1] == '*') {
        val end = text.indexOf("**", i + 2)
        if (end != -1) {
          pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
          append(text.substring(i + 2, end))
          pop()
          i = end + 2
          continue
        }
      }
      if (text[i] == '`') {
        val end = text.indexOf('`', i + 1)
        if (end != -1) {
          pushStyle(
            SpanStyle(
              fontFamily = JetBrainsMono,
              background = codePillBg,
              fontSize = 12.5.sp,
            )
          )
          append(text.substring(i + 1, end))
          pop()
          i = end + 1
          continue
        }
      }
      append(text[i])
      i++
    }
  }
}
