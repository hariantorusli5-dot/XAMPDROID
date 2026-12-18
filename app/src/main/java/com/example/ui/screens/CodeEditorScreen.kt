package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SeedDefaults
import com.example.engine.PhpAndSqlEngine
import com.example.model.CodeSnippet
import com.example.ui.components.formatBytes
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@Composable
fun CodeEditorScreen(
  state: DroidXamppUiState,
  onSelectTab: (String) -> Unit,
  onCloseTab: (String) -> Unit,
  onTextChange: (String, Int) -> Unit,
  onCursorChange: (Int) -> Unit,
  onSave: () -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  onToggleFindBar: () -> Unit,
  onFindQueryChange: (String) -> Unit,
  onReplaceQueryChange: (String) -> Unit,
  onReplaceFirst: () -> Unit,
  onReplaceAll: () -> Unit,
  onToggleWrap: () -> Unit,
  onChangeFontSize: (Float) -> Unit,
  onInsertSnippet: (CodeSnippet) -> Unit,
  onFormatJson: () -> Unit,
  onRunPreview: () -> Unit,
  onOpenStarterFile: () -> Unit,
  onAskAiAboutCode: (String) -> Unit,
) {
  val colors = DroidXamppColors.current
  val activePath = state.activeEditorTab
  val activeNode = activePath?.let { state.fs[it] }
  val activeContent =
    if (activePath != null) {
      state.unsavedBuffers[activePath] ?: activeNode?.content.orEmpty()
    } else ""

  var snippetMenuOpen by remember { mutableStateOf(false) }

  var textFieldValue by remember(activePath) {
    mutableStateOf(TextFieldValue(text = activeContent, selection = TextRange(0)))
  }

  LaunchedEffect(activeContent) {
    if (textFieldValue.text != activeContent) {
      val clamped = state.editorCursorOffset.coerceIn(0, activeContent.length)
      textFieldValue = TextFieldValue(text = activeContent, selection = TextRange(clamped))
    }
  }

  Column(modifier = Modifier.fillMaxSize().background(colors.codeBg)) {
    // Open Tabs Strip
    Surface(color = MaterialTheme.colorScheme.surface) {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (state.openTabs.isEmpty()) {
          Text(
            text = "Tidak ada tab terbuka",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
          )
        } else {
          state.openTabs.forEach { path ->
            val name = path.substringAfterLast('/')
            val isActive = path == activePath
            val isDirty =
              state.unsavedBuffers.containsKey(path) &&
                state.unsavedBuffers[path] != state.fs[path]?.content
            Row(
              modifier =
                Modifier
                  .clickable { onSelectTab(path) }
                  .background(if (isActive) colors.codeBg else Color.Transparent)
                  .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              if (isDirty) {
                Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.warning))
              }
              Text(
                text = name,
                fontFamily = JetBrainsMono,
                fontSize = 12.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                color = if (isActive) MaterialTheme.colorScheme.primary else colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              IconButton(onClick = { onCloseTab(path) }) {
                Icon(
                  Icons.Rounded.Close,
                  contentDescription = "Tutup tab $name",
                  tint = colors.textSoft,
                  modifier = Modifier.size(16.dp),
                )
              }
            }
          }
        }
      }
    }
    HorizontalDivider(color = colors.border)

    // Editor Toolbar
    Surface(color = MaterialTheme.colorScheme.surface) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = onSave,
          enabled = activeNode != null,
          modifier = Modifier.testTag("save_file_button"),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Simpan", style = MaterialTheme.typography.labelMedium)
        }
        IconButton(onClick = onUndo, enabled = activeNode != null) {
          Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
        }
        IconButton(onClick = onRedo, enabled = activeNode != null) {
          Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
        }
        IconButton(onClick = onToggleFindBar, enabled = activeNode != null) {
          Icon(Icons.Rounded.FindReplace, contentDescription = "Cari dan Ganti")
        }
        OutlinedButton(
          onClick = onToggleWrap,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.WrapText, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (state.prefs.wordWrap) "Wrap: On" else "Wrap: Off", style = MaterialTheme.typography.labelMedium)
        }
        OutlinedButton(
          onClick = { onChangeFontSize(-1f) },
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("A-", style = MaterialTheme.typography.labelMedium)
        }
        OutlinedButton(
          onClick = { onChangeFontSize(1f) },
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("A+", style = MaterialTheme.typography.labelMedium)
        }
        Box {
          FilledTonalButton(
            onClick = { snippetMenuOpen = true },
            enabled = activeNode != null,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Snippet", style = MaterialTheme.typography.labelMedium)
          }
          DropdownMenu(
            expanded = snippetMenuOpen,
            onDismissRequest = { snippetMenuOpen = false },
          ) {
            CodeSnippet.entries.forEach { snip ->
              DropdownMenuItem(
                text = { Text(snip.label) },
                onClick = {
                  onInsertSnippet(snip)
                  snippetMenuOpen = false
                },
              )
            }
          }
        }
        OutlinedButton(
          onClick = onFormatJson,
          enabled = activeNode != null,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Format", style = MaterialTheme.typography.labelMedium)
        }
        Button(
          onClick = onRunPreview,
          enabled = activeNode != null,
          modifier = Modifier.testTag("run_preview_button"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.successBg,
              contentColor = colors.success,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Preview", style = MaterialTheme.typography.labelMedium)
        }
        FilledTonalButton(
          onClick = { activePath?.let(onAskAiAboutCode) },
          enabled = activeNode != null,
          modifier = Modifier.testTag("editor_ask_ai_button"),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Tanya AI", style = MaterialTheme.typography.labelMedium)
        }
      }
    }

    // Find & Replace Bar
    AnimatedVisibility(visible = state.findBarVisible) {
      Surface(color = colors.surface2) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedTextField(
              value = state.findQuery,
              onValueChange = onFindQueryChange,
              placeholder = { Text("Cari teks...") },
              singleLine = true,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(8.dp),
            )
            OutlinedTextField(
              value = state.replaceQuery,
              onValueChange = onReplaceQueryChange,
              placeholder = { Text("Ganti dengan...") },
              singleLine = true,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(8.dp),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = onReplaceFirst, shape = RoundedCornerShape(8.dp)) {
              Text("Ganti 1", style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(onClick = onReplaceAll, shape = RoundedCornerShape(8.dp)) {
              Text("Ganti Semua", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = onToggleFindBar, shape = RoundedCornerShape(8.dp)) {
              Text("Tutup", style = MaterialTheme.typography.labelMedium)
            }
          }
        }
      }
    }
    HorizontalDivider(color = colors.border)

    // Editor Stage
    if (activeNode == null || activePath == null) {
      Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.padding(24.dp),
        ) {
          Icon(
            Icons.Rounded.Code,
            contentDescription = null,
            tint = colors.textSoft,
            modifier = Modifier.size(48.dp),
          )
          Text(
            "Pilih file dari Manajer File untuk mulai mengedit.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textMuted,
          )
          FilledTonalButton(onClick = onOpenStarterFile) {
            Text("Buka /htdocs/index.html")
          }
        }
      }
    } else {
      val lang = SeedDefaults.detectLanguage(activePath)
      val fontSize = state.prefs.fontSizeSp.sp
      val lineHeight = (state.prefs.fontSizeSp * 1.55f).sp
      val lineCount = remember(textFieldValue.text) { textFieldValue.text.count { it == '\n' } + 1 }
      val gutterText =
        remember(lineCount) {
          (1..lineCount).joinToString("\n")
        }
      val vScroll = rememberScrollState()
      val hScroll = rememberScrollState()

      var cachedSource by remember(activePath, lang, colors) { mutableStateOf("") }
      var cachedAnnotated by remember(activePath, lang, colors) {
        mutableStateOf(PhpAndSqlEngine.highlightSyntax("", lang, colors))
      }
      val syntaxTransformation =
        remember(lang, colors) {
          VisualTransformation { text ->
            val raw = text.text
            if (raw != cachedSource) {
              cachedSource = raw
              cachedAnnotated = PhpAndSqlEngine.highlightSyntax(raw, lang, colors)
            }
            TransformedText(
              text = cachedAnnotated,
              offsetMapping = OffsetMapping.Identity,
            )
          }
        }

      Row(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(vScroll)) {
        // Single-node line numbers gutter for zero-lag scrolling & typing
        Box(
          modifier =
            Modifier
              .width(46.dp)
              .background(colors.gutterBg)
              .padding(vertical = 12.dp, horizontal = 6.dp),
          contentAlignment = Alignment.TopEnd,
        ) {
          Text(
            text = gutterText,
            fontFamily = JetBrainsMono,
            fontSize = fontSize,
            lineHeight = lineHeight,
            color = colors.textSoft,
            textAlign = TextAlign.End,
          )
        }

        // Code field
        val hMod =
          if (state.prefs.wordWrap) Modifier.weight(1f)
          else Modifier.weight(1f).horizontalScroll(hScroll)

        BasicTextField(
          value = textFieldValue,
          onValueChange = { next ->
            val oldText = textFieldValue.text
            textFieldValue = next
            if (next.text != oldText) {
              onTextChange(next.text, next.selection.start)
            } else {
              onCursorChange(next.selection.start)
            }
          },
          modifier = hMod.padding(12.dp).testTag("code_editor_input"),
          textStyle =
            TextStyle(
              fontFamily = JetBrainsMono,
              fontSize = fontSize,
              lineHeight = lineHeight,
              color = MaterialTheme.colorScheme.onSurface,
            ),
          cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
          visualTransformation = syntaxTransformation,
        )
      }

      // Status Bar
      val cursorPos = textFieldValue.selection.start.coerceIn(0, textFieldValue.text.length)
      val beforeCursor = textFieldValue.text.substring(0, cursorPos).split('\n')
      val curLine = beforeCursor.size
      val curCol = (beforeCursor.lastOrNull()?.length ?: 0) + 1
      val byteLen = textFieldValue.text.toByteArray(Charsets.UTF_8).size.toLong()

      HorizontalDivider(color = colors.border)
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Text(
          text = "$activePath • Brs $curLine, Kol $curCol • $lineCount baris",
          fontFamily = JetBrainsMono,
          fontSize = 11.sp,
          color = colors.textMuted,
        )
        Text(
          text = "${formatBytes(byteLen)} • UTF-8 • ${lang.label}",
          fontFamily = JetBrainsMono,
          fontSize = 11.sp,
          color = colors.textSoft,
        )
      }
    }
  }
}
