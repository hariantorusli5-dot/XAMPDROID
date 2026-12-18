package com.example

import com.example.data.DeviceTreeEntry
import com.example.data.extractZipStream
import com.example.data.planBidirectionalSync
import com.example.data.safMimeForCreateDocument
import com.example.model.FsNode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipAndDeviceSyncTest {

  @Test
  fun `extractZipStream extracts valid files and blocks zip slip and unsafe binaries`() {
    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zos ->
      zos.putNextEntry(ZipEntry("site/"))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("site/index.php"))
      zos.write("<?php echo 'Halo'; ?>".toByteArray(Charsets.UTF_8))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("site/css/style.css"))
      zos.write("body { color: #222; }".toByteArray(Charsets.UTF_8))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("__MACOSX/._index.php"))
      zos.write("junk".toByteArray(Charsets.UTF_8))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("../../evil.txt"))
      zos.write("traversal".toByteArray(Charsets.UTF_8))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("payload.dex"))
      zos.write(byteArrayOf(0x64, 0x65, 0x78))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("libnative.so"))
      zos.write(byteArrayOf(0x7F, 0x45, 0x4C, 0x46))
      zos.closeEntry()
    }

    val tempRoot = java.nio.file.Files.createTempDirectory("droidxampp_zip_test").toFile()
    try {
      val targetDir = File(tempRoot, "htdocs").apply { mkdirs() }
      val report =
        extractZipStream(
          inputStream = ByteArrayInputStream(baos.toByteArray()),
          targetDirFile = targetDir,
          targetVirtualDir = "/htdocs",
        )

      assertEquals(2, report.extractedFiles)
      assertEquals(3, report.skippedUnsafe)
      assertTrue(File(targetDir, "site/index.php").exists())
      assertEquals("<?php echo 'Halo'; ?>", File(targetDir, "site/index.php").readText())
      assertTrue(File(targetDir, "site/css/style.css").exists())
      assertFalse(File(tempRoot, "evil.txt").exists())
      assertFalse(File(targetDir, "payload.dex").exists())
      assertFalse(File(targetDir, "libnative.so").exists())
      assertTrue(report.writtenVirtualPaths.contains("/htdocs/site/index.php"))
      assertTrue(report.writtenVirtualPaths.contains("/htdocs/site/css/style.css"))
    } finally {
      tempRoot.deleteRecursively()
    }
  }

  @Test
  fun `planBidirectionalSync pulls new device files and mirrors device deletions into app`() {
    val baseTime = 1_700_000_000_000L
    val appFs =
      mapOf(
        "/htdocs" to FsNode("/htdocs", isDir = true, mtimeMillis = baseTime),
        "/htdocs/kept.php" to FsNode("/htdocs/kept.php", isDir = false, mtimeMillis = baseTime, content = "same"),
        "/htdocs/deleted_on_device.php" to
          FsNode("/htdocs/deleted_on_device.php", isDir = false, mtimeMillis = baseTime, content = "old"),
        "/htdocs/created_in_app.php" to
          FsNode("/htdocs/created_in_app.php", isDir = false, mtimeMillis = baseTime, content = "new app"),
        "/htdocs/edited_on_device.php" to
          FsNode("/htdocs/edited_on_device.php", isDir = false, mtimeMillis = baseTime, content = "v1"),
        "/htdocs/edited_in_app.php" to
          FsNode("/htdocs/edited_in_app.php", isDir = false, mtimeMillis = baseTime + 10_000L, content = "v2"),
      )

    val deviceEntries =
      mapOf(
        "/htdocs" to DeviceTreeEntry("d0", "/htdocs", isDir = true, mtimeMillis = baseTime, sizeBytes = 0L),
        "/htdocs/kept.php" to DeviceTreeEntry("d1", "/htdocs/kept.php", isDir = false, mtimeMillis = baseTime, sizeBytes = 4L),
        "/htdocs/created_on_device.php" to
          DeviceTreeEntry("d2", "/htdocs/created_on_device.php", isDir = false, mtimeMillis = baseTime, sizeBytes = 12L),
        "/htdocs/deleted_in_app.php" to
          DeviceTreeEntry("d3", "/htdocs/deleted_in_app.php", isDir = false, mtimeMillis = baseTime, sizeBytes = 5L),
        "/htdocs/edited_on_device.php" to
          DeviceTreeEntry("d4", "/htdocs/edited_on_device.php", isDir = false, mtimeMillis = baseTime + 10_000L, sizeBytes = 2L),
        "/htdocs/edited_in_app.php" to
          DeviceTreeEntry("d5", "/htdocs/edited_in_app.php", isDir = false, mtimeMillis = baseTime, sizeBytes = 2L),
      )

    val lastSyncedPaths =
      setOf(
        "/htdocs",
        "/htdocs/kept.php",
        "/htdocs/deleted_on_device.php",
        "/htdocs/deleted_in_app.php",
        "/htdocs/edited_on_device.php",
        "/htdocs/edited_in_app.php",
      )

    val plan = planBidirectionalSync(appFs, deviceEntries, lastSyncedPaths)

    assertEquals(
      listOf("/htdocs/created_on_device.php", "/htdocs/edited_on_device.php"),
      plan.toPullFromDevice.map { it.virtualPath },
    )
    assertEquals(
      listOf("/htdocs/created_in_app.php", "/htdocs/edited_in_app.php"),
      plan.toPushToDevice.map { it.path },
    )
    assertEquals(listOf("/htdocs/deleted_on_device.php"), plan.toDeleteFromApp)
    assertEquals(listOf("/htdocs/deleted_in_app.php"), plan.toDeleteFromDevice.map { it.virtualPath })
    assertFalse("/htdocs/deleted_on_device.php" in plan.nextSyncedPaths)
    assertFalse("/htdocs/deleted_in_app.php" in plan.nextSyncedPaths)
    assertTrue("/htdocs/created_on_device.php" in plan.nextSyncedPaths)
    assertTrue("/htdocs/created_in_app.php" in plan.nextSyncedPaths)
  }

  @Test
  fun `safMimeForCreateDocument uses octet-stream so SAF never appends txt or text suffix to code files`() {
    val codeFiles = listOf("index.php", "db.sql", "httpd.conf", "my.cnf", ".htaccess", "about.htm", "app.js", "style.css")
    codeFiles.forEach { fileName ->
      assertEquals("application/octet-stream", safMimeForCreateDocument(fileName))
    }
  }
}
