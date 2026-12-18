package com.example

import com.example.data.LocalSqlDatabaseManager
import com.example.engine.SqlExecutionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MysqlImportTest {

  private fun newManager(): LocalSqlDatabaseManager {
    val context = RuntimeEnvironment.getApplication()
    return LocalSqlDatabaseManager(context).apply { resetAllDatabases() }
  }

  @Test
  fun `importSqlScript parses realistic phpMyAdmin MySQL dump with ALTER TABLE and escapes`() {
    val manager = newManager()
    val phpMyAdminDump =
      "\uFEFF" +
        """
        -- phpMyAdmin SQL Dump
        -- version 5.2.1
        SET SQL_MODE = "NO_AUTO_VALUE_ON_ZERO";
        START TRANSACTION;
        SET time_zone = "+00:00";
        /*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
        /*!40101 SET NAMES utf8mb4 */;

        CREATE DATABASE IF NOT EXISTS `toko_online` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
        USE `toko_online`;

        DROP TABLE IF EXISTS `pelanggan`;
        CREATE TABLE `pelanggan` (
          `id` int(11) UNSIGNED NOT NULL,
          `nama` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
          `peran` enum('admin','user') NOT NULL DEFAULT 'user',
          `saldo` decimal(10,2) DEFAULT 0.00,
          `catatan` text COMMENT 'Catatan pengguna',
          `dibuat_pada` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

        INSERT INTO `pelanggan` (`id`, `nama`, `peran`, `saldo`, `catatan`) VALUES
        (1, 'O\'Reilly', 'admin', 150000.50, 'Folder C:\\xampp\\htdocs'),
        (2, 'Sari; Budi', 'user', 25000.00, 'Baris1\nBaris2');

        ALTER TABLE `pelanggan`
          ADD PRIMARY KEY (`id`),
          ADD UNIQUE KEY `uq_nama` (`nama`);

        ALTER TABLE `pelanggan`
          MODIFY `id` int(11) UNSIGNED NOT NULL AUTO_INCREMENT, AUTO_INCREMENT=3;

        INSERT IGNORE INTO `pelanggan` (`id`, `nama`, `peran`, `saldo`, `catatan`) VALUES
        (1, 'Duplikat', 'user', 0.00, 'Harus diabaikan');
        COMMIT;
        """.trimIndent()

    val report = manager.importSqlScript(phpMyAdminDump, "db_toko")
    assertFalse(
      "Expected no error, got: ${report.lastResult}",
      report.lastResult is SqlExecutionResult.ErrorResult,
    )
    assertEquals("toko_online", report.activeDbAfter)
    assertTrue(report.mutated)
    assertTrue(manager.listDatabases().contains("toko_online"))

    val table = manager.readTable("toko_online", "pelanggan")
    assertEquals(2, table.rows.size)
    assertEquals("O'Reilly", table.rows[0]["nama"])
    assertEquals("Folder C:\\xampp\\htdocs", table.rows[0]["catatan"])
    assertEquals("Sari; Budi", table.rows[1]["nama"])

    // Verify AUTO_INCREMENT works after phpMyAdmin ALTER TABLE MODIFY
    val insertNext =
      manager.executeScript(
        "INSERT INTO `pelanggan` (`nama`, `peran`, `saldo`, `catatan`) VALUES ('Andi', 'user', 99000.00, 'Baru');",
        "toko_online",
      )
    assertFalse(
      "Expected auto-increment insert to succeed, got: ${insertNext.lastResult}",
      insertNext.lastResult is SqlExecutionResult.ErrorResult,
    )
    val updatedTable = manager.readTable("toko_online", "pelanggan")
    assertEquals(3, updatedTable.rows.size)
    assertEquals("Andi", updatedTable.rows[2]["nama"])
    assertTrue((updatedTable.rows[2]["id"]?.toIntOrNull() ?: 0) >= 3)
  }

  @Test
  fun `importSqlScript auto creates DB from USE and roundtrips exported MySQL dump`() {
    val manager = newManager()
    val mysqldump =
      """
      USE `kampus_db`;
      CREATE TABLE `mahasiswa` (
        `id` INT(11) NOT NULL AUTO_INCREMENT,
        `nim` VARCHAR(20) NOT NULL,
        `nama` VARCHAR(80) NOT NULL,
        PRIMARY KEY (`id`),
        KEY `idx_nim` (`nim`)
      ) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4;
      INSERT INTO `mahasiswa` (`id`, `nim`, `nama`) VALUES (10, '24001', 'Rina');
      """.trimIndent()

    val report1 = manager.importSqlScript(mysqldump, "")
    assertFalse(
      "Expected import to succeed, got: ${report1.lastResult}",
      report1.lastResult is SqlExecutionResult.ErrorResult,
    )
    assertEquals("kampus_db", report1.activeDbAfter)

    val exported = manager.exportDatabaseSql("kampus_db")
    assertTrue(exported.contains("ENGINE=InnoDB"))
    assertTrue(exported.contains("AUTO_INCREMENT"))

    // Drop and re-import the exported MySQL dump
    manager.dropDatabase("kampus_db")
    val report2 = manager.importSqlScript(exported, "")
    assertFalse(
      "Expected roundtrip re-import to succeed, got: ${report2.lastResult}",
      report2.lastResult is SqlExecutionResult.ErrorResult,
    )
    val table = manager.readTable("kampus_db", "mahasiswa")
    assertEquals(1, table.rows.size)
    assertEquals("Rina", table.rows[0]["nama"])
  }
}
