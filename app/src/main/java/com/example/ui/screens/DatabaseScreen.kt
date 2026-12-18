package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.SqlExecutionResult
import com.example.model.DbTable
import com.example.ui.components.IdeCard
import com.example.ui.theme.DroidXamppColors
import com.example.ui.theme.JetBrainsMono
import com.example.viewmodel.DroidXamppUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatabaseScreen(
  state: DroidXamppUiState,
  onStartMysql: () -> Unit,
  onOpenPhpMyAdmin: () -> Unit,
  onSelectDb: (String) -> Unit,
  onSelectTable: (String) -> Unit,
  onSetSqlTab: (Boolean) -> Unit,
  onCreateDb: (String) -> Unit,
  onDropDb: () -> Unit,
  onCreateTable: (String, String) -> Unit,
  onDropTable: () -> Unit,
  onTruncateTable: () -> Unit,
  onAddRow: (Map<String, String>) -> Unit,
  onUpdateRow: (Int, Map<String, String>) -> Unit,
  onDeleteRow: (Int) -> Unit,
  onImportSql: (Uri) -> Unit,
  onExportSql: (Uri) -> Unit,
  onSqlChange: (String) -> Unit,
  onRunSql: () -> Unit,
) {
  val colors = DroidXamppColors.current
  var dbMenuOpen by remember { mutableStateOf(false) }
  var tblMenuOpen by remember { mutableStateOf(false) }
  var showNewDbDialog by remember { mutableStateOf(false) }
  var showNewTableDialog by remember { mutableStateOf(false) }
  var showAddRowDialog by remember { mutableStateOf(false) }
  var editingRowPair by remember { mutableStateOf<Pair<Int, Map<String, String>>?>(null) }

  val importSqlLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onImportSql(uri)
    }

  val exportSqlLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/sql")) { uri ->
      if (uri != null) onExportSql(uri)
    }

  if (!state.isMysqlRunning) {
    Box(
      modifier = Modifier.fillMaxSize().padding(20.dp),
      contentAlignment = Alignment.Center,
    ) {
      IdeCard {
        Column(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Icon(
            Icons.Rounded.Storage,
            contentDescription = null,
            tint = colors.warning,
            modifier = Modifier.size(44.dp),
          )
          Text(
            "Mesin MySQL Mati",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          Text(
            "Nyalakan layanan MySQL / MariaDB Engine untuk membuka phpMyAdmin, mengelola tabel, dan menjalankan kueri SQL.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
          )
          Button(
            onClick = onStartMysql,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = colors.successBg,
                contentColor = colors.success,
              ),
          ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Nyalakan MySQL")
          }
        }
      }
    }
    return
  }

  val activeTbl: DbTable? = state.databases[state.activeDb]?.get(state.activeTable)
  val tableNames = state.databases[state.activeDb]?.keys?.toList().orEmpty()

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Database & Table Header Card
    IdeCard {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Mesin MySQL & phpMyAdmin",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
          Text(
            text = "MySQL 8.0 Compat • 127.0.0.1:${state.mysqlPort}",
            fontFamily = JetBrainsMono,
            fontSize = 11.5.sp,
            color = colors.success,
          )
        }
        Button(
          onClick = onOpenPhpMyAdmin,
          modifier = Modifier.testTag("db_open_phpmyadmin_button"),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.warningBg,
              contentColor = colors.warning,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(5.dp))
          Text("phpMyAdmin", style = MaterialTheme.typography.labelMedium)
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Box(modifier = Modifier.weight(1f)) {
          OutlinedButton(
            onClick = { dbMenuOpen = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(
              text = state.activeDb.ifBlank { "(Pilih DB)" },
              fontFamily = JetBrainsMono,
              fontSize = 12.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Pilih Database")
          }
          DropdownMenu(expanded = dbMenuOpen, onDismissRequest = { dbMenuOpen = false }) {
            state.databases.keys.forEach { dbName ->
              DropdownMenuItem(
                text = { Text(dbName, fontFamily = JetBrainsMono) },
                onClick = {
                  onSelectDb(dbName)
                  dbMenuOpen = false
                },
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f)) {
          OutlinedButton(
            onClick = { tblMenuOpen = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
          ) {
            Text(
              text = state.activeTable.ifBlank { "(Pilih Tabel)" },
              fontFamily = JetBrainsMono,
              fontSize = 12.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Pilih Tabel")
          }
          DropdownMenu(expanded = tblMenuOpen, onDismissRequest = { tblMenuOpen = false }) {
            tableNames.forEach { tName ->
              DropdownMenuItem(
                text = { Text(tName, fontFamily = JetBrainsMono) },
                onClick = {
                  onSelectTable(tName)
                  tblMenuOpen = false
                },
              )
            }
          }
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilledTonalButton(
          onClick = { showNewDbDialog = true },
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("+ Database", style = MaterialTheme.typography.labelMedium)
        }
        FilledTonalButton(
          onClick = { showNewTableDialog = true },
          enabled = state.activeDb.isNotBlank(),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("+ Tabel", style = MaterialTheme.typography.labelMedium)
        }
        FilledTonalButton(
          onClick = { importSqlLauncher.launch(arrayOf("*/*")) },
          modifier = Modifier.testTag("db_import_sql_button"),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Impor .sql", style = MaterialTheme.typography.labelMedium)
        }
        OutlinedButton(
          onClick = { exportSqlLauncher.launch("${state.activeDb.ifBlank { "database" }}.sql") },
          enabled = state.activeDb.isNotBlank(),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(Modifier.width(4.dp))
          Text("Ekspor .sql", style = MaterialTheme.typography.labelMedium)
        }
        Button(
          onClick = onTruncateTable,
          enabled = state.activeTable.isNotBlank(),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.warningBg,
              contentColor = colors.warning,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Kosongkan", style = MaterialTheme.typography.labelMedium)
        }
        Button(
          onClick = onDropTable,
          enabled = state.activeTable.isNotBlank(),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.dangerBg,
              contentColor = colors.danger,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Hapus Tabel", style = MaterialTheme.typography.labelMedium)
        }
        Button(
          onClick = onDropDb,
          enabled = state.activeDb.isNotBlank(),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = colors.dangerBg,
              contentColor = colors.danger,
            ),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          shape = RoundedCornerShape(8.dp),
        ) {
          Text("Hapus DB", style = MaterialTheme.typography.labelMedium)
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!state.dbSqlTabSelected) {
          Button(onClick = { onSetSqlTab(false) }, shape = RoundedCornerShape(8.dp)) {
            Text("Struktur & Data", style = MaterialTheme.typography.labelMedium)
          }
          OutlinedButton(onClick = { onSetSqlTab(true) }, shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Konsol SQL", style = MaterialTheme.typography.labelMedium)
          }
        } else {
          OutlinedButton(onClick = { onSetSqlTab(false) }, shape = RoundedCornerShape(8.dp)) {
            Text("Struktur & Data", style = MaterialTheme.typography.labelMedium)
          }
          Button(onClick = { onSetSqlTab(true) }, shape = RoundedCornerShape(8.dp)) {
            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Konsol SQL", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    }

    if (!state.dbSqlTabSelected) {
      // Browse Pane
      IdeCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              if (activeTbl != null) "${state.activeDb}.${state.activeTable} (${activeTbl.rows.size} baris)"
              else "Tidak ada tabel",
            style = MaterialTheme.typography.titleSmall,
            fontFamily = JetBrainsMono,
          )
          Button(
            onClick = { showAddRowDialog = true },
            enabled = activeTbl != null,
            colors =
              ButtonDefaults.buttonColors(
                containerColor = colors.successBg,
                contentColor = colors.success,
              ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Tambah Baris", style = MaterialTheme.typography.labelMedium)
          }
        }

        if (activeTbl == null) {
          Text(
            text = "Pilih atau buat tabel baru untuk melihat data.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSoft,
          )
        } else {
          DataGridTable(
            headers = activeTbl.columns,
            rows = activeTbl.rows.map { r -> activeTbl.columns.map { c -> r[c].orEmpty() } },
            onEditRow = { idx ->
              editingRowPair = idx to activeTbl.rows[idx]
            },
            onDeleteRow = onDeleteRow,
          )
        }
      }
    } else {
      // SQL Console Pane
      IdeCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Konsol SQL (MySQL)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Button(
            onClick = onRunSql,
            modifier = Modifier.testTag("run_sql_button"),
            shape = RoundedCornerShape(8.dp),
          ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Jalankan SQL", style = MaterialTheme.typography.labelMedium)
          }
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          val tbl = state.activeTable.ifBlank { "produk" }
          listOf(
            "SHOW DATABASES;" to "SHOW DATABASES",
            "SHOW TABLES;" to "SHOW TABLES",
            "DESCRIBE `$tbl`;" to "DESCRIBE",
            "SELECT VERSION();" to "VERSION()",
            "SELECT * FROM `$tbl`;" to "SELECT *",
            "INSERT INTO produk (id, nama, harga, stok) VALUES (4, 'Gula Aren', 45000, 12);" to "INSERT contoh",
          ).forEach { (query, label) ->
            OutlinedButton(
              onClick = { onSqlChange(query) },
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
              shape = RoundedCornerShape(8.dp),
            ) {
              Text(label, fontFamily = JetBrainsMono, fontSize = 11.sp)
            }
          }
        }

        OutlinedTextField(
          value = state.sqlQueryText,
          onValueChange = onSqlChange,
          placeholder = { Text("Contoh: SELECT * FROM produk WHERE harga > 50000;") },
          textStyle = TextStyle(fontFamily = JetBrainsMono, fontSize = 13.sp),
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("sql_query_input"),
          shape = RoundedCornerShape(10.dp),
        )

        when (val res = state.sqlResult) {
          null -> {
            Text(
              "Jalankan kueri SQL untuk melihat hasilnya.",
              style = MaterialTheme.typography.bodySmall,
              color = colors.textSoft,
            )
          }
          is SqlExecutionResult.TableResult -> {
            DataGridTable(headers = res.headers, rows = res.rows, onEditRow = null, onDeleteRow = null)
          }
          is SqlExecutionResult.MessageResult -> {
            Box(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.successBg)
                  .padding(12.dp),
            ) {
              Text(res.message, color = colors.success, style = MaterialTheme.typography.bodySmall)
            }
          }
          is SqlExecutionResult.ErrorResult -> {
            Box(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.dangerBg)
                  .padding(12.dp),
            ) {
              Text(res.error, color = colors.danger, style = MaterialTheme.typography.bodySmall)
            }
          }
        }
      }
    }
  }

  if (showNewDbDialog) {
    var dbName by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showNewDbDialog = false },
      title = { Text("Database Baru") },
      text = {
        OutlinedTextField(
          value = dbName,
          onValueChange = { dbName = it },
          label = { Text("Nama Database (misal: db_baru)") },
          singleLine = true,
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onCreateDb(dbName)
            showNewDbDialog = false
          }
        ) { Text("Buat") }
      },
      dismissButton = { TextButton(onClick = { showNewDbDialog = false }) { Text("Batal") } },
    )
  }

  if (showNewTableDialog) {
    var tblName by remember { mutableStateOf("") }
    var colsCsv by remember { mutableStateOf("id,nama,email") }
    AlertDialog(
      onDismissRequest = { showNewTableDialog = false },
      title = { Text("Tabel Baru") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = tblName,
            onValueChange = { tblName = it },
            label = { Text("Nama Tabel (misal: pelanggan)") },
            singleLine = true,
          )
          OutlinedTextField(
            value = colsCsv,
            onValueChange = { colsCsv = it },
            label = { Text("Kolom (pisahkan dengan koma)") },
            singleLine = true,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onCreateTable(tblName, colsCsv)
            showNewTableDialog = false
          }
        ) { Text("Buat") }
      },
      dismissButton = { TextButton(onClick = { showNewTableDialog = false }) { Text("Batal") } },
    )
  }

  if (showAddRowDialog && activeTbl != null) {
    val fieldValues = remember(activeTbl.columns) {
      mutableStateMapOf<String, String>().apply { activeTbl.columns.forEach { put(it, "") } }
    }
    AlertDialog(
      onDismissRequest = { showAddRowDialog = false },
      title = { Text("Tambah Baris ke ${state.activeTable}") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          activeTbl.columns.forEach { col ->
            OutlinedTextField(
              value = fieldValues[col].orEmpty(),
              onValueChange = { fieldValues[col] = it },
              label = { Text(col) },
              singleLine = true,
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onAddRow(fieldValues.toMap())
            showAddRowDialog = false
          }
        ) { Text("Simpan") }
      },
      dismissButton = { TextButton(onClick = { showAddRowDialog = false }) { Text("Batal") } },
    )
  }

  val editPair = editingRowPair
  if (editPair != null && activeTbl != null) {
    val (rowIdx, initialMap) = editPair
    val fieldValues = remember(rowIdx, activeTbl.columns) {
      mutableStateMapOf<String, String>().apply {
        activeTbl.columns.forEach { put(it, initialMap[it].orEmpty()) }
      }
    }
    AlertDialog(
      onDismissRequest = { editingRowPair = null },
      title = { Text("Ubah Baris #${rowIdx + 1}") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          activeTbl.columns.forEach { col ->
            OutlinedTextField(
              value = fieldValues[col].orEmpty(),
              onValueChange = { fieldValues[col] = it },
              label = { Text(col) },
              singleLine = true,
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            onUpdateRow(rowIdx, fieldValues.toMap())
            editingRowPair = null
          }
        ) { Text("Perbarui") }
      },
      dismissButton = { TextButton(onClick = { editingRowPair = null }) { Text("Batal") } },
    )
  }
}

@Composable
private fun DataGridTable(
  headers: List<String>,
  rows: List<List<String>>,
  onEditRow: ((Int) -> Unit)?,
  onDeleteRow: ((Int) -> Unit)?,
) {
  val colors = DroidXamppColors.current
  val hasActions = onEditRow != null || onDeleteRow != null
  Column(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
        .horizontalScroll(rememberScrollState()),
  ) {
    Row(modifier = Modifier.background(colors.surface2).padding(horizontal = 10.dp, vertical = 10.dp)) {
      headers.forEach { h ->
        Text(
          text = h,
          fontFamily = JetBrainsMono,
          fontWeight = FontWeight.Bold,
          fontSize = 12.sp,
          modifier = Modifier.width(120.dp).padding(end = 8.dp),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (hasActions) {
        Text(
          text = "Aksi",
          fontFamily = JetBrainsMono,
          fontWeight = FontWeight.Bold,
          fontSize = 12.sp,
          modifier = Modifier.width(96.dp),
        )
      }
    }
    HorizontalDivider(color = colors.border)

    if (rows.isEmpty()) {
      Text(
        text = "(Tabel kosong)",
        fontFamily = JetBrainsMono,
        fontSize = 12.sp,
        color = colors.textSoft,
        modifier = Modifier.padding(14.dp),
      )
    } else {
      rows.forEachIndexed { idx, row ->
        Row(
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          row.forEach { cell ->
            Text(
              text = cell,
              fontFamily = JetBrainsMono,
              fontSize = 12.sp,
              modifier = Modifier.width(120.dp).padding(end = 8.dp),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
          }
          if (hasActions) {
            Row(modifier = Modifier.width(96.dp)) {
              if (onEditRow != null) {
                IconButton(onClick = { onEditRow(idx) }) {
                  Icon(
                    Icons.Rounded.Edit,
                    contentDescription = "Ubah Baris",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
              if (onDeleteRow != null) {
                IconButton(onClick = { onDeleteRow(idx) }) {
                  Icon(
                    Icons.Rounded.Delete,
                    contentDescription = "Hapus Baris",
                    tint = colors.danger,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
        }
        if (idx < rows.lastIndex) HorizontalDivider(color = colors.border.copy(alpha = 0.5f))
      }
    }
  }
}
