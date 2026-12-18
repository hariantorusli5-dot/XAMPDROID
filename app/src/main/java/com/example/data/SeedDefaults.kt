package com.example.data

import com.example.model.CodeLanguage
import com.example.model.CodeSnippet
import com.example.model.DbTable
import com.example.model.FileTemplate
import com.example.model.FsNode
import com.example.model.LogLevel
import com.example.model.ServerLog
import com.example.model.ServiceStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object SeedDefaults {

  fun currentTimeFormatted(): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

  fun defaultFs(): Map<String, FsNode> {
    val now = System.currentTimeMillis()
    return linkedMapOf(
      "/htdocs" to FsNode("/htdocs", isDir = true, perm = "0755", mtimeMillis = now),
      "/htdocs/api" to FsNode("/htdocs/api", isDir = true, perm = "0755", mtimeMillis = now),
      "/config" to FsNode("/config", isDir = true, perm = "0755", mtimeMillis = now),
      "/htdocs/index.html" to
        FsNode(
          path = "/htdocs/index.html",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>Selamat Datang di DroidXAMPP</title>
  <link rel="stylesheet" href="style.css">
</head>
<body>
  <div class="kartu">
    <span class="lencana">Apache Lokal Aktif</span>
    <h1>Halo dari DroidXAMPP!</h1>
    <p>Proyek pemula ini berjalan langsung dari sistem file virtual <code>/htdocs</code> Anda.</p>
    <div class="aksi">
      <button id="btnHalo">Tes JavaScript</button>
      <a href="info.php">Lihat info.php</a>
      <button id="btnApi" class="sekunder">Muat API JSON</button>
    </div>
    <p id="hasil" class="hasil"></p>
  </div>
  <script src="app.js"></script>
</body>
</html>""",
        ),
      "/htdocs/style.css" to
        FsNode(
          path = "/htdocs/style.css",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """body {
  margin: 0;
  min-height: 100vh;
  display: grid;
  place-items: center;
  font-family: system-ui, -apple-system, sans-serif;
  background: linear-gradient(135deg, #0f172a, #1e293b);
  color: #f1f5f9;
  padding: 20px;
}
.kartu {
  background: #1e293b;
  border: 1px solid #334155;
  border-radius: 18px;
  padding: 28px;
  max-width: 440px;
  width: 100%;
  box-shadow: 0 20px 40px rgba(0,0,0,0.35);
}
.lencana {
  display: inline-block;
  font-size: 12px;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 99px;
  background: rgba(61,220,151,0.18);
  color: #3ddc97;
}
h1 { margin: 14px 0 8px; font-size: 24px; }
p { color: #cbd5e1; line-height: 1.5; }
.aksi { display: flex; gap: 10px; margin-top: 18px; flex-wrap: wrap; }
button, a {
  padding: 10px 16px;
  border-radius: 10px;
  font-weight: 600;
  text-decoration: none;
  border: none;
  cursor: pointer;
  font-size: 14px;
}
button { background: #3b82f6; color: #fff; }
button.sekunder { background: #0f766e; color: #fff; }
a { background: #334155; color: #e2e8f0; }
.hasil { margin-top: 14px; color: #3ddc97; font-weight: 600; font-size: 13px; }""",
        ),
      "/htdocs/app.js" to
        FsNode(
          path = "/htdocs/app.js",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """// Skrip interaktif contoh DroidXAMPP
const btn = document.getElementById('btnHalo');
const btnApi = document.getElementById('btnApi');
const hasil = document.getElementById('hasil');
let klik = 0;

if (btn) {
  btn.addEventListener('click', () => {
    klik++;
    hasil.textContent = 'JavaScript berjalan normal! Tombol diklik ' + klik + ' kali.';
  });
}

if (btnApi) {
  btnApi.addEventListener('click', () => {
    fetch('api/produk.json')
      .then(r => r.json())
      .then(res => {
        hasil.textContent = 'API aktif: ' + res.data.map(p => p.nama).join(', ');
      })
      .catch(err => {
        hasil.textContent = 'Gagal memuat API: ' + err;
      });
  });
}""",
        ),
      "/htdocs/info.php" to
        FsNode(
          path = "/htdocs/info.php",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """<?php
// Contoh skrip PHP yang disimulasikan di perangkat
${'$'}aplikasi = "DroidXAMPP Web IDE";
${'$'}versi = "8.2.12 (Simulasi)";
echo "<h2>" . ${'$'}aplikasi . "</h2>";
echo "<p>Versi PHP: <b>" . ${'$'}versi . "</b></p>";
echo "<p>Waktu Server: " . date("Y-m-d H:i:s") . "</p>";
phpinfo();
?>""",
        ),
      "/htdocs/api/produk.json" to
        FsNode(
          path = "/htdocs/api/produk.json",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """{
  "status": "ok",
  "sumber": "DroidXAMPP Virtual API",
  "data": [
    { "id": 1, "nama": "Kopi Arabika Gayo", "harga": 85000, "stok": 24 },
    { "id": 2, "nama": "Teh Hijau Matcha", "harga": 62000, "stok": 15 },
    { "id": 3, "nama": "Madu Hutan Asli", "harga": 120000, "stok": 9 }
  ]
}""",
        ),
      "/config/httpd.conf" to
        FsNode(
          path = "/config/httpd.conf",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """# Konfigurasi Apache (Simulasi)
ServerRoot "/data/droidxampp/apache"
Listen 8080
ServerName localhost:8080
DocumentRoot "/htdocs"
DirectoryIndex index.html index.php
LogLevel info""",
        ),
      "/config/php.ini" to
        FsNode(
          path = "/config/php.ini",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """; Konfigurasi PHP (Simulasi)
[PHP]
engine = On
display_errors = On
memory_limit = 128M
upload_max_filesize = 32M
date.timezone = Asia/Jakarta""",
        ),
      "/config/my.cnf" to
        FsNode(
          path = "/config/my.cnf",
          isDir = false,
          perm = "0644",
          mtimeMillis = now,
          content =
            """# Konfigurasi MySQL / MariaDB (Simulasi)
[mysqld]
port = 3306
bind-address = 127.0.0.1
character-set-server = utf8mb4
max_connections = 100""",
        ),
    )
  }

  fun defaultServices(): Map<String, ServiceStatus> =
    linkedMapOf(
      "apache" to
        ServiceStatus(
          id = "apache",
          name = "HTTP Web Server",
          port = 8080,
          running = true,
          pid = android.os.Process.myPid(),
          info = "HTTP/1.1 Socket • DocumentRoot /htdocs",
        ),
      "mysql" to
        ServiceStatus(
          id = "mysql",
          name = "MySQL / MariaDB Engine",
          port = 3306,
          running = true,
          pid = android.os.Process.myPid(),
          info = "MySQL Wire TCP + SQLite3 • phpMyAdmin",
        ),
      "php" to
        ServiceStatus(
          id = "php",
          name = "PHP Engine",
          port = 9000,
          running = true,
          pid = android.os.Process.myPid(),
          info = "PHP Built-in Interpreter + mysqli",
        ),
      "ftp" to
        ServiceStatus(
          id = "ftp",
          name = "FTP Local Service",
          port = 2121,
          running = false,
          pid = null,
          info = "Layanan Transfer Lokal (Port 2121)",
        ),
    )

  fun defaultDatabases(): Map<String, Map<String, DbTable>> =
    linkedMapOf(
      "db_toko" to
        linkedMapOf(
          "produk" to
            DbTable(
              columns = listOf("id", "nama", "harga", "stok"),
              rows =
                listOf(
                  linkedMapOf("id" to "1", "nama" to "Kopi Arabika Gayo", "harga" to "85000", "stok" to "24"),
                  linkedMapOf("id" to "2", "nama" to "Teh Hijau Matcha", "harga" to "62000", "stok" to "15"),
                  linkedMapOf("id" to "3", "nama" to "Madu Hutan Asli", "harga" to "120000", "stok" to "9"),
                ),
            ),
          "pengguna" to
            DbTable(
              columns = listOf("id", "username", "peran"),
              rows =
                listOf(
                  linkedMapOf("id" to "1", "username" to "admin", "peran" to "Administrator"),
                  linkedMapOf("id" to "2", "username" to "budi", "peran" to "Operator"),
                ),
            ),
        )
    )

  fun defaultLogs(): List<ServerLog> {
    val ts = currentTimeFormatted()
    return listOf(
      ServerLog(1L, ts, LogLevel.INFO, "system", "DroidXAMPP aktif dengan penyimpanan disk & database SQLite lokal."),
      ServerLog(2L, ts, LogLevel.INFO, "apache", "HTTP Web Server aktif pada http://127.0.0.1:8080/"),
      ServerLog(3L, ts, LogLevel.INFO, "mysql", "SQL Database Engine siap digunakan."),
    )
  }

  fun templateContent(template: FileTemplate): String =
    when (template) {
      FileTemplate.HTML ->
        """<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>Halaman Baru</title>
</head>
<body>
  <h1>Halo Dunia!</h1>
</body>
</html>"""
      FileTemplate.CSS ->
        """/* Gaya CSS */
body {
  font-family: system-ui, sans-serif;
  margin: 0;
  padding: 20px;
}
"""
      FileTemplate.JS -> "// JavaScript\nconsole.log('Skrip aktif!');\n"
      FileTemplate.PHP ->
        """<?php
${'$'}pesan = "Halo dari PHP!";
echo "<h1>" . ${'$'}pesan . "</h1>";
?>"""
      FileTemplate.JSON ->
        """{
  "status": "ok",
  "data": []
}"""
      FileTemplate.SQL ->
        """-- Kueri SQL
CREATE TABLE contoh (
  id INT AUTO_INCREMENT PRIMARY KEY,
  nama VARCHAR(100)
);
"""
      FileTemplate.TXT -> "Catatan baru di DroidXAMPP.\n"
      FileTemplate.HTACCESS -> "# Aturan Rewrite Apache\nRewriteEngine On\n"
    }

  fun snippetContent(snippet: CodeSnippet): String =
    when (snippet) {
      CodeSnippet.HTML5 -> templateContent(FileTemplate.HTML)
      CodeSnippet.PHP -> templateContent(FileTemplate.PHP)
      CodeSnippet.MYSQLI ->
        """<?php
${'$'}conn = new mysqli("localhost", "root", "", "db_toko");
if (${'$'}conn->connect_error) {
  die("Koneksi gagal: " . ${'$'}conn->connect_error);
}
echo "Koneksi berhasil!";
?>"""
      CodeSnippet.FETCH ->
        """fetch('api/produk.json')
  .then(r => r.json())
  .then(data => console.log(data));"""
      CodeSnippet.FLEX ->
        """.wadah {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
}"""
      CodeSnippet.SQL -> templateContent(FileTemplate.SQL)
    }

  fun detectLanguage(path: String): CodeLanguage {
    val ext = path.substringAfterLast('.', "").lowercase()
    return when (ext) {
      "html", "htm" -> CodeLanguage.HTML
      "css" -> CodeLanguage.CSS
      "js" -> CodeLanguage.JAVASCRIPT
      "php" -> CodeLanguage.PHP
      "json" -> CodeLanguage.JSON
      "sql" -> CodeLanguage.SQL
      "conf", "ini", "cnf", "htaccess" -> CodeLanguage.INI_CONF
      else -> CodeLanguage.PLAIN
    }
  }
}
