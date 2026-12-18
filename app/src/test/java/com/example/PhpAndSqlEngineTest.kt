package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.LocalSqlDatabaseManager
import com.example.engine.PhpAndSqlEngine
import com.example.engine.SqlExecutionResult
import com.example.engine.TerminalEngine
import com.example.engine.TerminalLineKind
import com.example.server.HttpRequestContext
import com.example.server.PhpMyAdminHandler
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhpAndSqlEngineTest {

  @Test
  fun `executePhp evaluates variables, $_GET, and echo`() {
    val php = """<?php ${'$'}nama = "DroidXAMPP"; echo "<h1>" . ${'$'}nama . " " . ${'$'}_GET['v'] . "</h1>"; ?>"""
    val out = PhpAndSqlEngine.executePhp(php, phpEnabled = true, queryParams = mapOf("v" to "2.0"))
    assertEquals("<h1>DroidXAMPP 2.0</h1>", out)
  }

  @Test
  fun `local mysql-compat database executes select, insert, describe, and script`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbManager = LocalSqlDatabaseManager(context)
    dbManager.resetAllDatabases()

    val res = dbManager.executeSql("SELECT nama, harga FROM produk WHERE harga > 80000;", "db_toko")
    assertTrue(res is SqlExecutionResult.TableResult)
    val table = res as SqlExecutionResult.TableResult
    assertEquals(listOf("nama", "harga"), table.headers)
    assertEquals(2, table.rows.size)

    val desc = dbManager.executeSql("DESCRIBE produk;", "db_toko")
    assertTrue(desc is SqlExecutionResult.TableResult)
    assertEquals(listOf("Field", "Type", "Null", "Key", "Default", "Extra"), (desc as SqlExecutionResult.TableResult).headers)

    val report =
      dbManager.executeScript(
        """
        CREATE DATABASE IF NOT EXISTS db_test;
        USE db_test;
        CREATE TABLE item (id INT AUTO_INCREMENT PRIMARY KEY, label VARCHAR(100));
        INSERT INTO item (label) VALUES ('Tes MySQL');
        SELECT label FROM item;
        """.trimIndent(),
        "db_toko",
      )
    assertEquals("db_test", report.activeDbAfter)
    assertTrue(report.lastResult is SqlExecutionResult.TableResult)
    assertEquals(listOf(listOf("Tes MySQL")), (report.lastResult as SqlExecutionResult.TableResult).rows)
  }

  @Test
  fun `phpmyadmin handler serves UI and status JSON`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbManager = LocalSqlDatabaseManager(context)
    dbManager.resetAllDatabases()

    val handler =
      PhpMyAdminHandler(
        sqlDbManager = dbManager,
        isMysqlRunningProvider = { true },
        mysqlPortProvider = { 3306 },
        onDatabaseMutated = {},
      )

    val pageResp =
      handler.handle(
        HttpRequestContext(
          method = "GET",
          path = "/phpmyadmin/",
          queryParams = emptyMap(),
          postParams = emptyMap(),
          bodyText = "",
          contentType = "",
        )
      )
    assertTrue(pageResp != null && pageResp.statusCode == 200)
    assertTrue(String(pageResp!!.body, Charsets.UTF_8).contains("php<span>MyAdmin</span>"))

    val apiResp =
      handler.handle(
        HttpRequestContext(
          method = "GET",
          path = "/phpmyadmin/api/status",
          queryParams = emptyMap(),
          postParams = emptyMap(),
          bodyText = "",
          contentType = "",
        )
      )
    assertTrue(apiResp != null && apiResp.statusCode == 200)
    assertTrue(String(apiResp!!.body, Charsets.UTF_8).contains("db_toko"))
  }

  @Test
  fun `terminal engine executes shell commands, cd, npm init, and mysql cli`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbManager = LocalSqlDatabaseManager(context)
    dbManager.resetAllDatabases()
    val ws = File(context.filesDir, "test_term_ws").apply {
      deleteRecursively()
      mkdirs()
      File(this, "htdocs").mkdirs()
    }
    val engine =
      TerminalEngine(
        workspaceRootProvider = { ws },
        sqlDbManager = dbManager,
        phpRunningProvider = { true },
        mysqlRunningProvider = { true },
        apachePortProvider = { 8080 },
        mysqlPortProvider = { 3306 },
      )

    val lines = mutableListOf<Pair<TerminalLineKind, String>>()
    val initOut = engine.execute("npm init -y", "/htdocs", emptyMap()) { k, t -> lines.add(k to t) }
    assertTrue(initOut.fsMutated)
    assertTrue(File(ws, "htdocs/package.json").exists())

    val mysqlOut = engine.execute("mysql db_toko -e \"SHOW TABLES;\"", "/htdocs", emptyMap()) { k, t -> lines.add(k to t) }
    assertTrue(!mysqlOut.dbMutated)
    assertTrue(lines.any { it.second.contains("produk") })

    val cdOut = engine.execute("cd ..", "/htdocs", emptyMap()) { k, t -> lines.add(k to t) }
    assertEquals("/", cdOut.nextWorkspaceCwd)

    val shOut = engine.execute("echo hello_shell > test.txt && cat test.txt", "/htdocs", emptyMap()) { k, t -> lines.add(k to t) }
    assertTrue(shOut.fsMutated)
    assertTrue(lines.any { it.second.contains("hello_shell") })
  }
}
