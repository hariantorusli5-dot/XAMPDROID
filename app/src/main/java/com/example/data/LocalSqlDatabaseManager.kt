package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.engine.SqlExecutionResult
import com.example.model.DbTable
import java.io.File

data class SqlColumnInfo(
  val field: String,
  val type: String,
  val nullable: String,
  val key: String,
  val defaultVal: String,
  val extra: String,
)

data class SqlScriptReport(
  val activeDbAfter: String,
  val statementsExecuted: Int,
  val lastResult: SqlExecutionResult,
  val mutated: Boolean,
)

class LocalSqlDatabaseManager(private val context: Context) {

  val dbRootDir: File
    get() = File(context.filesDir, "sql_databases").apply { if (!exists()) mkdirs() }

  fun ensureSeeded() {
    val existing = dbRootDir.listFiles { f -> f.isFile && f.extension == "db" }
    if (existing.isNullOrEmpty()) {
      seedDefaultDatabase()
    }
  }

  fun resetAllDatabases() {
    dbRootDir.listFiles()?.forEach { it.delete() }
    seedDefaultDatabase()
  }

  private fun seedDefaultDatabase() {
    val dbFile = File(dbRootDir, "db_toko.db")
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS produk (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          nama TEXT NOT NULL,
          harga INTEGER NOT NULL,
          stok INTEGER NOT NULL
        );
        """.trimIndent()
      )
      db.execSQL("DELETE FROM produk;")
      db.execSQL("INSERT INTO produk (id, nama, harga, stok) VALUES (1, 'Kopi Arabika Gayo', 85000, 24);")
      db.execSQL("INSERT INTO produk (id, nama, harga, stok) VALUES (2, 'Teh Hijau Matcha', 62000, 15);")
      db.execSQL("INSERT INTO produk (id, nama, harga, stok) VALUES (3, 'Madu Hutan Asli', 120000, 9);")

      db.execSQL(
        """
        CREATE TABLE IF NOT EXISTS pengguna (
          id INTEGER PRIMARY KEY AUTOINCREMENT,
          username TEXT NOT NULL,
          peran TEXT NOT NULL
        );
        """.trimIndent()
      )
      db.execSQL("DELETE FROM pengguna;")
      db.execSQL("INSERT INTO pengguna (id, username, peran) VALUES (1, 'admin', 'Administrator');")
      db.execSQL("INSERT INTO pengguna (id, username, peran) VALUES (2, 'budi', 'Operator');")
    }
  }

  fun listDatabases(): List<String> {
    return dbRootDir
      .listFiles { f -> f.isFile && f.extension == "db" }
      ?.map { it.nameWithoutExtension }
      ?.sorted()
      .orEmpty()
  }

  fun listTables(dbName: String): List<String> {
    if (dbName.isBlank()) return emptyList()
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return emptyList()
    return SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      val list = mutableListOf<String>()
      db.rawQuery(
        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' ORDER BY name",
        null,
      ).use { cursor ->
        while (cursor.moveToNext()) {
          list.add(cursor.getString(0))
        }
      }
      list
    }
  }

  fun readAllSnapshot(): Map<String, Map<String, DbTable>> {
    val result = linkedMapOf<String, Map<String, DbTable>>()
    listDatabases().forEach { dbName ->
      val tblMap = linkedMapOf<String, DbTable>()
      listTables(dbName).forEach { tblName ->
        tblMap[tblName] = readTable(dbName, tblName)
      }
      result[dbName] = tblMap
    }
    return result
  }

  fun readTable(dbName: String, tableName: String): DbTable {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists() || tableName.isBlank()) return DbTable(emptyList(), emptyList())
    return SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      val cols = mutableListOf<String>()
      db.rawQuery("PRAGMA table_info(${quoteIdent(tableName)})", null).use { c ->
        val nameIdx = c.getColumnIndex("name")
        while (c.moveToNext()) {
          if (nameIdx >= 0) cols.add(c.getString(nameIdx))
        }
      }
      val rows = mutableListOf<Map<String, String>>()
      db.rawQuery("SELECT * FROM ${quoteIdent(tableName)}", null).use { c ->
        while (c.moveToNext()) {
          val row = linkedMapOf<String, String>()
          for (i in 0 until c.columnCount) {
            val colName = c.getColumnName(i)
            row[colName] = if (c.isNull(i)) "NULL" else c.getString(i).orEmpty()
          }
          rows.add(row)
        }
      }
      DbTable(columns = cols, rows = rows)
    }
  }

  fun describeTable(dbName: String, tableName: String): List<SqlColumnInfo> {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists() || tableName.isBlank()) return emptyList()
    return SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      val cols = mutableListOf<SqlColumnInfo>()
      var createSql = ""
      db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(tableName)).use { c ->
        if (c.moveToFirst()) createSql = c.getString(0).orEmpty()
      }
      val hasAutoInc = createSql.contains("AUTOINCREMENT", ignoreCase = true)
      db.rawQuery("PRAGMA table_info(${quoteIdent(tableName)})", null).use { c ->
        val nameIdx = c.getColumnIndex("name")
        val typeIdx = c.getColumnIndex("type")
        val notNullIdx = c.getColumnIndex("notnull")
        val dfltIdx = c.getColumnIndex("dflt_value")
        val pkIdx = c.getColumnIndex("pk")
        while (c.moveToNext()) {
          val field = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
          val rawType = if (typeIdx >= 0) c.getString(typeIdx).orEmpty().ifBlank { "TEXT" } else "TEXT"
          val notNull = if (notNullIdx >= 0) c.getInt(notNullIdx) == 1 else false
          val pk = if (pkIdx >= 0) c.getInt(pkIdx) > 0 else false
          val dflt = if (dfltIdx >= 0 && !c.isNull(dfltIdx)) c.getString(dfltIdx).orEmpty() else "NULL"
          cols.add(
            SqlColumnInfo(
              field = field,
              type = rawType.uppercase(),
              nullable = if (notNull || pk) "NO" else "YES",
              key = if (pk) "PRI" else "",
              defaultVal = dflt,
              extra = if (pk && (hasAutoInc || rawType.equals("INTEGER", ignoreCase = true))) "auto_increment" else "",
            )
          )
        }
      }
      cols
    }
  }

  fun createDatabase(rawName: String): Result<String> {
    val clean = sanitizeIdent(rawName)
    if (clean.isBlank()) return Result.failure(IllegalArgumentException("Nama database tidak valid."))
    val dbFile = File(dbRootDir, "$clean.db")
    if (dbFile.exists()) return Result.failure(IllegalStateException("Database '$clean' sudah ada."))
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).close()
    return Result.success(clean)
  }

  fun dropDatabase(rawName: String): Result<String> {
    val clean = sanitizeIdent(rawName)
    if (clean.isBlank()) return Result.failure(IllegalArgumentException("Nama database tidak valid."))
    val dbFile = File(dbRootDir, "$clean.db")
    if (!dbFile.exists()) return Result.failure(IllegalStateException("Database '$clean' tidak ditemukan."))
    return if (dbFile.delete()) {
      File(dbRootDir, "$clean.db-journal").delete()
      File(dbRootDir, "$clean.db-wal").delete()
      File(dbRootDir, "$clean.db-shm").delete()
      Result.success(clean)
    } else {
      Result.failure(IllegalStateException("Gagal menghapus database '$clean'."))
    }
  }

  fun createTable(dbName: String, rawTableName: String, columns: List<String>): Result<String> {
    val cleanTbl = sanitizeIdent(rawTableName)
    val cleanCols = columns.map { sanitizeIdent(it) }.filter { it.isNotBlank() }
    if (cleanTbl.isBlank() || cleanCols.isEmpty()) {
      return Result.failure(IllegalArgumentException("Nama tabel dan kolom wajib valid."))
    }
    val dbFile = File(dbRootDir, "$dbName.db")
    val colsDef =
      cleanCols.joinToString(", ") { col ->
        if (col.equals("id", ignoreCase = true)) "id INTEGER PRIMARY KEY AUTOINCREMENT"
        else "${quoteIdent(col)} TEXT"
      }
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      db.execSQL("CREATE TABLE IF NOT EXISTS ${quoteIdent(cleanTbl)} ($colsDef);")
    }
    return Result.success(cleanTbl)
  }

  fun createTableTyped(
    dbName: String,
    rawTableName: String,
    columns: List<Triple<String, String, Boolean>>, // name, type (INT/TEXT/REAL), isPrimaryAutoInc
  ): Result<String> {
    val cleanTbl = sanitizeIdent(rawTableName)
    val validCols =
      columns.mapNotNull { (name, type, isPk) ->
        val clean = sanitizeIdent(name)
        if (clean.isBlank()) null else Triple(clean, type, isPk)
      }
    if (cleanTbl.isBlank() || validCols.isEmpty()) {
      return Result.failure(IllegalArgumentException("Nama tabel dan minimal satu kolom wajib diisi."))
    }
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return Result.failure(IllegalStateException("Database '$dbName' tidak ditemukan."))
    val colsDef =
      validCols.joinToString(", ") { (col, type, isPk) ->
        if (isPk) "${quoteIdent(col)} INTEGER PRIMARY KEY AUTOINCREMENT"
        else {
          val sqliteType =
            when (type.uppercase()) {
              "INT", "INTEGER", "BIGINT" -> "INTEGER"
              "DECIMAL", "DOUBLE", "FLOAT", "REAL" -> "REAL"
              else -> "TEXT"
            }
          "${quoteIdent(col)} $sqliteType"
        }
      }
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      db.execSQL("CREATE TABLE IF NOT EXISTS ${quoteIdent(cleanTbl)} ($colsDef);")
    }
    return Result.success(cleanTbl)
  }

  fun dropTable(dbName: String, tableName: String) {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      db.execSQL("DROP TABLE IF EXISTS ${quoteIdent(tableName)};")
    }
  }

  fun truncateTable(dbName: String, tableName: String) {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      db.execSQL("DELETE FROM ${quoteIdent(tableName)};")
      runCatching {
        db.execSQL("DELETE FROM sqlite_sequence WHERE name = ?", arrayOf(tableName))
      }
    }
  }

  fun insertRow(dbName: String, tableName: String, values: Map<String, String>) {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      val cv = ContentValues()
      values.forEach { (k, v) ->
        if (k.equals("id", ignoreCase = true) && v.isBlank()) {
          // Let SQLite AUTOINCREMENT assign id
        } else {
          cv.put(k, v)
        }
      }
      db.insertOrThrow(tableName, null, cv)
    }
  }

  fun updateRowAt(dbName: String, tableName: String, rowIndex: Int, values: Map<String, String>) {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      var targetRowId: Long? = null
      db.rawQuery("SELECT rowid FROM ${quoteIdent(tableName)} LIMIT 1 OFFSET ?", arrayOf(rowIndex.toString())).use { c ->
        if (c.moveToFirst()) targetRowId = c.getLong(0)
      }
      if (targetRowId != null) {
        val cv = ContentValues()
        values.forEach { (k, v) -> cv.put(k, v) }
        db.update(tableName, cv, "rowid = ?", arrayOf(targetRowId.toString()))
      }
    }
  }

  fun deleteRowAt(dbName: String, tableName: String, rowIndex: Int) {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return
    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      var targetRowId: Long? = null
      db.rawQuery("SELECT rowid FROM ${quoteIdent(tableName)} LIMIT 1 OFFSET ?", arrayOf(rowIndex.toString())).use { c ->
        if (c.moveToFirst()) targetRowId = c.getLong(0)
      }
      if (targetRowId != null) {
        db.execSQL("DELETE FROM ${quoteIdent(tableName)} WHERE rowid = ?", arrayOf(targetRowId.toString()))
      }
    }
  }

  fun exportDatabaseSql(dbName: String): String {
    val dbFile = File(dbRootDir, "$dbName.db")
    if (!dbFile.exists()) return "-- Database '$dbName' tidak ditemukan.\n"
    val sb = StringBuilder()
    sb.append("-- DroidXAMPP MySQL SQL Dump\n")
    sb.append("-- Server version: 8.0.36-DroidXAMPP-MySQL\n")
    sb.append("-- Database: `$dbName`\n\n")
    sb.append("SET SQL_MODE = \"NO_AUTO_VALUE_ON_ZERO\";\n")
    sb.append("CREATE DATABASE IF NOT EXISTS `$dbName` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;\n")
    sb.append("USE `$dbName`;\n\n")

    SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
      listTables(dbName).forEach { tbl ->
        val schemaCols = describeTable(dbName, tbl)
        if (schemaCols.isNotEmpty()) {
          sb.append("DROP TABLE IF EXISTS `$tbl`;\n")
          sb.append("CREATE TABLE `$tbl` (\n")
          val defs = mutableListOf<String>()
          val pkCols = mutableListOf<String>()
          schemaCols.forEach { col ->
            val mysqlType =
              when (col.type.uppercase()) {
                "INTEGER", "INT" -> "int(11)"
                "REAL", "DOUBLE", "FLOAT" -> "double"
                "BLOB" -> "blob"
                else -> "text"
              }
            val nullPart = if (col.nullable == "NO") " NOT NULL" else " DEFAULT NULL"
            val extraPart = if (col.extra.contains("auto_increment", true)) " AUTO_INCREMENT" else ""
            defs.add("  `${col.field}` $mysqlType$nullPart$extraPart")
            if (col.key == "PRI") pkCols.add("`${col.field}`")
          }
          if (pkCols.isNotEmpty()) {
            defs.add("  PRIMARY KEY (${pkCols.joinToString(", ")})")
          }
          sb.append(defs.joinToString(",\n"))
          sb.append("\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;\n\n")
        }
        val data = readTable(dbName, tbl)
        if (data.rows.isNotEmpty()) {
          val colsList = data.columns.joinToString(", ") { "`$it`" }
          data.rows.forEach { row ->
            val vals =
              data.columns.joinToString(", ") { col ->
                val v = row[col]
                if (v == null || v == "NULL") "NULL"
                else "'${v.replace("\\", "\\\\").replace("'", "\\'")}'"
              }
            sb.append("INSERT INTO `$tbl` ($colsList) VALUES ($vals);\n")
          }
          sb.append("\n")
        }
      }
    }
    return sb.toString()
  }

  fun importSqlScript(rawScript: String, initialDb: String): SqlScriptReport {
    val fallbackDb = initialDb.ifBlank { listDatabases().firstOrNull() ?: "imported_db" }
    return executeScriptInternal(rawScript, fallbackDb, autoCreateMissingDb = true)
  }

  fun executeScript(rawScript: String, initialDb: String): SqlScriptReport {
    return executeScriptInternal(rawScript, initialDb, autoCreateMissingDb = false)
  }

  private fun executeScriptInternal(
    rawScript: String,
    initialDb: String,
    autoCreateMissingDb: Boolean,
  ): SqlScriptReport {
    val cleanedScript = rawScript.removePrefix("\uFEFF")
    val statements = splitSqlStatements(cleanedScript)
    if (statements.isEmpty()) {
      return SqlScriptReport(
        activeDbAfter = initialDb,
        statementsExecuted = 0,
        lastResult = SqlExecutionResult.ErrorResult("File atau kueri SQL kosong."),
        mutated = false,
      )
    }

    var currentDb = initialDb
    var lastResult: SqlExecutionResult = SqlExecutionResult.MessageResult("Selesai.")
    var mutated = false
    var count = 0

    var openDbName: String? = null
    var openSqlite: SQLiteDatabase? = null

    fun closeOpenDb(commit: Boolean) {
      val db = openSqlite ?: return
      try {
        if (commit && db.inTransaction()) {
          db.setTransactionSuccessful()
        }
        if (db.inTransaction()) {
          db.endTransaction()
        }
      } catch (_: Exception) {
      } finally {
        runCatching { db.close() }
        openSqlite = null
        openDbName = null
      }
    }

    fun getOrOpenDb(targetDb: String): SQLiteDatabase {
      if (openDbName == targetDb && openSqlite != null) {
        return openSqlite!!
      }
      closeOpenDb(commit = true)
      val dbFile = File(dbRootDir, "$targetDb.db")
      if (!dbFile.exists() && autoCreateMissingDb) {
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).close()
        mutated = true
      }
      val opened = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
      opened.beginTransaction()
      openDbName = targetDb
      openSqlite = opened
      return opened
    }

    try {
      for (rawStmt in statements) {
        val stmt = stripLeadingSqlComments(rawStmt).trim().trimEnd(';').trim()
        if (stmt.isEmpty()) continue

        val useMatch = Regex("^USE\\s+`?(\\w+)`?$", RegexOption.IGNORE_CASE).find(stmt)
        if (useMatch != null) {
          val target = sanitizeIdent(useMatch.groupValues[1])
          val dbFile = File(dbRootDir, "$target.db")
          if (!dbFile.exists()) {
            if (autoCreateMissingDb) {
              closeOpenDb(commit = true)
              SQLiteDatabase.openOrCreateDatabase(dbFile, null).close()
              mutated = true
            } else {
              closeOpenDb(commit = false)
              return SqlScriptReport(
                activeDbAfter = currentDb,
                statementsExecuted = count,
                lastResult = SqlExecutionResult.ErrorResult("Database '$target' tidak ditemukan."),
                mutated = mutated,
              )
            }
          }
          currentDb = target
          lastResult = SqlExecutionResult.MessageResult("Database aktif diganti ke '$target'.")
          count++
          continue
        }

        val createDbMatch =
          Regex("^CREATE\\s+(?:DATABASE|SCHEMA)\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?`?(\\w+)`?(?:.*)?$", RegexOption.IGNORE_CASE)
            .find(stmt)
        if (createDbMatch != null) {
          closeOpenDb(commit = true)
          val rawName = sanitizeIdent(createDbMatch.groupValues[1])
          val dbFile = File(dbRootDir, "$rawName.db")
          val alreadyExists = dbFile.exists()
          if (!alreadyExists) {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).close()
            mutated = true
          } else if (!stmt.contains("IF NOT EXISTS", ignoreCase = true) && !autoCreateMissingDb) {
            return SqlScriptReport(
              activeDbAfter = currentDb,
              statementsExecuted = count,
              lastResult = SqlExecutionResult.ErrorResult("Database '$rawName' sudah ada."),
              mutated = mutated,
            )
          }
          currentDb = rawName
          lastResult = SqlExecutionResult.MessageResult("Database '$rawName' siap digunakan.")
          count++
          continue
        }

        val dropDbMatch =
          Regex("^DROP\\s+(?:DATABASE|SCHEMA)\\s+(?:IF\\s+EXISTS\\s+)?`?(\\w+)`?$", RegexOption.IGNORE_CASE)
            .find(stmt)
        if (dropDbMatch != null) {
          closeOpenDb(commit = true)
          val name = sanitizeIdent(dropDbMatch.groupValues[1])
          val res = dropDatabase(name)
          if (res.isFailure && !stmt.contains("IF EXISTS", ignoreCase = true)) {
            return SqlScriptReport(
              activeDbAfter = currentDb,
              statementsExecuted = count,
              lastResult = SqlExecutionResult.ErrorResult(res.exceptionOrNull()?.message ?: "Gagal menghapus database."),
              mutated = mutated,
            )
          }
          if (currentDb == name) {
            currentDb = listDatabases().firstOrNull().orEmpty()
          }
          mutated = true
          lastResult = SqlExecutionResult.MessageResult("Database '$name' dihapus.")
          count++
          continue
        }

        // Handle metadata / session / MySQL-only no-ops before requiring an open DB
        if (isNoOpMysqlStatement(stmt)) {
          count++
          continue
        }

        // Handle non-mutating virtual MySQL info queries cleanly
        val quickMeta = handleVirtualMysqlQuery(stmt, currentDb)
        if (quickMeta != null) {
          lastResult = quickMeta
          count++
          continue
        }

        if (currentDb.isBlank()) {
          if (autoCreateMissingDb) {
            currentDb = "imported_db"
          } else {
            closeOpenDb(commit = false)
            return SqlScriptReport(
              activeDbAfter = currentDb,
              statementsExecuted = count,
              lastResult = SqlExecutionResult.ErrorResult("Pilih atau buat database terlebih dahulu."),
              mutated = mutated,
            )
          }
        }

        val dbFile = File(dbRootDir, "$currentDb.db")
        if (!dbFile.exists() && !autoCreateMissingDb) {
          closeOpenDb(commit = false)
          return SqlScriptReport(
            activeDbAfter = currentDb,
            statementsExecuted = count,
            lastResult = SqlExecutionResult.ErrorResult("File database '$currentDb.db' tidak ditemukan."),
            mutated = mutated,
          )
        }

        val db = getOrOpenDb(currentDb)
        val execRes = executeStatementOnOpenDb(db, currentDb, stmt)
        if (execRes is SqlExecutionResult.ErrorResult) {
          closeOpenDb(commit = false)
          return SqlScriptReport(
            activeDbAfter = currentDb,
            statementsExecuted = count,
            lastResult = execRes,
            mutated = mutated,
          )
        }
        if (execRes is SqlExecutionResult.MessageResult) {
          mutated = true
        }
        lastResult = execRes
        count++
      }

      closeOpenDb(commit = true)
      return SqlScriptReport(
        activeDbAfter = currentDb,
        statementsExecuted = count,
        lastResult =
          if (lastResult is SqlExecutionResult.MessageResult && count > 1) {
            SqlExecutionResult.MessageResult("Berhasil mengeksekusi $count perintah MySQL pada database '$currentDb'.")
          } else {
            lastResult
          },
        mutated = mutated,
      )
    } catch (e: Exception) {
      closeOpenDb(commit = false)
      return SqlScriptReport(
        activeDbAfter = currentDb,
        statementsExecuted = count,
        lastResult = SqlExecutionResult.ErrorResult("SQL Error: ${e.message ?: "Gagal menjalankan skrip."}"),
        mutated = mutated,
      )
    }
  }

  fun executeSql(rawSql: String, activeDb: String): SqlExecutionResult {
    return executeScriptInternal(rawSql, activeDb, autoCreateMissingDb = false).lastResult
  }

  private fun handleVirtualMysqlQuery(sql: String, activeDb: String): SqlExecutionResult? {
    if (Regex("^SELECT\\s+(?:VERSION\\(\\)|@@version)(?:\\s+AS\\s+\\w+)?$", RegexOption.IGNORE_CASE).matches(sql)) {
      return SqlExecutionResult.TableResult(
        headers = listOf("VERSION()"),
        rows = listOf(listOf("8.0.36-DroidXAMPP-MySQL")),
      )
    }
    if (Regex("^SELECT\\s+DATABASE\\(\\)(?:\\s+AS\\s+\\w+)?$", RegexOption.IGNORE_CASE).matches(sql)) {
      return SqlExecutionResult.TableResult(
        headers = listOf("DATABASE()"),
        rows = listOf(listOf(activeDb.ifBlank { "NULL" })),
      )
    }
    if (Regex("^SHOW\\s+(?:DATABASES|SCHEMAS)$", RegexOption.IGNORE_CASE).matches(sql)) {
      return SqlExecutionResult.TableResult(
        headers = listOf("Database"),
        rows = listDatabases().map { listOf(it) },
      )
    }
    val showTablesFromMatch =
      Regex("^SHOW\\s+(?:FULL\\s+)?TABLES(?:\\s+(?:FROM|IN)\\s+`?(\\w+)`?)?$", RegexOption.IGNORE_CASE).find(sql)
    if (showTablesFromMatch != null) {
      val targetDb = showTablesFromMatch.groupValues[1].ifBlank { activeDb }
      if (targetDb.isBlank()) return SqlExecutionResult.ErrorResult("Belum ada database aktif.")
      return SqlExecutionResult.TableResult(
        headers = listOf("Tables_in_$targetDb"),
        rows = listTables(targetDb).map { listOf(it) },
      )
    }
    val describeMatch =
      Regex("^(?:DESCRIBE|DESC|SHOW\\s+(?:FULL\\s+)?COLUMNS\\s+FROM)\\s+`?(?:\\w+\\.)?`?(\\w+)`?$", RegexOption.IGNORE_CASE).find(sql)
    if (describeMatch != null) {
      if (activeDb.isBlank()) return SqlExecutionResult.ErrorResult("Belum ada database aktif.")
      val tbl = sanitizeIdent(describeMatch.groupValues[1])
      val cols = describeTable(activeDb, tbl)
      if (cols.isEmpty()) return SqlExecutionResult.ErrorResult("Tabel '$activeDb.$tbl' tidak ditemukan.")
      return SqlExecutionResult.TableResult(
        headers = listOf("Field", "Type", "Null", "Key", "Default", "Extra"),
        rows = cols.map { listOf(it.field, it.type, it.nullable, it.key, it.defaultVal, it.extra) },
      )
    }
    if (Regex("^SHOW\\s+TABLE\\s+STATUS$", RegexOption.IGNORE_CASE).matches(sql)) {
      if (activeDb.isBlank()) return SqlExecutionResult.ErrorResult("Belum ada database aktif.")
      val tables = listTables(activeDb)
      return SqlExecutionResult.TableResult(
        headers = listOf("Name", "Engine", "Rows", "Collation"),
        rows =
          tables.map { t ->
            val count = readTable(activeDb, t).rows.size
            listOf(t, "InnoDB (MySQL Compat)", count.toString(), "utf8mb4_general_ci")
          },
      )
    }
    val showCreateMatch = Regex("^SHOW\\s+CREATE\\s+TABLE\\s+`?(\\w+)`?$", RegexOption.IGNORE_CASE).find(sql)
    if (showCreateMatch != null) {
      val dbFile = File(dbRootDir, "$activeDb.db")
      if (!dbFile.exists()) return SqlExecutionResult.ErrorResult("Database '$activeDb' tidak ditemukan.")
      val tbl = sanitizeIdent(showCreateMatch.groupValues[1])
      var createSql = ""
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
        db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(tbl)).use { c ->
          if (c.moveToFirst()) createSql = c.getString(0).orEmpty()
        }
      }
      if (createSql.isBlank()) return SqlExecutionResult.ErrorResult("Tabel '$tbl' tidak ditemukan.")
      return SqlExecutionResult.TableResult(
        headers = listOf("Table", "Create Table"),
        rows = listOf(listOf(tbl, createSql)),
      )
    }
    return null
  }

  private fun executeStatementOnOpenDb(
    db: SQLiteDatabase,
    activeDb: String,
    stmt: String,
  ): SqlExecutionResult {
    val truncateMatch = Regex("^TRUNCATE\\s+(?:TABLE\\s+)?`?(?:\\w+\\.)?`?(\\w+)`?$", RegexOption.IGNORE_CASE).find(stmt)
    if (truncateMatch != null) {
      val tbl = sanitizeIdent(truncateMatch.groupValues[1])
      db.execSQL("DELETE FROM ${quoteIdent(tbl)};")
      runCatching { db.execSQL("DELETE FROM sqlite_sequence WHERE name = ?", arrayOf(tbl)) }
      return SqlExecutionResult.MessageResult("Tabel '$tbl' berhasil dikosongkan (TRUNCATE).")
    }

    // Handle MySQL ALTER TABLE (ADD PRIMARY KEY, ADD KEY/INDEX, MODIFY AUTO_INCREMENT, ADD COLUMN, etc.)
    if (Regex("^ALTER\\s+TABLE\\b", RegexOption.IGNORE_CASE).containsMatchIn(stmt)) {
      return executeMysqlAlterTable(db, stmt, activeDb)
    }

    val translatedStatements = transpileMysqlToSqliteStatements(stmt, activeDb)
    if (translatedStatements.isEmpty()) {
      return SqlExecutionResult.MessageResult("Pernyataan MySQL diproses.")
    }

    return try {
      var lastResult: SqlExecutionResult = SqlExecutionResult.MessageResult("Kueri berhasil dieksekusi.")
      for (sql in translatedStatements) {
        val isQuery = Regex("^(SELECT|PRAGMA|EXPLAIN|WITH)\\b", RegexOption.IGNORE_CASE).containsMatchIn(sql)
        if (isQuery) {
          db.rawQuery(sql, null).use { c ->
            val headers = (0 until c.columnCount).map { c.getColumnName(it) }
            val rows = mutableListOf<List<String>>()
            while (c.moveToNext()) {
              rows.add(
                (0 until c.columnCount).map { i ->
                  if (c.isNull(i)) "NULL" else c.getString(i).orEmpty()
                }
              )
            }
            lastResult = SqlExecutionResult.TableResult(headers = headers, rows = rows)
          }
        } else {
          db.execSQL(sql)
          lastResult = SqlExecutionResult.MessageResult("Kueri berhasil dieksekusi.")
        }
      }
      lastResult
    } catch (e: Exception) {
      SqlExecutionResult.ErrorResult("SQL Error: ${e.message ?: "Kueri tidak valid."}\nPada: ${stmt.take(160)}")
    }
  }

  private fun executeMysqlAlterTable(
    db: SQLiteDatabase,
    rawAlter: String,
    activeDb: String,
  ): SqlExecutionResult {
    val m = Regex("^ALTER\\s+TABLE\\s+`?(?:(\\w+)\\.)?`?(\\w+)`?\\s+(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(rawAlter.trim())
      ?: return SqlExecutionResult.MessageResult("ALTER TABLE dilewati.")
    val rawTbl = sanitizeIdent(m.groupValues[2])
    val body = m.groupValues[3].trim()
    val clauses = splitTopLevelComma(body)

    return try {
      for (rawClause in clauses) {
        val clause = rawClause.trim()
        if (clause.isEmpty()) continue
        when {
          Regex("^AUTO_INCREMENT\\s*=\\s*\\d+$", RegexOption.IGNORE_CASE).matches(clause) -> Unit
          Regex("^ADD\\s+PRIMARY\\s+KEY\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> {
            val colsRaw = Regex("^ADD\\s+PRIMARY\\s+KEY\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(clause)!!.groupValues[1]
            val cols = cleanColumnNameList(colsRaw)
            if (cols.size == 1) {
              ensureColumnAutoIncrementPrimaryKey(db, rawTbl, cols.first(), promoteOnlyIfNotPk = true)
            } else if (cols.isNotEmpty()) {
              val idxCols = cols.joinToString(", ") { quoteIdent(it) }
              db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ${quoteIdent("pk_${rawTbl}")} ON ${quoteIdent(rawTbl)} ($idxCols)")
            }
          }
          Regex("^ADD\\s+UNIQUE\\s+(?:KEY|INDEX)?\\s*(?:`?(\\w+)`?\\s*)?\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> {
            val rm = Regex("^ADD\\s+UNIQUE\\s+(?:KEY|INDEX)?\\s*(?:`?(\\w+)`?\\s*)?\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(clause)!!
            val idxName = rm.groupValues[1].ifBlank { "uniq_${rawTbl}_${System.nanoTime() % 10000}" }
            val cols = cleanColumnNameList(rm.groupValues[2]).joinToString(", ") { quoteIdent(it) }
            if (cols.isNotEmpty()) {
              db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ${quoteIdent("${rawTbl}_$idxName")} ON ${quoteIdent(rawTbl)} ($cols)")
            }
          }
          Regex("^ADD\\s+(?:FULLTEXT\\s+|SPATIAL\\s+)?(?:KEY|INDEX)\\s+`?(\\w+)`?\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> {
            val rm = Regex("^ADD\\s+(?:FULLTEXT\\s+|SPATIAL\\s+)?(?:KEY|INDEX)\\s+`?(\\w+)`?\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(clause)!!
            val idxName = rm.groupValues[1]
            val cols = cleanColumnNameList(rm.groupValues[2]).joinToString(", ") { quoteIdent(it) }
            if (cols.isNotEmpty()) {
              db.execSQL("CREATE INDEX IF NOT EXISTS ${quoteIdent("${rawTbl}_$idxName")} ON ${quoteIdent(rawTbl)} ($cols)")
            }
          }
          Regex("^ADD\\s+(?:CONSTRAINT|FOREIGN\\s+KEY)\\b", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> Unit
          Regex("^(?:MODIFY|CHANGE)\\s+(?:COLUMN\\s+)?`?(\\w+)`?\\b(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).containsMatchIn(clause) -> {
            val rm = Regex("^(?:MODIFY|CHANGE)\\s+(?:COLUMN\\s+)?`?(\\w+)`?\\b(.*)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(clause)!!
            val colName = sanitizeIdent(rm.groupValues[1])
            val rest = rm.groupValues[2]
            if (rest.contains("AUTO_INCREMENT", ignoreCase = true)) {
              ensureColumnAutoIncrementPrimaryKey(db, rawTbl, colName, promoteOnlyIfNotPk = false)
            }
          }
          Regex("^ADD\\s+(?:COLUMN\\s+)?(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).containsMatchIn(clause) -> {
            val colRaw = Regex("^ADD\\s+(?:COLUMN\\s+)?(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(clause)!!.groupValues[1]
              .replace(Regex("\\s+(?:AFTER\\s+`?\\w+`?|FIRST)\\s*$", RegexOption.IGNORE_CASE), "")
            val convertedCol = convertMysqlColumnDef(colRaw, emptySet())
            if (convertedCol.isNotBlank()) {
              db.execSQL("ALTER TABLE ${quoteIdent(rawTbl)} ADD COLUMN $convertedCol")
            }
          }
          Regex("^DROP\\s+(?:PRIMARY\\s+KEY|FOREIGN\\s+KEY)\\b", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> Unit
          Regex("^DROP\\s+(?:INDEX|KEY)\\s+`?(\\w+)`?", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> {
            val idx = sanitizeIdent(Regex("^DROP\\s+(?:INDEX|KEY)\\s+`?(\\w+)`?", RegexOption.IGNORE_CASE).find(clause)!!.groupValues[1])
            db.execSQL("DROP INDEX IF EXISTS ${quoteIdent("${rawTbl}_$idx")}")
          }
          Regex("^DROP\\s+(?:COLUMN\\s+)?`?(\\w+)`?", RegexOption.IGNORE_CASE).containsMatchIn(clause) -> {
            val col = sanitizeIdent(Regex("^DROP\\s+(?:COLUMN\\s+)?`?(\\w+)`?", RegexOption.IGNORE_CASE).find(clause)!!.groupValues[1])
            db.execSQL("ALTER TABLE ${quoteIdent(rawTbl)} DROP COLUMN ${quoteIdent(col)}")
          }
          Regex("^ENABLE\\s+KEYS$|^DISABLE\\s+KEYS$", RegexOption.IGNORE_CASE).matches(clause) -> Unit
        }
      }
      SqlExecutionResult.MessageResult("ALTER TABLE '$rawTbl' berhasil diterapkan.")
    } catch (e: Exception) {
      SqlExecutionResult.ErrorResult("SQL Error (ALTER TABLE $rawTbl): ${e.message}")
    }
  }

  private fun ensureColumnAutoIncrementPrimaryKey(
    db: SQLiteDatabase,
    tableName: String,
    colName: String,
    promoteOnlyIfNotPk: Boolean,
  ) {
    var createSql = ""
    db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name=?", arrayOf(tableName)).use { c ->
      if (c.moveToFirst()) createSql = c.getString(0).orEmpty()
    }
    if (createSql.isBlank()) return
    if (createSql.contains("AUTOINCREMENT", ignoreCase = true)) return
    if (promoteOnlyIfNotPk && createSql.contains("PRIMARY KEY", ignoreCase = true)) return

    val indexSqls = mutableListOf<String>()
    db.rawQuery("SELECT sql FROM sqlite_master WHERE type='index' AND tbl_name=? AND sql IS NOT NULL", arrayOf(tableName)).use { c ->
      while (c.moveToNext()) {
        val idxSql = c.getString(0)
        if (!idxSql.isNullOrBlank()) indexSqls.add(idxSql)
      }
    }

    val colNames = mutableListOf<String>()
    val colDefs = mutableListOf<String>()
    db.rawQuery("PRAGMA table_info(${quoteIdent(tableName)})", null).use { c ->
      val nameIdx = c.getColumnIndex("name")
      val typeIdx = c.getColumnIndex("type")
      val notNullIdx = c.getColumnIndex("notnull")
      val dfltIdx = c.getColumnIndex("dflt_value")
      while (c.moveToNext()) {
        val cName = c.getString(nameIdx)
        val cType = c.getString(typeIdx).orEmpty().ifBlank { "TEXT" }
        val notNull = c.getInt(notNullIdx) == 1
        val dfltVal = if (dfltIdx >= 0 && !c.isNull(dfltIdx)) c.getString(dfltIdx) else null
        colNames.add(cName)
        if (cName.equals(colName, ignoreCase = true)) {
          colDefs.add("${quoteIdent(cName)} INTEGER PRIMARY KEY AUTOINCREMENT")
        } else {
          val defaultClause = if (!dfltVal.isNullOrBlank()) " DEFAULT $dfltVal" else ""
          colDefs.add("${quoteIdent(cName)} $cType${if (notNull) " NOT NULL" else ""}$defaultClause")
        }
      }
    }
    if (colDefs.isEmpty()) return
    val tmpName = "_droid_tmp_${tableName}"
    val colsCsv = colNames.joinToString(", ") { quoteIdent(it) }
    db.execSQL("DROP TABLE IF EXISTS ${quoteIdent(tmpName)}")
    db.execSQL("CREATE TABLE ${quoteIdent(tmpName)} (${colDefs.joinToString(", ")})")
    db.execSQL("INSERT INTO ${quoteIdent(tmpName)} ($colsCsv) SELECT $colsCsv FROM ${quoteIdent(tableName)}")
    db.execSQL("DROP TABLE ${quoteIdent(tableName)}")
    db.execSQL("ALTER TABLE ${quoteIdent(tmpName)} RENAME TO ${quoteIdent(tableName)}")
    indexSqls.forEach { idxSql -> db.execSQL(idxSql) }
  }

  private fun isNoOpMysqlStatement(stmt: String): Boolean {
    val trimmed = stmt.trim()
    return Regex(
      "^(?:SET\\s+|LOCK\\s+TABLES\\b|UNLOCK\\s+TABLES\\b|START\\s+TRANSACTION\\b|BEGIN(?:\\s+WORK)?$|COMMIT\\b|ROLLBACK\\b|DELIMITER\\b|ANALYZE\\s+TABLE\\b|OPTIMIZE\\s+TABLE\\b|FLUSH\\b|CREATE\\s+(?:DEFINER\\s*=\\s*\\S+\\s+)?(?:PROCEDURE|FUNCTION|EVENT|TRIGGER)\\b)",
      RegexOption.IGNORE_CASE,
    ).containsMatchIn(trimmed)
  }

  internal fun transpileMysqlToSqliteStatements(rawSql: String, activeDb: String): List<String> {
    val sql = stripLeadingSqlComments(rawSql).trim().trimEnd(';').trim()
    if (sql.isEmpty() || isNoOpMysqlStatement(sql)) return emptyList()

    // Multi-table DROP TABLE a, b
    val dropMatch =
      Regex("^DROP\\s+(?:TEMPORARY\\s+)?TABLE\\s+(IF\\s+EXISTS\\s+)?(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(sql)
    if (dropMatch != null) {
      val ifExists = if (dropMatch.groupValues[1].isNotBlank()) "IF EXISTS " else ""
      val tables = dropMatch.groupValues[2].split(',').map { raw ->
        val clean = raw.trim().replace("`", "").substringAfterLast('.')
        sanitizeIdent(clean)
      }.filter { it.isNotBlank() }
      return tables.map { "DROP TABLE $ifExists${quoteIdent(it)}" }
    }

    // CREATE TABLE (...)
    if (Regex("^CREATE\\s+(?:TEMPORARY\\s+)?TABLE\\b", RegexOption.IGNORE_CASE).containsMatchIn(sql)) {
      return transpileCreateTable(sql)
    }

    // CREATE VIEW (strip MySQL ALGORITHM / DEFINER / SQL SECURITY)
    if (Regex("^CREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:ALGORITHM\\s*=\\s*\\w+\\s+)?(?:DEFINER\\s*=\\s*\\S+\\s+)?(?:SQL\\s+SECURITY\\s+\\w+\\s+)?VIEW\\b", RegexOption.IGNORE_CASE).containsMatchIn(sql)) {
      val viewClean =
        sql
          .replace(Regex("\\bOR\\s+REPLACE\\s+", RegexOption.IGNORE_CASE), "")
          .replace(Regex("\\bALGORITHM\\s*=\\s*\\w+\\s+", RegexOption.IGNORE_CASE), "")
          .replace(Regex("\\bDEFINER\\s*=\\s*\\S+\\s+", RegexOption.IGNORE_CASE), "")
          .replace(Regex("\\bSQL\\s+SECURITY\\s+\\w+\\s+", RegexOption.IGNORE_CASE), "")
      return listOf(convertMysqlDmlExpressions(viewClean, activeDb))
    }

    // CREATE [UNIQUE] INDEX ... USING BTREE
    if (Regex("^CREATE\\s+(?:UNIQUE\\s+)?INDEX\\b", RegexOption.IGNORE_CASE).containsMatchIn(sql)) {
      val idxClean =
        sql
          .replace(Regex("\\s+USING\\s+(?:BTREE|HASH)\\b", RegexOption.IGNORE_CASE), "")
          .replace(Regex("(`?\\w+`?)\\s*\\(\\s*\\d+\\s*\\)"), "$1")
      return listOf(convertMysqlDmlExpressions(idxClean, activeDb))
    }

    return listOf(convertMysqlDmlExpressions(sql, activeDb))
  }

  private fun transpileCreateTable(sql: String): List<String> {
    val headerRegex =
      Regex("^CREATE\\s+(?:TEMPORARY\\s+)?TABLE\\s+(IF\\s+NOT\\s+EXISTS\\s+)?`?(?:(\\w+)\\.)?`?(\\w+)`?\\s*\\(", RegexOption.IGNORE_CASE)
    val hm = headerRegex.find(sql) ?: return listOf(convertMysqlDmlExpressions(sql, ""))
    val ifNotExists = if (hm.groupValues[1].isNotBlank()) "IF NOT EXISTS " else ""
    val tblName = sanitizeIdent(hm.groupValues[3])
    val openIdx = hm.range.last
    val closeIdx = findMatchingParen(sql, openIdx)
    if (closeIdx <= openIdx) return listOf(convertMysqlDmlExpressions(sql, ""))

    val innerBody = sql.substring(openIdx + 1, closeIdx)
    val items = splitTopLevelComma(innerBody)

    // Pass 1: discover PRIMARY KEY columns
    val pkCols = linkedSetOf<String>()
    for (item in items) {
      val t = item.trim()
      val pkMatch = Regex("^PRIMARY\\s+KEY\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(t)
      if (pkMatch != null) {
        pkCols.addAll(cleanColumnNameList(pkMatch.groupValues[1]))
      }
    }

    val tableDefs = mutableListOf<String>()
    val postIndexes = mutableListOf<String>()
    var singlePkHandledInline = false

    for (rawItem in items) {
      val item = rawItem.trim()
      if (item.isEmpty()) continue

      when {
        Regex("^PRIMARY\\s+KEY\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(item) -> {
          if (!(pkCols.size == 1 && singlePkHandledInline)) {
            val cols = cleanColumnNameList(Regex("^PRIMARY\\s+KEY\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(item)!!.groupValues[1])
            if (cols.isNotEmpty()) {
              tableDefs.add("PRIMARY KEY (${cols.joinToString(", ") { quoteIdent(it) }})")
            }
          }
        }
        Regex("^UNIQUE\\s+(?:KEY|INDEX)?\\s*(?:`?\\w+`?\\s*)?\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(item) -> {
          val rm = Regex("^UNIQUE\\s+(?:KEY|INDEX)?\\s*(?:`?\\w+`?\\s*)?\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(item)!!
          val cols = cleanColumnNameList(rm.groupValues[1])
          if (cols.isNotEmpty()) {
            tableDefs.add("UNIQUE (${cols.joinToString(", ") { quoteIdent(it) }})")
          }
        }
        Regex("^(?:FULLTEXT\\s+|SPATIAL\\s+)?(?:KEY|INDEX)\\s+`?(\\w+)`?\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).containsMatchIn(item) -> {
          val rm = Regex("^(?:FULLTEXT\\s+|SPATIAL\\s+)?(?:KEY|INDEX)\\s+`?(\\w+)`?\\s*\\(([^)]+)\\)", RegexOption.IGNORE_CASE).find(item)!!
          val idxName = sanitizeIdent(rm.groupValues[1])
          val cols = cleanColumnNameList(rm.groupValues[2])
          if (cols.isNotEmpty()) {
            postIndexes.add(
              "CREATE INDEX IF NOT EXISTS ${quoteIdent("${tblName}_$idxName")} ON ${quoteIdent(tblName)} (${cols.joinToString(", ") { quoteIdent(it) }})"
            )
          }
        }
        Regex("^(?:CONSTRAINT\\s+`?\\w+`?\\s+)?FOREIGN\\s+KEY\\b", RegexOption.IGNORE_CASE).containsMatchIn(item) -> {
          val fkMatch =
            Regex(
              "^(?:CONSTRAINT\\s+`?\\w+`?\\s+)?FOREIGN\\s+KEY\\s*(?:`?\\w+`?\\s*)?\\(([^)]+)\\)\\s*REFERENCES\\s+`?(?:\\w+\\.)?`?(\\w+)`?\\s*\\(([^)]+)\\)(.*)$",
              setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
            ).find(item)
          if (fkMatch != null) {
            val fkCols = cleanColumnNameList(fkMatch.groupValues[1]).joinToString(", ") { quoteIdent(it) }
            val refTbl = quoteIdent(sanitizeIdent(fkMatch.groupValues[2]))
            val refCols = cleanColumnNameList(fkMatch.groupValues[3]).joinToString(", ") { quoteIdent(it) }
            val actions =
              fkMatch.groupValues[4]
                .replace(Regex("\\bON\\s+(?:DELETE|UPDATE)\\s+(?:CASCADE|SET\\s+NULL|RESTRICT|NO\\s+ACTION|SET\\s+DEFAULT)\\b", RegexOption.IGNORE_CASE)) { it.value.uppercase() }
                .trim()
            val validActions =
              Regex("ON\\s+(?:DELETE|UPDATE)\\s+(?:CASCADE|SET\\s+NULL|RESTRICT|NO\\s+ACTION|SET\\s+DEFAULT)", RegexOption.IGNORE_CASE)
                .findAll(actions)
                .joinToString(" ") { it.value }
            tableDefs.add("FOREIGN KEY ($fkCols) REFERENCES $refTbl ($refCols) $validActions".trim())
          }
        }
        Regex("^(?:CONSTRAINT\\s+`?\\w+`?\\s+)?CHECK\\s*\\(", RegexOption.IGNORE_CASE).containsMatchIn(item) -> {
          tableDefs.add(convertMysqlLiteralsAndBackticks(item))
        }
        else -> {
          val hadAutoInc = Regex("\\bAUTO_INCREMENT\\b", RegexOption.IGNORE_CASE).containsMatchIn(item)
          val colName = sanitizeIdent(item.trimStart('`', '"').substringBefore(' ').substringBefore('`').substringBefore('"'))
          val converted = convertMysqlColumnDef(item, pkCols)
          if (hadAutoInc && pkCols.size == 1 && pkCols.first().equals(colName, ignoreCase = true)) {
            singlePkHandledInline = true
          } else if (converted.contains("PRIMARY KEY", ignoreCase = true) && pkCols.size == 1 && pkCols.first().equals(colName, ignoreCase = true)) {
            singlePkHandledInline = true
          }
          if (converted.isNotBlank()) tableDefs.add(converted)
        }
      }
    }

    val createStmt = "CREATE TABLE $ifNotExists${quoteIdent(tblName)} (${tableDefs.joinToString(", ")})"
    return listOf(createStmt) + postIndexes
  }

  private fun convertMysqlColumnDef(rawDef: String, pkCols: Set<String>): String {
    val trimmed = rawDef.trim()
    val nameMatch = Regex("^`?(\\w+)`?\\s+(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(trimmed)
      ?: return convertMysqlLiteralsAndBackticks(trimmed)
    val colName = sanitizeIdent(nameMatch.groupValues[1])
    var spec = nameMatch.groupValues[2].trim()

    val hasAutoInc = Regex("\\bAUTO_INCREMENT\\b", RegexOption.IGNORE_CASE).containsMatchIn(spec)
    val hasPrimaryKey = Regex("\\bPRIMARY\\s+KEY\\b", RegexOption.IGNORE_CASE).containsMatchIn(spec)
    val isSingleTablePk = pkCols.size == 1 && pkCols.first().equals(colName, ignoreCase = true)

    // Strip MySQL-only column modifiers
    spec =
      spec
        .replace(Regex("\\bCHARACTER\\s+SET\\s+[\\w_]+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bCHARSET\\s+[\\w_]+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bCOLLATE\\s+[\\w_]+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bUNSIGNED\\b", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bZEROFILL\\b", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bON\\s+UPDATE\\s+CURRENT_TIMESTAMP(?:\\s*\\(\\s*\\d*\\s*\\))?", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bCOMMENT\\s+'(?:[^'\\\\]|\\\\.|'')*'", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\bAUTO_INCREMENT\\b", RegexOption.IGNORE_CASE), "")

    // Convert ENUM(...) / SET(...)
    spec = spec.replace(Regex("^(?:ENUM|SET)\\s*\\((?:[^'()]+|'(?:[^'\\\\]|\\\\.|'')*')*\\)", RegexOption.IGNORE_CASE), "TEXT")

    // Convert standard MySQL column types
    spec =
      spec
        .replace(Regex("^TINYINT\\s*\\(\\s*1\\s*\\)", RegexOption.IGNORE_CASE), "INTEGER")
        .replace(Regex("^(?:BOOL|BOOLEAN)\\b", RegexOption.IGNORE_CASE), "INTEGER")
        .replace(Regex("^(?:BIG|MEDIUM|SMALL|TINY)?INT(?:EGER)?(?:\\s*\\(\\s*\\d+\\s*\\))?", RegexOption.IGNORE_CASE), "INTEGER")
        .replace(Regex("^(?:DECIMAL|NUMERIC|DOUBLE|FLOAT|REAL)(?:\\s*\\(\\s*\\d+(?:\\s*,\\s*\\d+)?\\s*\\))?(?:\\s+PRECISION)?", RegexOption.IGNORE_CASE), "REAL")
        .replace(Regex("^(?:LONG|MEDIUM|TINY)?BLOB\\b|(?:VAR)?BINARY\\s*\\(\\s*\\d+\\s*\\)", RegexOption.IGNORE_CASE), "BLOB")
        .replace(Regex("^(?:N?VAR)?CHAR\\s*\\(\\s*\\d+\\s*\\)|(?:LONG|MEDIUM|TINY)?TEXT\\b|JSON\\b|DATETIME(?:\\s*\\(\\s*\\d+\\s*\\))?|TIMESTAMP(?:\\s*\\(\\s*\\d+\\s*\\))?|DATE\\b|TIME(?:\\s*\\(\\s*\\d+\\s*\\))?|YEAR(?:\\s*\\(\\s*\\d+\\s*\\))?", RegexOption.IGNORE_CASE), "TEXT")

    // Normalize DEFAULT expressions
    spec =
      spec
        .replace(Regex("\\bDEFAULT\\s+(?:CURRENT_TIMESTAMP|NOW)\\s*\\(\\s*\\d*\\s*\\)", RegexOption.IGNORE_CASE), "DEFAULT CURRENT_TIMESTAMP")
        .replace(Regex("\\s+"), " ")
        .trim()

    spec = convertMysqlLiteralsAndBackticks(spec)

    return if (hasAutoInc && (hasPrimaryKey || isSingleTablePk)) {
      "${quoteIdent(colName)} INTEGER PRIMARY KEY AUTOINCREMENT"
    } else if (hasAutoInc) {
      "${quoteIdent(colName)} INTEGER PRIMARY KEY AUTOINCREMENT"
    } else if (isSingleTablePk && !hasPrimaryKey && spec.startsWith("INTEGER", ignoreCase = true)) {
      val cleanRest = spec.removePrefix("INTEGER").removePrefix("integer").trim()
      "${quoteIdent(colName)} INTEGER PRIMARY KEY ${cleanRest}".trim()
    } else {
      "${quoteIdent(colName)} $spec".trim()
    }
  }

  private fun convertMysqlDmlExpressions(rawSql: String, activeDb: String): String {
    var out = rawSql.trim()
    // Strip activeDb.`table` prefix -> `table`
    if (activeDb.isNotBlank()) {
      out = out.replace(Regex("`?${Regex.escape(activeDb)}`?\\s*\\.\\s*(`?\\w+`?)", RegexOption.IGNORE_CASE), "$1")
    }
    out =
      out
        .replace(Regex("^INSERT\\s+IGNORE\\s+INTO\\b", RegexOption.IGNORE_CASE), "INSERT OR IGNORE INTO")
        .replace(Regex("\\bNOW\\s*\\(\\s*\\)", RegexOption.IGNORE_CASE), "CURRENT_TIMESTAMP")

    // Handle INSERT ... ON DUPLICATE KEY UPDATE -> INSERT OR REPLACE
    val dupIdx = out.indexOf("ON DUPLICATE KEY UPDATE", ignoreCase = true)
    if (dupIdx > 0 && out.trimStart().startsWith("INSERT", ignoreCase = true)) {
      out = out.substring(0, dupIdx).trim().replaceFirst(Regex("^INSERT\\s+(?:OR\\s+IGNORE\\s+)?INTO", RegexOption.IGNORE_CASE), "INSERT OR REPLACE INTO")
    }
    return convertMysqlLiteralsAndBackticks(out)
  }

  /**
   * Converts MySQL backtick identifiers `` `col` `` -> `"col"` and MySQL backslash-escaped
   * single-quoted string literals `'a\'b\\c\nd'` -> SQLite `'a''b\c<newline>d'`.
   */
  internal fun convertMysqlLiteralsAndBackticks(sql: String): String {
    val sb = StringBuilder(sql.length)
    var i = 0
    val n = sql.length
    while (i < n) {
      val ch = sql[i]
      when {
        ch == '`' -> {
          sb.append('"')
          i++
          while (i < n) {
            val c = sql[i]
            if (c == '`') {
              if (i + 1 < n && sql[i + 1] == '`') {
                sb.append("\"\"")
                i += 2
              } else {
                sb.append('"')
                i++
                break
              }
            } else {
              sb.append(c)
              i++
            }
          }
        }
        ch == '\'' -> {
          sb.append('\'')
          i++
          while (i < n) {
            val c = sql[i]
            if (c == '\\' && i + 1 < n) {
              val next = sql[i + 1]
              when (next) {
                '\'' -> sb.append("''")
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                '0' -> sb.append('\u0000')
                else -> sb.append(next)
              }
              i += 2
            } else if (c == '\'') {
              if (i + 1 < n && sql[i + 1] == '\'') {
                sb.append("''")
                i += 2
              } else {
                sb.append('\'')
                i++
                break
              }
            } else {
              sb.append(c)
              i++
            }
          }
        }
        else -> {
          sb.append(ch)
          i++
        }
      }
    }
    return sb.toString()
  }

  private fun findMatchingParen(s: String, openIdx: Int): Int {
    var depth = 0
    var inSingle = false
    var inDouble = false
    var inBacktick = false
    var i = openIdx
    while (i < s.length) {
      val ch = s[i]
      when {
        inSingle -> {
          if (ch == '\\' && i + 1 < s.length) {
            i += 2
            continue
          }
          if (ch == '\'' && i + 1 < s.length && s[i + 1] == '\'') {
            i += 2
            continue
          }
          if (ch == '\'') inSingle = false
        }
        inDouble -> {
          if (ch == '\\' && i + 1 < s.length) {
            i += 2
            continue
          }
          if (ch == '"') inDouble = false
        }
        inBacktick -> {
          if (ch == '`') inBacktick = false
        }
        ch == '\'' -> inSingle = true
        ch == '"' -> inDouble = true
        ch == '`' -> inBacktick = true
        ch == '(' -> depth++
        ch == ')' -> {
          depth--
          if (depth == 0) return i
        }
      }
      i++
    }
    return -1
  }

  private fun splitTopLevelComma(body: String): List<String> {
    val result = mutableListOf<String>()
    val cur = StringBuilder()
    var depth = 0
    var inSingle = false
    var inDouble = false
    var inBacktick = false
    var i = 0
    while (i < body.length) {
      val ch = body[i]
      when {
        inSingle -> {
          cur.append(ch)
          if (ch == '\\' && i + 1 < body.length) {
            cur.append(body[i + 1])
            i += 2
            continue
          }
          if (ch == '\'' && i + 1 < body.length && body[i + 1] == '\'') {
            cur.append('\'')
            i += 2
            continue
          }
          if (ch == '\'') inSingle = false
        }
        inDouble -> {
          cur.append(ch)
          if (ch == '\\' && i + 1 < body.length) {
            cur.append(body[i + 1])
            i += 2
            continue
          }
          if (ch == '"') inDouble = false
        }
        inBacktick -> {
          cur.append(ch)
          if (ch == '`') inBacktick = false
        }
        ch == '\'' -> {
          inSingle = true
          cur.append(ch)
        }
        ch == '"' -> {
          inDouble = true
          cur.append(ch)
        }
        ch == '`' -> {
          inBacktick = true
          cur.append(ch)
        }
        ch == '(' -> {
          depth++
          cur.append(ch)
        }
        ch == ')' -> {
          if (depth > 0) depth--
          cur.append(ch)
        }
        ch == ',' && depth == 0 -> {
          result.add(cur.toString())
          cur.clear()
        }
        else -> cur.append(ch)
      }
      i++
    }
    if (cur.isNotBlank()) result.add(cur.toString())
    return result
  }

  private fun cleanColumnNameList(colsRaw: String): List<String> =
    colsRaw.split(',').mapNotNull { part ->
      val stripped = part.trim().replace("`", "").replace("\"", "").replace(Regex("\\(\\d+\\)$"), "").replace(Regex("\\s+(?:ASC|DESC)$", RegexOption.IGNORE_CASE), "")
      sanitizeIdent(stripped).takeIf { it.isNotBlank() }
    }

  internal fun splitSqlStatements(script: String): List<String> {
    val result = mutableListOf<String>()
    val cur = StringBuilder()
    var inSingle = false
    var inDouble = false
    var inBacktick = false
    var inLineComment = false
    var inBlockComment = false
    var i = 0
    val n = script.length
    while (i < n) {
      val ch = script[i]
      val next = if (i + 1 < n) script[i + 1] else '\u0000'
      when {
        inLineComment -> {
          if (ch == '\n') inLineComment = false
        }
        inBlockComment -> {
          if (ch == '*' && next == '/') {
            inBlockComment = false
            if (cur.isNotEmpty() && !cur.last().isWhitespace()) cur.append(' ')
            i++
          }
        }
        inSingle -> {
          cur.append(ch)
          if (ch == '\\' && i + 1 < n) {
            cur.append(next)
            i += 2
            continue
          } else if (ch == '\'' && next == '\'') {
            cur.append(next)
            i += 2
            continue
          } else if (ch == '\'') {
            inSingle = false
          }
        }
        inDouble -> {
          cur.append(ch)
          if (ch == '\\' && i + 1 < n) {
            cur.append(next)
            i += 2
            continue
          } else if (ch == '"') {
            inDouble = false
          }
        }
        inBacktick -> {
          cur.append(ch)
          if (ch == '`') inBacktick = false
        }
        ch == '-' && next == '-' -> {
          inLineComment = true
          i++
        }
        ch == '#' -> {
          inLineComment = true
        }
        ch == '/' && next == '*' -> {
          inBlockComment = true
          i++
        }
        ch == '\'' -> {
          inSingle = true
          cur.append(ch)
        }
        ch == '"' -> {
          inDouble = true
          cur.append(ch)
        }
        ch == '`' -> {
          inBacktick = true
          cur.append(ch)
        }
        ch == ';' -> {
          val stmt = cur.toString().trim()
          if (stmt.isNotEmpty()) result.add(stmt)
          cur.clear()
        }
        else -> cur.append(ch)
      }
      i++
    }
    val tail = cur.toString().trim()
    if (tail.isNotEmpty()) result.add(tail)
    return result
  }

  private fun stripLeadingSqlComments(sql: String): String {
    var rest = sql.trimStart()
    while (true) {
      when {
        rest.startsWith("--") || rest.startsWith("#") -> {
          val nl = rest.indexOf('\n')
          rest = if (nl < 0) "" else rest.substring(nl + 1).trimStart()
        }
        rest.startsWith("/*") -> {
          val close = rest.indexOf("*/")
          rest = if (close < 0) "" else rest.substring(close + 2).trimStart()
        }
        else -> return rest
      }
    }
  }

  fun importDatabasesFromSnapshot(snapshot: Map<String, Map<String, DbTable>>) {
    snapshot.forEach { (dbName, tables) ->
      val cleanDb = sanitizeIdent(dbName).ifBlank { "imported_db" }
      val dbFile = File(dbRootDir, "$cleanDb.db")
      if (dbFile.exists()) dbFile.delete()
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
        tables.forEach { (tblName, tbl) ->
          val cleanTbl = sanitizeIdent(tblName).ifBlank { return@forEach }
          if (tbl.columns.isEmpty()) return@forEach
          val colsDef =
            tbl.columns.joinToString(", ") { col ->
              val c = sanitizeIdent(col)
              if (c.equals("id", ignoreCase = true)) "id INTEGER PRIMARY KEY AUTOINCREMENT"
              else "${quoteIdent(c)} TEXT"
            }
          db.execSQL("CREATE TABLE IF NOT EXISTS ${quoteIdent(cleanTbl)} ($colsDef);")
          tbl.rows.forEach { row ->
            val cv = ContentValues()
            tbl.columns.forEach { col ->
              val v = row[col]
              if (v != null) cv.put(sanitizeIdent(col), v)
            }
            db.insert(cleanTbl, null, cv)
          }
        }
      }
    }
  }

  private fun sanitizeIdent(name: String): String =
    name.trim().replace(Regex("[^a-zA-Z0-9_]"), "_")

  private fun quoteIdent(ident: String): String = "\"${ident.replace("\"", "\"\"")}\""
}
