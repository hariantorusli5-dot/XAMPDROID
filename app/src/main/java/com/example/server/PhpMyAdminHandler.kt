package com.example.server

import com.example.data.LocalSqlDatabaseManager
import com.example.engine.SqlExecutionResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * Embedded phpMyAdmin web application and JSON API served directly on `/phpmyadmin`
 * by [LocalHttpServer]. Backed by [LocalSqlDatabaseManager].
 */
class PhpMyAdminHandler(
  private val sqlDbManager: LocalSqlDatabaseManager,
  private val isMysqlRunningProvider: () -> Boolean,
  private val mysqlPortProvider: () -> Int,
  private val onDatabaseMutated: () -> Unit,
) {

  fun handle(ctx: HttpRequestContext): HttpResponsePayload? {
    val path = ctx.path.lowercase()
    if (path != "/phpmyadmin" && !path.startsWith("/phpmyadmin/")) return null

    if (ctx.method == "OPTIONS") {
      return HttpResponsePayload(
        204,
        "No Content",
        "text/plain",
        ByteArray(0),
        extraHeaders = mapOf("Access-Control-Allow-Methods" to "GET, POST, OPTIONS", "Access-Control-Allow-Headers" to "Content-Type"),
      )
    }

    if (path.startsWith("/phpmyadmin/api/")) {
      return handleApi(path, ctx)
    }

    return htmlResponse(renderPhpMyAdminPage())
  }

  private fun handleApi(path: String, ctx: HttpRequestContext): HttpResponsePayload {
    if (!isMysqlRunningProvider()) {
      return jsonResponse(
        503,
        JSONObject().apply {
          put("ok", false)
          put("error", "#2002 - Server MySQL pada port ${mysqlPortProvider()} sedang mati. Nyalakan layanan MySQL di Kontrol Server.")
        },
      )
    }

    return try {
      val bodyJson =
        if (ctx.bodyText.isNotBlank() && ctx.bodyText.trimStart().startsWith("{")) {
          JSONObject(ctx.bodyText)
        } else JSONObject()

      when (path) {
        "/phpmyadmin/api/status" -> {
          val dbsObj = JSONObject()
          sqlDbManager.listDatabases().forEach { dbName ->
            val tblArr = JSONArray()
            sqlDbManager.listTables(dbName).forEach { tbl ->
              val count = sqlDbManager.readTable(dbName, tbl).rows.size
              tblArr.put(
                JSONObject().apply {
                  put("name", tbl)
                  put("rows", count)
                }
              )
            }
            dbsObj.put(dbName, tblArr)
          }
          jsonResponse(
            200,
            JSONObject().apply {
              put("ok", true)
              put("mysqlVersion", "8.0.36-DroidXAMPP-MySQL")
              put("mysqlPort", mysqlPortProvider())
              put("databases", dbsObj)
            },
          )
        }

        "/phpmyadmin/api/table" -> {
          val db = ctx.queryParams["db"].orEmpty()
          val table = ctx.queryParams["table"].orEmpty()
          val schema = sqlDbManager.describeTable(db, table)
          val data = sqlDbManager.readTable(db, table)

          val schemaArr = JSONArray()
          schema.forEach { col ->
            schemaArr.put(
              JSONObject().apply {
                put("field", col.field)
                put("type", col.type)
                put("nullable", col.nullable)
                put("key", col.key)
                put("default", col.defaultVal)
                put("extra", col.extra)
              }
            )
          }

          val rowsArr = JSONArray()
          data.rows.forEach { row ->
            val arr = JSONArray()
            data.columns.forEach { col -> arr.put(row[col].orEmpty()) }
            rowsArr.put(arr)
          }

          jsonResponse(
            200,
            JSONObject().apply {
              put("ok", true)
              put("db", db)
              put("table", table)
              put("columns", JSONArray(data.columns))
              put("schema", schemaArr)
              put("rows", rowsArr)
            },
          )
        }

        "/phpmyadmin/api/sql" -> {
          val db = bodyJson.optString("db", ctx.queryParams["db"].orEmpty())
          val sql = bodyJson.optString("sql", "")
          val report = sqlDbManager.executeScript(sql, db)
          if (report.mutated) onDatabaseMutated()

          val resp = JSONObject().apply {
            put("activeDb", report.activeDbAfter)
            put("statementsExecuted", report.statementsExecuted)
          }
          when (val r = report.lastResult) {
            is SqlExecutionResult.TableResult -> {
              resp.put("ok", true)
              resp.put("kind", "table")
              resp.put("headers", JSONArray(r.headers))
              resp.put("rows", JSONArray().apply { r.rows.forEach { put(JSONArray(it)) } })
            }
            is SqlExecutionResult.MessageResult -> {
              resp.put("ok", true)
              resp.put("kind", "message")
              resp.put("message", r.message)
            }
            is SqlExecutionResult.ErrorResult -> {
              resp.put("ok", false)
              resp.put("kind", "error")
              resp.put("error", r.error)
            }
          }
          jsonResponse(200, resp)
        }

        "/phpmyadmin/api/create-db" -> {
          val name = bodyJson.optString("name", "")
          val res = sqlDbManager.createDatabase(name)
          res.fold(
            onSuccess = { created ->
              onDatabaseMutated()
              jsonResponse(200, JSONObject().put("ok", true).put("db", created))
            },
            onFailure = { err ->
              jsonResponse(400, JSONObject().put("ok", false).put("error", err.message ?: "Gagal membuat database."))
            },
          )
        }

        "/phpmyadmin/api/drop-db" -> {
          val name = bodyJson.optString("db", "")
          val res = sqlDbManager.dropDatabase(name)
          res.fold(
            onSuccess = {
              onDatabaseMutated()
              jsonResponse(200, JSONObject().put("ok", true))
            },
            onFailure = { err ->
              jsonResponse(400, JSONObject().put("ok", false).put("error", err.message ?: "Gagal menghapus database."))
            },
          )
        }

        "/phpmyadmin/api/create-table" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          val colsArr = bodyJson.optJSONArray("columns") ?: JSONArray()
          val cols = mutableListOf<Triple<String, String, Boolean>>()
          for (i in 0 until colsArr.length()) {
            val c = colsArr.optJSONObject(i) ?: continue
            cols.add(Triple(c.optString("name"), c.optString("type", "TEXT"), c.optBoolean("pk", false)))
          }
          val res = sqlDbManager.createTableTyped(db, table, cols)
          res.fold(
            onSuccess = { created ->
              onDatabaseMutated()
              jsonResponse(200, JSONObject().put("ok", true).put("table", created))
            },
            onFailure = { err ->
              jsonResponse(400, JSONObject().put("ok", false).put("error", err.message ?: "Gagal membuat tabel."))
            },
          )
        }

        "/phpmyadmin/api/drop-table" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          sqlDbManager.dropTable(db, table)
          onDatabaseMutated()
          jsonResponse(200, JSONObject().put("ok", true))
        }

        "/phpmyadmin/api/truncate-table" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          sqlDbManager.truncateTable(db, table)
          onDatabaseMutated()
          jsonResponse(200, JSONObject().put("ok", true))
        }

        "/phpmyadmin/api/insert-row" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          val valuesObj = bodyJson.optJSONObject("values") ?: JSONObject()
          val map = linkedMapOf<String, String>()
          val keys = valuesObj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            map[k] = valuesObj.optString(k, "")
          }
          sqlDbManager.insertRow(db, table, map)
          onDatabaseMutated()
          jsonResponse(200, JSONObject().put("ok", true))
        }

        "/phpmyadmin/api/update-row" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          val rowIndex = bodyJson.optInt("rowIndex", -1)
          val valuesObj = bodyJson.optJSONObject("values") ?: JSONObject()
          val map = linkedMapOf<String, String>()
          val keys = valuesObj.keys()
          while (keys.hasNext()) {
            val k = keys.next()
            map[k] = valuesObj.optString(k, "")
          }
          sqlDbManager.updateRowAt(db, table, rowIndex, map)
          onDatabaseMutated()
          jsonResponse(200, JSONObject().put("ok", true))
        }

        "/phpmyadmin/api/delete-row" -> {
          val db = bodyJson.optString("db", "")
          val table = bodyJson.optString("table", "")
          val rowIndex = bodyJson.optInt("rowIndex", -1)
          sqlDbManager.deleteRowAt(db, table, rowIndex)
          onDatabaseMutated()
          jsonResponse(200, JSONObject().put("ok", true))
        }

        "/phpmyadmin/api/export" -> {
          val db = ctx.queryParams["db"].orEmpty()
          val sqlDump = sqlDbManager.exportDatabaseSql(db)
          HttpResponsePayload(
            statusCode = 200,
            statusText = "OK",
            contentType = "application/sql; charset=utf-8",
            body = sqlDump.toByteArray(Charsets.UTF_8),
            extraHeaders = mapOf("Content-Disposition" to "attachment; filename=\"$db.sql\""),
          )
        }

        "/phpmyadmin/api/import" -> {
          val db = bodyJson.optString("db", "")
          val script = bodyJson.optString("sql", "")
          val report = sqlDbManager.importSqlScript(script, db)
          if (report.mutated) onDatabaseMutated()
          when (val r = report.lastResult) {
            is SqlExecutionResult.ErrorResult ->
              jsonResponse(400, JSONObject().put("ok", false).put("error", r.error))
            else ->
              jsonResponse(
                200,
                JSONObject()
                  .put("ok", true)
                  .put("statementsExecuted", report.statementsExecuted)
                  .put("activeDb", report.activeDbAfter),
              )
          }
        }

        else -> jsonResponse(404, JSONObject().put("ok", false).put("error", "Endpoint tidak ditemukan."))
      }
    } catch (e: Exception) {
      jsonResponse(500, JSONObject().put("ok", false).put("error", e.message ?: "Terjadi kesalahan server."))
    }
  }

  private fun jsonResponse(status: Int, obj: JSONObject): HttpResponsePayload {
    val text = when (status) {
      200 -> "OK"
      400 -> "Bad Request"
      404 -> "Not Found"
      503 -> "Service Unavailable"
      else -> "Internal Server Error"
    }
    return HttpResponsePayload(
      statusCode = status,
      statusText = text,
      contentType = "application/json; charset=utf-8",
      body = obj.toString().toByteArray(Charsets.UTF_8),
    )
  }

  private fun htmlResponse(html: String): HttpResponsePayload =
    HttpResponsePayload(
      statusCode = 200,
      statusText = "OK",
      contentType = "text/html; charset=utf-8",
      body = html.toByteArray(Charsets.UTF_8),
    )

  private fun renderPhpMyAdminPage(): String {
    val mysqlRunning = isMysqlRunningProvider()
    val port = mysqlPortProvider()
    if (!mysqlRunning) {
      return """<!DOCTYPE html>
<html lang="id">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>phpMyAdmin — Kesalahan #2002</title>
<style>
  body { font-family: system-ui, -apple-system, sans-serif; background: #0f1117; color: #e9ecf5; margin: 0; padding: 24px; display: grid; place-items: center; min-height: 100vh; }
  .box { max-width: 480px; width: 100%; background: #171a22; border: 1px solid #ff6b7a55; border-radius: 14px; padding: 24px; }
  .logo { font-weight: 800; font-size: 20px; margin-bottom: 12px; }
  .logo span { color: #f89c0e; }
  .err { background: rgba(255,107,122,0.14); color: #ff6b7a; padding: 12px 14px; border-radius: 10px; font-size: 13px; margin: 12px 0; }
  button { background: #4f7cff; color: #fff; border: none; padding: 10px 16px; border-radius: 8px; font-weight: 600; cursor: pointer; }
</style>
</head>
<body>
  <div class="box">
    <div class="logo">php<span>MyAdmin</span> <small style="font-size:12px;color:#98a2b8;">5.2 • DroidXAMPP</small></div>
    <div class="err"><b>#2002 - Tidak dapat terhubung ke server MySQL (127.0.0.1:$port)</b><br>Layanan MySQL / MariaDB Engine sedang mati.</div>
    <p style="font-size:13px;color:#98a2b8;">Nyalakan <b>MySQL / MariaDB Engine</b> dari Kontrol Server atau tab Database di aplikasi, lalu muat ulang halaman ini.</p>
    <button onclick="location.reload()">Coba Hubungkan Ulang</button>
  </div>
</body>
</html>"""
    }

    return """<!DOCTYPE html>
<html lang="id">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>phpMyAdmin — 127.0.0.1:$port</title>
<style>
  :root {
    --bg: #0f1117;
    --surface: #171a22;
    --surface-2: #1f232e;
    --border: #2e3445;
    --text: #e9ecf5;
    --muted: #98a2b8;
    --primary: #5b86ff;
    --pma-orange: #f89c0e;
    --success: #3ddc97;
    --danger: #ff6b7a;
    --mono: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { font-family: system-ui, -apple-system, sans-serif; background: var(--bg); color: var(--text); font-size: 13px; min-height: 100vh; display: flex; flex-direction: column; }
  header { background: var(--surface); border-bottom: 1px solid var(--border); padding: 10px 14px; display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
  .brand { font-size: 17px; font-weight: 800; letter-spacing: -0.3px; }
  .brand span { color: var(--pma-orange); }
  .server-pill { font-family: var(--mono); font-size: 11px; background: var(--surface-2); border: 1px solid var(--border); padding: 4px 10px; border-radius: 99px; color: var(--success); }
  .layout { display: flex; flex: 1; min-height: 0; }
  aside { width: 225px; background: var(--surface); border-right: 1px solid var(--border); padding: 12px; overflow-y: auto; flex-shrink: 0; }
  main { flex: 1; padding: 14px; overflow-y: auto; min-width: 0; }
  @media (max-width: 720px) {
    .layout { flex-direction: column; }
    aside { width: 100%; border-right: none; border-bottom: 1px solid var(--border); max-height: 220px; }
  }
  .btn { background: var(--primary); color: #fff; border: none; padding: 7px 12px; border-radius: 8px; font-weight: 600; font-size: 12px; cursor: pointer; display: inline-flex; align-items: center; gap: 5px; }
  .btn-ghost { background: var(--surface-2); color: var(--text); border: 1px solid var(--border); }
  .btn-danger { background: rgba(255,107,122,0.16); color: var(--danger); border: 1px solid rgba(255,107,122,0.35); }
  .btn-success { background: rgba(61,220,151,0.16); color: var(--success); border: 1px solid rgba(61,220,151,0.35); }
  .db-item { padding: 7px 8px; border-radius: 8px; cursor: pointer; font-weight: 600; display: flex; align-items: center; justify-content: space-between; margin-top: 4px; }
  .db-item:hover, .db-item.active { background: rgba(91,134,255,0.16); color: #8ab0ff; }
  .tbl-list { padding-left: 12px; margin-top: 2px; }
  .tbl-item { padding: 5px 8px; border-radius: 6px; cursor: pointer; font-family: var(--mono); font-size: 12px; color: var(--muted); display: flex; justify-content: space-between; }
  .tbl-item:hover, .tbl-item.active { background: var(--surface-2); color: var(--text); }
  .tabs { display: flex; gap: 6px; flex-wrap: wrap; border-bottom: 1px solid var(--border); padding-bottom: 10px; margin-bottom: 14px; }
  .tab { padding: 7px 12px; border-radius: 8px; background: var(--surface); border: 1px solid var(--border); color: var(--muted); font-weight: 600; cursor: pointer; font-size: 12px; }
  .tab.active { background: var(--primary); border-color: var(--primary); color: #fff; }
  .card { background: var(--surface); border: 1px solid var(--border); border-radius: 12px; padding: 14px; margin-bottom: 14px; }
  .card h3 { font-size: 14px; margin-bottom: 10px; }
  input, select, textarea { background: var(--surface-2); color: var(--text); border: 1px solid var(--border); border-radius: 8px; padding: 8px 10px; font-family: inherit; font-size: 12.5px; width: 100%; }
  textarea { font-family: var(--mono); min-height: 110px; }
  .table-wrap { overflow-x: auto; border: 1px solid var(--border); border-radius: 10px; }
  table { width: 100%; border-collapse: collapse; font-family: var(--mono); font-size: 12px; }
  th, td { padding: 8px 10px; border-bottom: 1px solid var(--border); text-align: left; white-space: nowrap; }
  th { background: var(--surface-2); color: var(--muted); font-weight: 700; }
  tr:hover td { background: rgba(255,255,255,0.02); }
  .alert { padding: 10px 12px; border-radius: 8px; margin-bottom: 12px; font-size: 12.5px; }
  .alert-ok { background: rgba(61,220,151,0.14); color: var(--success); border: 1px solid rgba(61,220,151,0.35); }
  .alert-err { background: rgba(255,107,122,0.14); color: var(--danger); border: 1px solid rgba(255,107,122,0.35); }
  .row-actions { display: flex; gap: 6px; }
  .grid-2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 10px; }
  .badge { font-family: var(--mono); font-size: 11px; padding: 2px 6px; border-radius: 6px; background: var(--surface-2); color: var(--muted); }
</style>
</head>
<body>
  <header>
    <div style="display:flex;align-items:center;gap:10px;">
      <div class="brand">php<span>MyAdmin</span></div>
      <span class="badge" id="crumb">Server: 127.0.0.1:$port</span>
    </div>
    <div style="display:flex;align-items:center;gap:8px;">
      <span class="server-pill" id="verPill">MySQL 8.0.36 • Port $port</span>
      <button class="btn btn-ghost" onclick="loadStatus()">Refresh</button>
    </div>
  </header>

  <div class="layout">
    <aside>
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
        <b style="font-size:12px;color:var(--muted);">DATABASE</b>
        <button class="btn btn-success" style="padding:4px 8px;font-size:11px;" onclick="switchTab('databases')">+ Baru</button>
      </div>
      <div id="sidebarTree">Memuat...</div>
    </aside>

    <main>
      <div class="tabs">
        <button class="tab" data-tab="databases" onclick="switchTab('databases')">Database</button>
        <button class="tab active" data-tab="browse" onclick="switchTab('browse')">Jelajahi (Browse)</button>
        <button class="tab" data-tab="structure" onclick="switchTab('structure')">Struktur</button>
        <button class="tab" data-tab="sql" onclick="switchTab('sql')">SQL</button>
        <button class="tab" data-tab="insert" onclick="switchTab('insert')">Sisipkan (Insert)</button>
        <button class="tab" data-tab="export" onclick="switchTab('export')">Ekspor (.sql)</button>
        <button class="tab" data-tab="import" onclick="switchTab('import')">Impor (.sql)</button>
        <button class="tab" data-tab="ops" onclick="switchTab('ops')">Operasi</button>
      </div>

      <div id="flash"></div>
      <div id="content">Memuat data MySQL...</div>
    </main>
  </div>

<script>
const state = {
  databases: {},
  activeDb: '',
  activeTable: '',
  tab: 'browse',
  tableData: null,
  editingRowIndex: null,
  sqlText: 'SELECT * FROM produk;',
  sqlResult: null
};

async function api(url, method='GET', body=null) {
  const opts = { method, headers: {} };
  if (body !== null) {
    opts.headers['Content-Type'] = 'application/json';
    opts.body = JSON.stringify(body);
  }
  const r = await fetch(url, opts);
  return await r.json();
}

function flash(msg, isErr=false) {
  const el = document.getElementById('flash');
  if (!msg) { el.innerHTML = ''; return; }
  el.innerHTML = '<div class="alert ' + (isErr ? 'alert-err' : 'alert-ok') + '">' + esc(msg) + '</div>';
}

function esc(s) {
  return String(s ?? '').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}

async function loadStatus() {
  const res = await api('/phpmyadmin/api/status');
  if (!res.ok) { flash(res.error || 'Gagal memuat status MySQL', true); return; }
  state.databases = res.databases || {};
  document.getElementById('verPill').textContent = res.mysqlVersion + ' • :' + res.mysqlPort;
  const dbNames = Object.keys(state.databases);
  if (!state.activeDb || !state.databases[state.activeDb]) {
    state.activeDb = dbNames[0] || '';
  }
  const tbls = (state.databases[state.activeDb] || []).map(t => t.name);
  if (!state.activeTable || !tbls.includes(state.activeTable)) {
    state.activeTable = tbls[0] || '';
  }
  renderSidebar();
  updateCrumb();
  if (state.activeDb && state.activeTable && (state.tab === 'browse' || state.tab === 'structure' || state.tab === 'insert')) {
    await loadTable();
  } else {
    renderMain();
  }
}

async function loadTable() {
  if (!state.activeDb || !state.activeTable) {
    state.tableData = null;
    renderMain();
    return;
  }
  const res = await api('/phpmyadmin/api/table?db=' + encodeURIComponent(state.activeDb) + '&table=' + encodeURIComponent(state.activeTable));
  if (res.ok) state.tableData = res;
  renderMain();
}

function updateCrumb() {
  let c = '127.0.0.1:$port';
  if (state.activeDb) c += ' » ' + state.activeDb;
  if (state.activeTable) c += ' » ' + state.activeTable;
  document.getElementById('crumb').textContent = c;
}

function renderSidebar() {
  const tree = document.getElementById('sidebarTree');
  const dbNames = Object.keys(state.databases);
  if (!dbNames.length) {
    tree.innerHTML = '<div style="color:var(--muted);font-size:12px;">Belum ada database.</div>';
    return;
  }
  tree.innerHTML = dbNames.map(db => {
    const tbls = state.databases[db] || [];
    const active = db === state.activeDb;
    let html = '<div class="db-item ' + (active ? 'active' : '') + '" onclick="selectDb(\'' + esc(db) + '\')">' +
      '<span>🗄️ ' + esc(db) + '</span><span class="badge">' + tbls.length + '</span></div>';
    if (active && tbls.length) {
      html += '<div class="tbl-list">' + tbls.map(t =>
        '<div class="tbl-item ' + (t.name === state.activeTable ? 'active' : '') + '" onclick="selectTable(\'' + esc(t.name) + '\')">' +
        '<span>📄 ' + esc(t.name) + '</span><span>' + t.rows + '</span></div>'
      ).join('') + '</div>';
    }
    return html;
  }).join('');
}

async function selectDb(db) {
  state.activeDb = db;
  const tbls = (state.databases[db] || []).map(t => t.name);
  state.activeTable = tbls[0] || '';
  state.editingRowIndex = null;
  if (state.activeTable) state.sqlText = 'SELECT * FROM `' + state.activeTable + '`;';
  renderSidebar();
  updateCrumb();
  await loadTable();
}

async function selectTable(tbl) {
  state.activeTable = tbl;
  state.editingRowIndex = null;
  state.sqlText = 'SELECT * FROM `' + tbl + '`;';
  if (state.tab === 'databases') state.tab = 'browse';
  setActiveTabButtons();
  renderSidebar();
  updateCrumb();
  await loadTable();
}

function switchTab(tab) {
  state.tab = tab;
  state.editingRowIndex = null;
  flash('');
  setActiveTabButtons();
  if ((tab === 'browse' || tab === 'structure' || tab === 'insert') && state.activeTable) {
    loadTable();
  } else {
    renderMain();
  }
}

function setActiveTabButtons() {
  document.querySelectorAll('.tab').forEach(btn => {
    btn.classList.toggle('active', btn.dataset.tab === state.tab);
  });
}

function renderMain() {
  const el = document.getElementById('content');
  switch (state.tab) {
    case 'databases': renderDatabasesTab(el); break;
    case 'browse': renderBrowseTab(el); break;
    case 'structure': renderStructureTab(el); break;
    case 'sql': renderSqlTab(el); break;
    case 'insert': renderInsertTab(el); break;
    case 'export': renderExportTab(el); break;
    case 'import': renderImportTab(el); break;
    case 'ops': renderOpsTab(el); break;
  }
}

function renderDatabasesTab(el) {
  const dbNames = Object.keys(state.databases);
  el.innerHTML = `
    <div class="card">
      <h3>Buat Database Baru</h3>
      <div style="display:flex;gap:8px;">
        <input id="newDbName" placeholder="Nama database, misal: db_jualan">
        <button class="btn" onclick="createDb()">Buat</button>
      </div>
    </div>
    <div class="card">
      <h3>Daftar Database (${'$'}{dbNames.length})</h3>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Database</th><th>Jumlah Tabel</th><th>Aksi</th></tr></thead>
          <tbody>
            ${'$'}{dbNames.map(db => `<tr>
              <td><b>${'$'}{esc(db)}</b></td>
              <td>${'$'}{(state.databases[db] || []).length}</td>
              <td class="row-actions">
                <button class="btn btn-ghost" onclick="selectDb('${'$'}{esc(db)}');switchTab('structure')">Buka</button>
                <button class="btn btn-danger" onclick="dropDb('${'$'}{esc(db)}')">Hapus</button>
              </td>
            </tr>`).join('')}
          </tbody>
        </table>
      </div>
    </div>`;
}

function renderBrowseTab(el) {
  if (!state.tableData) {
    el.innerHTML = '<div class="card">Pilih atau buat tabel terlebih dahulu di menu <b>Struktur</b>.</div>';
    return;
  }
  const { columns, rows } = state.tableData;
  el.innerHTML = `
    <div class="card">
      <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;flex-wrap:wrap;gap:8px;">
        <h3>${'$'}{esc(state.activeDb)}.${'$'}{esc(state.activeTable)} <span class="badge">${'$'}{rows.length} baris</span></h3>
        <button class="btn btn-success" onclick="switchTab('insert')">+ Tambah Baris</button>
      </div>
      ${'$'}{state.editingRowIndex !== null ? renderEditFormHtml(columns, rows[state.editingRowIndex]) : ''}
      <div class="table-wrap">
        <table>
          <thead><tr>${'$'}{columns.map(c => '<th>' + esc(c) + '</th>').join('')}<th>Aksi</th></tr></thead>
          <tbody>
            ${'$'}{rows.length ? rows.map((r, idx) => `<tr>
              ${'$'}{r.map(v => '<td>' + esc(v) + '</td>').join('')}
              <td class="row-actions">
                <button class="btn btn-ghost" onclick="startEditRow(${'$'}{idx})">Ubah</button>
                <button class="btn btn-danger" onclick="deleteRow(${'$'}{idx})">Hapus</button>
              </td>
            </tr>`).join('') : '<tr><td colspan="' + (columns.length + 1) + '" style="color:var(--muted);">Tabel kosong.</td></tr>'}
          </tbody>
        </table>
      </div>
    </div>`;
}

function renderEditFormHtml(columns, row) {
  return `<div class="card" style="background:var(--surface-2);margin-bottom:12px;">
    <h3>Ubah Baris #${'$'}{state.editingRowIndex + 1}</h3>
    <div class="grid-2">
      ${'$'}{columns.map((c, i) => `<div><label style="font-size:11px;color:var(--muted);">${'$'}{esc(c)}</label><input id="edit_col_${'$'}{i}" value="${'$'}{esc(row[i] || '')}"></div>`).join('')}
    </div>
    <div style="display:flex;gap:8px;margin-top:10px;">
      <button class="btn" onclick="saveEditRow()">Simpan Perubahan</button>
      <button class="btn btn-ghost" onclick="state.editingRowIndex=null;renderMain()">Batal</button>
    </div>
  </div>`;
}

function renderStructureTab(el) {
  const tbls = state.databases[state.activeDb] || [];
  const schema = state.tableData ? state.tableData.schema : [];
  el.innerHTML = `
    <div class="card">
      <h3>Buat Tabel Baru di <code>${'$'}{esc(state.activeDb)}</code></h3>
      <div class="grid-2" style="margin-bottom:8px;">
        <input id="newTblName" placeholder="Nama tabel (misal: pesanan)">
        <input id="newTblCols" placeholder="Kolom: id,nama,total" value="id,nama,keterangan">
      </div>
      <button class="btn" onclick="createSimpleTable()">Buat Tabel</button>
    </div>
    <div class="card">
      <h3>Daftar Tabel di ${'$'}{esc(state.activeDb)}</h3>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Tabel</th><th>Baris</th><th>Aksi</th></tr></thead>
          <tbody>
            ${'$'}{tbls.map(t => `<tr>
              <td><b>${'$'}{esc(t.name)}</b></td>
              <td>${'$'}{t.rows}</td>
              <td class="row-actions">
                <button class="btn btn-ghost" onclick="selectTable('${'$'}{esc(t.name)}')">Jelajahi</button>
                <button class="btn btn-danger" onclick="truncateTbl('${'$'}{esc(t.name)}')">Kosongkan</button>
                <button class="btn btn-danger" onclick="dropTbl('${'$'}{esc(t.name)}')">Hapus</button>
              </td>
            </tr>`).join('')}
          </tbody>
        </table>
      </div>
    </div>
    ${'$'}{state.activeTable && schema.length ? `<div class="card">
      <h3>Struktur Kolom: ${'$'}{esc(state.activeTable)}</h3>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Field</th><th>Type</th><th>Null</th><th>Key</th><th>Default</th><th>Extra</th></tr></thead>
          <tbody>
            ${'$'}{schema.map(s => `<tr>
              <td><b>${'$'}{esc(s.field)}</b></td>
              <td>${'$'}{esc(s.type)}</td>
              <td>${'$'}{esc(s.nullable)}</td>
              <td>${'$'}{esc(s.key)}</td>
              <td>${'$'}{esc(s.default)}</td>
              <td>${'$'}{esc(s.extra)}</td>
            </tr>`).join('')}
          </tbody>
        </table>
      </div>
    </div>` : ''}`;
}

function renderSqlTab(el) {
  let resHtml = '';
  if (state.sqlResult) {
    if (!state.sqlResult.ok) {
      resHtml = '<div class="alert alert-err">' + esc(state.sqlResult.error) + '</div>';
    } else if (state.sqlResult.kind === 'message') {
      resHtml = '<div class="alert alert-ok">' + esc(state.sqlResult.message) + '</div>';
    } else if (state.sqlResult.kind === 'table') {
      resHtml = '<div class="table-wrap"><table><thead><tr>' +
        state.sqlResult.headers.map(h => '<th>' + esc(h) + '</th>').join('') +
        '</tr></thead><tbody>' +
        state.sqlResult.rows.map(r => '<tr>' + r.map(c => '<td>' + esc(c) + '</td>').join('') + '</tr>').join('') +
        '</tbody></table></div>';
    }
  }
  el.innerHTML = `
    <div class="card">
      <h3>Jalankan Kueri SQL pada <code>${'$'}{esc(state.activeDb || 'server')}</code></h3>
      <div style="display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px;">
        <button class="btn btn-ghost" onclick="setSql('SHOW DATABASES;')">SHOW DATABASES</button>
        <button class="btn btn-ghost" onclick="setSql('SHOW TABLES;')">SHOW TABLES</button>
        <button class="btn btn-ghost" onclick="setSql('DESCRIBE \`' + state.activeTable + '\`;')">DESCRIBE</button>
        <button class="btn btn-ghost" onclick="setSql('SELECT VERSION();')">VERSION()</button>
      </div>
      <textarea id="sqlInput">${'$'}{esc(state.sqlText)}</textarea>
      <div style="margin-top:8px;display:flex;justify-content:flex-end;">
        <button class="btn" onclick="runSql()">Jalankan Kueri</button>
      </div>
    </div>
    ${'$'}{resHtml}`;
}

function renderInsertTab(el) {
  if (!state.tableData) {
    el.innerHTML = '<div class="card">Pilih tabel terlebih dahulu.</div>';
    return;
  }
  const cols = state.tableData.columns;
  el.innerHTML = `
    <div class="card">
      <h3>Sisipkan Baris ke <code>${'$'}{esc(state.activeDb)}.${'$'}{esc(state.activeTable)}</code></h3>
      <div class="grid-2">
        ${'$'}{cols.map((c, i) => `<div><label style="font-size:11px;color:var(--muted);">${'$'}{esc(c)} ${'$'}{c === 'id' ? '(kosongkan untuk AUTO_INCREMENT)' : ''}</label><input id="ins_col_${'$'}{i}"></div>`).join('')}
      </div>
      <div style="margin-top:12px;"><button class="btn btn-success" onclick="insertRow()">Kirim (Simpan)</button></div>
    </div>`;
}

function renderExportTab(el) {
  el.innerHTML = `
    <div class="card">
      <h3>Ekspor Database ke File .SQL</h3>
      <p style="color:var(--muted);margin-bottom:12px;">Unduh dump skema dan seluruh data dari database <b>${'$'}{esc(state.activeDb)}</b> dalam format SQL standar.</p>
      <a class="btn" style="text-decoration:none;" href="/phpmyadmin/api/export?db=${'$'}{encodeURIComponent(state.activeDb)}">Unduh ${'$'}{esc(state.activeDb)}.sql</a>
    </div>`;
}

function renderImportTab(el) {
  el.innerHTML = `
    <div class="card">
      <h3>Impor Skrip MySQL (.SQL) ke <code>${'$'}{esc(state.activeDb || 'server')}</code></h3>
      <p style="color:var(--muted);margin-bottom:8px;">Pilih file dump MySQL <code>.sql</code> (phpMyAdmin / mysqldump) dari perangkat atau tempel skrip SQL di bawah.</p>
      <input type="file" accept=".sql,.txt,*/*" style="margin-bottom:10px;" onchange="loadSqlFile(this)">
      <textarea id="importSqlText" placeholder="-- Tempel skrip dump MySQL .sql di sini..."></textarea>
      <div style="margin-top:10px;"><button class="btn" onclick="runImport()">Jalankan Impor</button></div>
    </div>`;
}

function renderOpsTab(el) {
  el.innerHTML = `
    <div class="card">
      <h3>Operasi Tabel & Database</h3>
      <div style="display:flex;gap:8px;flex-wrap:wrap;">
        <button class="btn btn-danger" onclick="truncateTbl(state.activeTable)" ${'$'}{!state.activeTable ? 'disabled' : ''}>Kosongkan Tabel (TRUNCATE)</button>
        <button class="btn btn-danger" onclick="dropTbl(state.activeTable)" ${'$'}{!state.activeTable ? 'disabled' : ''}>Hapus Tabel (DROP)</button>
        <button class="btn btn-danger" onclick="dropDb(state.activeDb)" ${'$'}{!state.activeDb ? 'disabled' : ''}>Hapus Database '${'$'}{esc(state.activeDb)}'</button>
      </div>
    </div>`;
}

function setSql(q) {
  state.sqlText = q;
  const ta = document.getElementById('sqlInput');
  if (ta) ta.value = q;
}

async function runSql() {
  state.sqlText = document.getElementById('sqlInput').value;
  const res = await api('/phpmyadmin/api/sql', 'POST', { db: state.activeDb, sql: state.sqlText });
  state.sqlResult = res;
  if (res.activeDb) state.activeDb = res.activeDb;
  await loadStatus();
}

async function createDb() {
  const name = document.getElementById('newDbName').value.trim();
  const res = await api('/phpmyadmin/api/create-db', 'POST', { name });
  if (!res.ok) return flash(res.error, true);
  state.activeDb = res.db;
  state.activeTable = '';
  flash('Database ' + res.db + ' berhasil dibuat.');
  await loadStatus();
}

async function dropDb(db) {
  const res = await api('/phpmyadmin/api/drop-db', 'POST', { db });
  if (!res.ok) return flash(res.error, true);
  flash('Database ' + db + ' dihapus.');
  await loadStatus();
}

async function createSimpleTable() {
  const table = document.getElementById('newTblName').value.trim();
  const colsRaw = document.getElementById('newTblCols').value;
  const columns = colsRaw.split(',').map(c => c.trim()).filter(Boolean).map(name => ({
    name,
    type: name.toLowerCase() === 'id' ? 'INT' : 'TEXT',
    pk: name.toLowerCase() === 'id'
  }));
  const res = await api('/phpmyadmin/api/create-table', 'POST', { db: state.activeDb, table, columns });
  if (!res.ok) return flash(res.error, true);
  state.activeTable = res.table;
  flash('Tabel ' + res.table + ' berhasil dibuat.');
  await loadStatus();
}

async function dropTbl(table) {
  await api('/phpmyadmin/api/drop-table', 'POST', { db: state.activeDb, table });
  flash('Tabel ' + table + ' dihapus.');
  await loadStatus();
}

async function truncateTbl(table) {
  await api('/phpmyadmin/api/truncate-table', 'POST', { db: state.activeDb, table });
  flash('Tabel ' + table + ' dikosongkan.');
  await loadStatus();
}

function startEditRow(idx) {
  state.editingRowIndex = idx;
  renderMain();
}

async function saveEditRow() {
  const cols = state.tableData.columns;
  const values = {};
  cols.forEach((c, i) => { values[c] = document.getElementById('edit_col_' + i).value; });
  const res = await api('/phpmyadmin/api/update-row', 'POST', { db: state.activeDb, table: state.activeTable, rowIndex: state.editingRowIndex, values });
  if (!res.ok) return flash(res.error, true);
  state.editingRowIndex = null;
  flash('Baris diperbarui.');
  await loadStatus();
}

async function deleteRow(idx) {
  await api('/phpmyadmin/api/delete-row', 'POST', { db: state.activeDb, table: state.activeTable, rowIndex: idx });
  flash('Baris dihapus.');
  await loadStatus();
}

async function insertRow() {
  const cols = state.tableData.columns;
  const values = {};
  cols.forEach((c, i) => { values[c] = document.getElementById('ins_col_' + i).value; });
  const res = await api('/phpmyadmin/api/insert-row', 'POST', { db: state.activeDb, table: state.activeTable, values });
  if (!res.ok) return flash(res.error, true);
  flash('Baris baru berhasil disimpan.');
  state.tab = 'browse';
  setActiveTabButtons();
  await loadStatus();
}

function loadSqlFile(input) {
  const file = input.files && input.files[0];
  if (!file) return;
  const reader = new FileReader();
  reader.onload = () => {
    const ta = document.getElementById('importSqlText');
    if (ta) ta.value = reader.result;
  };
  reader.readAsText(file);
}

async function runImport() {
  const sql = document.getElementById('importSqlText').value;
  const res = await api('/phpmyadmin/api/import', 'POST', { db: state.activeDb, sql });
  if (!res.ok) return flash(res.error, true);
  if (res.activeDb && res.activeDb !== state.activeDb) {
    state.activeDb = res.activeDb;
    state.activeTable = '';
  }
  flash('Impor MySQL berhasil: ' + res.statementsExecuted + ' pernyataan dieksekusi.');
  await loadStatus();
}

loadStatus();
</script>
</body>
</html>"""
  }
}
