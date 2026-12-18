package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardTab
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.TerminalLineKind
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(
  state: DroidXamppUiState,
  onInputChange: (String) -> Unit,
  onRunCommand: (String?) -> Unit,
  onClear: () -> Unit,
  onCancel: () -> Unit,
  onShowToast: (String) -> Unit,
) {
  val colors = DroidXamppColors.current
  val clipboard = LocalClipboardManager.current
  val keyboardController = LocalSoftwareKeyboardController.current
  val density = LocalDensity.current
  val isImeOpen =
    WindowInsets.ime.getBottom(density) > WindowInsets.navigationBars.getBottom(density)
  val inputFocusRequester = remember { FocusRequester() }
  val listState = rememberLazyListState()
  var historyIdx by remember { mutableIntStateOf(-1) }
  var showLibraryCatalog by remember { mutableStateOf(false) }
  var showOllamaDialog by remember { mutableStateOf(false) }

  fun focusTerminalInput() {
    runCatching { inputFocusRequester.requestFocus() }
    keyboardController?.show()
  }

  fun navigateHistoryUp() {
    if (state.terminalHistory.isNotEmpty()) {
      val nextIdx =
        if (historyIdx == -1) state.terminalHistory.lastIndex
        else (historyIdx - 1).coerceAtLeast(0)
      historyIdx = nextIdx
      onInputChange(state.terminalHistory[nextIdx])
    }
  }

  fun navigateHistoryDown() {
    if (state.terminalHistory.isNotEmpty() && historyIdx >= 0) {
      if (historyIdx < state.terminalHistory.lastIndex) {
        historyIdx += 1
        onInputChange(state.terminalHistory[historyIdx])
      } else {
        historyIdx = -1
        onInputChange("")
      }
    }
  }

  fun autocompleteInput() {
    val cur = state.terminalCommandInput
    val trimmed = cur.trimStart()
    val commands =
      listOf(
        "ollama install",
        "ollama pull qwen2.5-coder:3b",
        "ollama list",
        "ollama ps",
        "ollama run ",
        "ollama host ",
        "ollama status",
        "npm install ",
        "npm list",
        "composer require ",
        "pkg install ollama",
        "pkg list",
        "php -v",
        "mysql -e \"SHOW TABLES;\"",
        "sync-device",
        "clear",
        "help",
      )
    if (!trimmed.contains(' ')) {
      val hit = commands.firstOrNull { it.startsWith(trimmed, ignoreCase = true) && it != trimmed }
      if (hit != null) {
        onInputChange(hit)
        return
      }
    }
    val lastToken = trimmed.substringAfterLast(' ', "")
    if (lastToken.isNotEmpty()) {
      val cwdPrefix = if (state.terminalCwd == "/") "/" else "${state.terminalCwd.trimEnd('/')}/"
      val matchName =
        state.fs.keys
          .asSequence()
          .filter { it.startsWith(cwdPrefix) }
          .map { it.removePrefix(cwdPrefix).substringBefore('/') }
          .distinct()
          .firstOrNull { it.startsWith(lastToken, ignoreCase = true) }
      if (matchName != null) {
        val prefix = cur.dropLast(lastToken.length)
        onInputChange(prefix + matchName)
      }
    }
  }

  LaunchedEffect(state.terminalLines.size) {
    if (state.terminalLines.isNotEmpty()) {
      listState.animateScrollToItem(state.terminalLines.lastIndex)
    }
  }

  Column(
    modifier = Modifier.fillMaxSize().imePadding(),
  ) {
    // Compact header toolbar
    Surface(color = MaterialTheme.colorScheme.surface) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              Icons.Rounded.Terminal,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Terminal",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${state.terminalCwd} • ollama / npm / sh",
                fontFamily = JetBrainsMono,
                fontSize = 11.sp,
                color = colors.success,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
              onClick = { showOllamaDialog = true },
              modifier = Modifier.testTag("terminal_ollama_button"),
              contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text("Ollama", style = MaterialTheme.typography.labelMedium)
            }
            FilledTonalButton(
              onClick = { showLibraryCatalog = true },
              modifier = Modifier.testTag("terminal_library_catalog_button"),
              contentPadding = PaddingValues(horizontal = 9.dp, vertical = 6.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Icon(Icons.Rounded.DownloadForOffline, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text("Library", style = MaterialTheme.typography.labelMedium)
            }
            IconButton(
              onClick = {
                val allText = state.terminalLines.joinToString("\n") { it.text }
                clipboard.setText(AnnotatedString(allText))
                onShowToast("Output terminal disalin.")
              },
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Output Terminal")
            }
            IconButton(onClick = onClear) {
              Icon(Icons.Rounded.DeleteSweep, contentDescription = "Bersihkan Terminal")
            }
          }
        }

        // Collapse quick chips while typing so terminal output & input box keep full visibility
        AnimatedVisibility(visible = !isImeOpen) {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf(
              "ollama install" to "ollama install",
              "ollama list" to "ollama list",
              "help" to "help",
              "ls -la" to "ls -la",
              "pkg list" to "pkg list",
              "npm list" to "npm list",
              "composer show" to "composer show",
              "php -v" to "php -v",
              "mysql -e \"SHOW TABLES;\"" to "mysql tables",
              "sync-device" to "sync-device",
            ).forEach { (cmd, label) ->
              AssistChip(
                onClick = {
                  onRunCommand(cmd)
                  focusTerminalInput()
                },
                enabled = !state.terminalIsRunning,
                label = { Text(label, fontFamily = JetBrainsMono, fontSize = 11.sp) },
              )
            }
          }
        }
      }
    }
    HorizontalDivider(color = colors.border)

    // Scrollable terminal console output (the ONLY weight(1f) child so the input bar can never be clipped)
    Box(
      modifier =
        Modifier
          .weight(1f)
          .fillMaxWidth()
          .background(colors.codeBg)
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
          ) {
            focusTerminalInput()
          },
    ) {
      SelectionContainer(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
      ) {
        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxSize().testTag("terminal_output_list"),
          verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          items(items = state.terminalLines, key = { it.id }) { line ->
            val textColor =
              when (line.kind) {
                TerminalLineKind.COMMAND -> MaterialTheme.colorScheme.primary
                TerminalLineKind.STDERR -> colors.danger
                TerminalLineKind.SUCCESS -> colors.success
                TerminalLineKind.INFO -> colors.info
                TerminalLineKind.STDOUT -> MaterialTheme.colorScheme.onSurface
              }
            Text(
              text = line.text,
              fontFamily = JetBrainsMono,
              fontSize = 12.sp,
              lineHeight = 17.sp,
              fontWeight = if (line.kind == TerminalLineKind.COMMAND) FontWeight.SemiBold else FontWeight.Normal,
              color = textColor,
            )
          }
        }
      }
    }

    HorizontalDivider(color = colors.border)

    // Fixed bottom area: accessory keys + prominent OutlinedTextField command box
    Surface(color = MaterialTheme.colorScheme.surface) {
      Column(modifier = Modifier.fillMaxWidth()) {
        // Slim accessory keys row
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          IconButton(onClick = { focusTerminalInput() }) {
            Icon(Icons.Rounded.Keyboard, contentDescription = "Fokus Input Terminal")
          }
          IconButton(
            onClick = {
              autocompleteInput()
              focusTerminalInput()
            },
          ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardTab, contentDescription = "Autocomplete Tab")
          }
          IconButton(
            onClick = {
              navigateHistoryUp()
              focusTerminalInput()
            },
            enabled = state.terminalHistory.isNotEmpty(),
          ) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Riwayat Sebelumnya")
          }
          IconButton(
            onClick = {
              navigateHistoryDown()
              focusTerminalInput()
            },
            enabled = historyIdx >= 0,
          ) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Riwayat Berikutnya")
          }
          IconButton(
            onClick = {
              val clip = clipboard.getText()?.text.orEmpty()
              if (clip.isNotBlank()) {
                onInputChange(state.terminalCommandInput + clip.replace("\r\n", " && ").replace("\n", " && "))
                focusTerminalInput()
              } else {
                onShowToast("Clipboard kosong.")
              }
            },
          ) {
            Icon(Icons.Rounded.ContentPaste, contentDescription = "Tempel Perintah")
          }
          listOf("|", "&&", "/").forEach { sym ->
            Surface(
              onClick = {
                onInputChange(state.terminalCommandInput + sym)
                focusTerminalInput()
              },
              color = colors.surface2,
              shape = RoundedCornerShape(8.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, colors.border),
              modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
              Box(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
              ) {
                Text(sym, fontFamily = JetBrainsMono, fontSize = 12.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
        }

        // Unmistakable, pinned command input row directly above the keyboard
        Row(
          modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = state.terminalCommandInput,
            onValueChange = { raw ->
              historyIdx = -1
              if (raw.endsWith("\n") && !raw.dropLast(1).contains('\n')) {
                val clean = raw.dropLast(1)
                onInputChange(clean)
                if (!state.terminalIsRunning && clean.isNotBlank()) {
                  onRunCommand(clean)
                  onInputChange("")
                }
              } else {
                onInputChange(raw.replace("\r\n", " && ").replace("\n", " && "))
              }
            },
            enabled = true,
            singleLine = true,
            prefix = {
              Text(
                text = "$ ",
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = colors.success,
              )
            },
            placeholder = {
              Text(
                text = "Ketik perintah (ollama install, ls, npm...)",
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            },
            textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.5.sp),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.codeBg,
                unfocusedContainerColor = colors.codeBg,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = colors.border,
              ),
            keyboardOptions =
              KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Send,
              ),
            keyboardActions =
              KeyboardActions(
                onSend = {
                  if (!state.terminalIsRunning) onRunCommand(null)
                },
              ),
            shape = RoundedCornerShape(10.dp),
            modifier =
              Modifier
                .weight(1f)
                .focusRequester(inputFocusRequester)
                .onPreviewKeyEvent { event ->
                  if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                      Key.Enter, Key.NumPadEnter -> {
                        if (!state.terminalIsRunning) onRunCommand(null)
                        true
                      }
                      Key.DirectionUp -> {
                        navigateHistoryUp()
                        true
                      }
                      Key.DirectionDown -> {
                        navigateHistoryDown()
                        true
                      }
                      Key.Tab -> {
                        autocompleteInput()
                        true
                      }
                      else -> false
                    }
                  } else {
                    false
                  }
                }
                .testTag("terminal_command_input"),
          )

          if (state.terminalIsRunning) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Button(
              onClick = onCancel,
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = colors.dangerBg,
                  contentColor = colors.danger,
                ),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.testTag("terminal_cancel_button"),
            ) {
              Icon(Icons.Rounded.Stop, contentDescription = "Hentikan Proses", modifier = Modifier.size(18.dp))
            }
          } else {
            Button(
              onClick = { onRunCommand(null) },
              modifier = Modifier.testTag("terminal_run_button"),
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
              shape = RoundedCornerShape(10.dp),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Jalankan Perintah", modifier = Modifier.size(18.dp))
            }
          }
        }
      }
    }
  }

  if (showOllamaDialog) {
    var hostDraft by remember(state.prefs.ollamaBaseUrl) { mutableStateOf(state.prefs.ollamaBaseUrl) }
    var customModelDraft by remember { mutableStateOf("qwen2.5-coder:3b") }

    AlertDialog(
      onDismissRequest = { showOllamaDialog = false },
      title = { Text("Instalasi & Model Ollama di Terminal") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Text(
            text = "Aktifkan bridge Ollama di Terminal dan tarik model AI open-weight langsung ke server Ollama lokal Anda (gratis tanpa kuota).",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )

          OutlinedTextField(
            value = hostDraft,
            onValueChange = { hostDraft = it },
            label = { Text("Alamat Host Ollama (OLLAMA_HOST)") },
            singleLine = true,
            textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.5.sp),
            modifier = Modifier.fillMaxWidth().testTag("terminal_ollama_host_input"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AssistChip(
              onClick = { hostDraft = "http://10.0.2.2:11434" },
              label = { Text("10.0.2.2:11434 (PC)", fontSize = 11.sp) },
            )
            AssistChip(
              onClick = { hostDraft = "http://127.0.0.1:11434" },
              label = { Text("127.0.0.1:11434 (HP)", fontSize = 11.sp) },
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
              onClick = {
                showOllamaDialog = false
                onRunCommand("ollama host ${hostDraft.trim()}")
              },
              modifier = Modifier.weight(1f),
            ) {
              Text("Set & Uji Host", fontSize = 12.sp)
            }
            Button(
              onClick = {
                showOllamaDialog = false
                onRunCommand("ollama install")
              },
              modifier = Modifier.weight(1f).testTag("terminal_ollama_install_button"),
            ) {
              Text("Install Ollama", fontSize = 12.sp)
            }
          }

          HorizontalDivider(color = colors.border)

          Text(
            text = "Tarik Model Gratis Populer (ollama pull):",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf(
              "qwen2.5-coder:1.5b" to "Qwen2.5 Coder 1.5B",
              "qwen2.5-coder:3b" to "Qwen2.5 Coder 3B",
              "qwen2.5-coder:7b" to "Qwen2.5 Coder 7B",
              "llama3.2:3b" to "Llama 3.2 3B",
              "deepseek-r1:1.5b" to "DeepSeek R1 1.5B",
              "gemma3:4b" to "Gemma 3 4B",
            ).forEach { (modelTag, label) ->
              FilledTonalButton(
                onClick = {
                  showOllamaDialog = false
                  onRunCommand("ollama pull $modelTag")
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(label, fontFamily = JetBrainsMono, fontSize = 11.sp)
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = customModelDraft,
              onValueChange = { customModelDraft = it },
              label = { Text("Model kustom") },
              singleLine = true,
              textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.sp),
              modifier = Modifier.weight(1f),
            )
            Button(
              onClick = {
                val m = customModelDraft.trim()
                if (m.isNotEmpty()) {
                  showOllamaDialog = false
                  onRunCommand("ollama pull $m")
                }
              },
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
            ) {
              Text("Pull", fontSize = 12.sp)
            }
          }

          Spacer(Modifier.height(2.dp))
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            AssistChip(
              onClick = {
                showOllamaDialog = false
                onRunCommand("ollama list")
              },
              label = { Text("ollama list", fontFamily = JetBrainsMono, fontSize = 11.sp) },
            )
            AssistChip(
              onClick = {
                showOllamaDialog = false
                onRunCommand("ollama ps")
              },
              label = { Text("ollama ps", fontFamily = JetBrainsMono, fontSize = 11.sp) },
            )
            AssistChip(
              onClick = {
                showOllamaDialog = false
                onRunCommand("npm install ollama")
              },
              label = { Text("npm install ollama", fontFamily = JetBrainsMono, fontSize = 11.sp) },
            )
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showOllamaDialog = false }) { Text("Tutup") }
      },
    )
  }

  if (showLibraryCatalog) {
    AlertDialog(
      onDismissRequest = { showLibraryCatalog = false },
      title = { Text("Pasang Library Web & PHP") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = "Unduh library asli langsung dari npmjs.org & Packagist ke /htdocs/node_modules atau /htdocs/vendor.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            listOf(
              "npm install axios" to "Axios (JS)",
              "npm install bootstrap" to "Bootstrap 5",
              "npm install @tailwindcss/browser" to "Tailwind CSS",
              "npm install jquery" to "jQuery",
              "npm install chart.js" to "Chart.js",
              "npm install alpinejs" to "Alpine.js",
              "npm install ollama" to "Ollama JS SDK",
              "composer require monolog/monolog" to "Monolog (PHP)",
              "composer require phpmailer/phpmailer" to "PHPMailer (PHP)",
            ).forEach { (cmd, label) ->
              FilledTonalButton(
                onClick = {
                  showLibraryCatalog = false
                  onRunCommand(cmd)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
              ) {
                Text(label, fontFamily = JetBrainsMono, fontSize = 11.5.sp)
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showLibraryCatalog = false }) { Text("Tutup") }
      },
    )
  }
}
