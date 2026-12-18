package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.model.FsNode
import java.io.File

data class DeviceTreeEntry(
  val docId: String,
  val virtualPath: String,
  val isDir: Boolean,
  val mtimeMillis: Long,
  val sizeBytes: Long,
)

data class SyncPlan(
  val toPullFromDevice: List<DeviceTreeEntry>,
  val toPushToDevice: List<FsNode>,
  val toDeleteFromApp: List<String>,
  val toDeleteFromDevice: List<DeviceTreeEntry>,
  val nextSyncedPaths: Set<String>,
)

data class BidirectionalSyncResult(
  val pulledFromDevice: Int,
  val pushedToDevice: Int,
  val deletedFromApp: Int,
  val deletedFromDevice: Int,
  val nextSyncedPaths: Set<String>,
  val removedAppPaths: Set<String>,
  val addedOrUpdatedAppPaths: Set<String>,
) {
  val fsMutated: Boolean
    get() = pulledFromDevice > 0 || deletedFromApp > 0
}

class DeviceFolderSyncManager(private val context: Context) {

  fun hasPersistedReadWritePermission(treeUri: Uri): Boolean {
    return context.contentResolver.persistedUriPermissions.any { perm ->
      perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
    }
  }

  fun getFolderDisplayName(treeUri: Uri): String {
    val docId =
      try {
        DocumentsContract.getTreeDocumentId(treeUri)
      } catch (_: Exception) {
        return treeUri.lastPathSegment ?: "Folder Perangkat"
      }
    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
    context.contentResolver.query(
      docUri,
      arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
      null,
      null,
      null,
    )?.use { cursor ->
      if (cursor.moveToFirst()) {
        val name = cursor.getString(0)
        if (!name.isNullOrBlank()) return name
      }
    }
    return docId.substringAfter(':', docId).ifBlank { "Folder Perangkat" }
  }

  fun readDeviceTreeEntries(treeUri: Uri): Map<String, DeviceTreeEntry> {
    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val result = linkedMapOf<String, DeviceTreeEntry>()
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE,
      )

    fun walk(parentDocId: String, parentVirtualPath: String) {
      val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
      val children = mutableListOf<DeviceTreeEntry>()
      context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
        while (cursor.moveToNext()) {
          val docId = cursor.getString(0) ?: continue
          val name = cursor.getString(1) ?: continue
          if (shouldIgnoreDeviceName(name)) continue
          val mime = cursor.getString(2).orEmpty()
          val mtime = if (cursor.isNull(3)) System.currentTimeMillis() else cursor.getLong(3)
          val size = if (cursor.isNull(4)) 0L else cursor.getLong(4)
          val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
          if (!isDir) {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext in IGNORED_UNSAFE_EXTS) continue
          }
          val vPath = if (parentVirtualPath == "/") "/$name" else "$parentVirtualPath/$name"
          children.add(
            DeviceTreeEntry(
              docId = docId,
              virtualPath = vPath,
              isDir = isDir,
              mtimeMillis = mtime,
              sizeBytes = size,
            )
          )
        }
      }
      children.forEach { entry ->
        result[entry.virtualPath] = entry
        if (entry.isDir) {
          walk(entry.docId, entry.virtualPath)
        }
      }
    }

    walk(rootDocId, "/")
    return result
  }

  fun syncBidirectionalWithDeviceTree(
    treeUri: Uri,
    workspaceRoot: File,
    appFs: Map<String, FsNode>,
    lastSyncedPaths: Set<String>,
  ): Result<BidirectionalSyncResult> {
    return runCatching {
      val resolver = context.contentResolver
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val deviceEntries = readDeviceTreeEntries(treeUri)
      val plan = planBidirectionalSync(appFs, deviceEntries, lastSyncedPaths)

      var pulled = 0
      var pushed = 0
      var deletedApp = 0
      var deletedDevice = 0
      val removedAppPaths = mutableSetOf<String>()
      val addedOrUpdatedAppPaths = mutableSetOf<String>()
      val canonicalBase = workspaceRoot.canonicalFile
      val basePrefix = canonicalBase.path.trimEnd(File.separatorChar) + File.separator

      // 1. Delete files/dirs removed on device from app workspace
      // Delete files first, then deepest directories
      val deleteSorted = plan.toDeleteFromApp.sortedByDescending { it.length }
      for (vPath in deleteSorted) {
        val target = resolveSafeWorkspaceFile(canonicalBase, basePrefix, vPath) ?: continue
        if (target.exists()) {
          target.deleteRecursively()
        }
        removedAppPaths.add(vPath)
        deletedApp++
      }

      // 2. Pull new or newer dirs/files from device into app workspace
      val pullDirs = plan.toPullFromDevice.filter { it.isDir }.sortedBy { it.virtualPath.length }
      for (dir in pullDirs) {
        val target = resolveSafeWorkspaceFile(canonicalBase, basePrefix, dir.virtualPath) ?: continue
        if (!target.exists()) target.mkdirs()
        addedOrUpdatedAppPaths.add(dir.virtualPath)
        pulled++
      }

      val pullFiles = plan.toPullFromDevice.filter { !it.isDir }.sortedBy { it.virtualPath }
      for (fileEntry in pullFiles) {
        if (fileEntry.sizeBytes > MAX_SYNC_FILE_BYTES) continue
        val target = resolveSafeWorkspaceFile(canonicalBase, basePrefix, fileEntry.virtualPath) ?: continue
        val srcUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, fileEntry.docId)
        val bytes = resolver.openInputStream(srcUri)?.use { it.readBytes() } ?: continue
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
        if (fileEntry.mtimeMillis > 0L) {
          target.setLastModified(fileEntry.mtimeMillis)
        }
        addedOrUpdatedAppPaths.add(fileEntry.virtualPath)
        pulled++
      }

      // 3. Delete files/dirs removed inside app from device folder
      val devDeleteSorted = plan.toDeleteFromDevice.sortedByDescending { it.virtualPath.length }
      for (devEntry in devDeleteSorted) {
        val targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, devEntry.docId)
        runCatching {
          DocumentsContract.deleteDocument(resolver, targetUri)
          deletedDevice++
        }
      }

      // 4. Push new or newer dirs/files from app workspace to device folder
      val dirDocIdCache = mutableMapOf<String, String>("/" to rootDocId)
      deviceEntries.values.filter { it.isDir }.forEach { dirDocIdCache[it.virtualPath] = it.docId }

      val pushDirs = plan.toPushToDevice.filter { it.isDir }.sortedBy { it.path.count { ch -> ch == '/' } }
      for (dirNode in pushDirs) {
        ensureDirectoryChain(treeUri, dirNode.path, dirDocIdCache)
        pushed++
      }

      val pushFiles = plan.toPushToDevice.filter { !it.isDir }.sortedBy { it.path }
      for (fileNode in pushFiles) {
        val parentPath = fileNode.parentPath
        val parentDocId = ensureDirectoryChain(treeUri, parentPath, dirDocIdCache)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val existingDocId =
          deviceEntries[fileNode.path]?.docId ?: findChildDocId(treeUri, parentDocId, fileNode.name)
        val targetDocUri =
          if (existingDocId != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existingDocId)
          } else {
            createExactDocument(resolver, parentUri, fileNode.name) ?: continue
          }
        val diskFile = resolveSafeWorkspaceFile(canonicalBase, basePrefix, fileNode.path)
        val bytesToWrite =
          if (diskFile != null && diskFile.exists() && diskFile.isFile) {
            diskFile.readBytes()
          } else {
            fileNode.content.toByteArray(Charsets.UTF_8)
          }
        resolver.openOutputStream(targetDocUri, "wt")?.use { os -> os.write(bytesToWrite) }
        val updatedDevMtime = queryDocMtime(targetDocUri)
        if (updatedDevMtime != null && diskFile != null && diskFile.exists()) {
          diskFile.setLastModified(updatedDevMtime)
        }
        pushed++
      }

      BidirectionalSyncResult(
        pulledFromDevice = pulled,
        pushedToDevice = pushed,
        deletedFromApp = deletedApp,
        deletedFromDevice = deletedDevice,
        nextSyncedPaths = plan.nextSyncedPaths,
        removedAppPaths = removedAppPaths,
        addedOrUpdatedAppPaths = addedOrUpdatedAppPaths,
      )
    }
  }

  fun syncWorkspaceToDeviceTree(treeUri: Uri, fs: Map<String, FsNode>): Result<Int> {
    return runCatching {
      val resolver = context.contentResolver
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val dirDocIdCache = mutableMapOf<String, String>("/" to rootDocId)

      val dirs = fs.values.filter { it.isDir }.sortedBy { it.path.count { ch -> ch == '/' } }
      for (dir in dirs) {
        ensureDirectoryChain(treeUri, dir.path, dirDocIdCache)
      }

      var syncedFiles = 0
      val files = fs.values.filter { !it.isDir }.sortedBy { it.path }
      for (fileNode in files) {
        val parentDocId = ensureDirectoryChain(treeUri, fileNode.parentPath, dirDocIdCache)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val existingFileDocId = findChildDocId(treeUri, parentDocId, fileNode.name)
        val targetDocUri =
          if (existingFileDocId != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existingFileDocId)
          } else {
            createExactDocument(resolver, parentUri, fileNode.name) ?: continue
          }
        resolver.openOutputStream(targetDocUri, "wt")?.use { os ->
          os.write(fileNode.content.toByteArray(Charsets.UTF_8))
        }
        syncedFiles++
      }
      syncedFiles
    }
  }

  fun writeSingleNodeToDeviceTree(treeUri: Uri, node: FsNode, diskFile: File? = null): Result<Unit> {
    return runCatching {
      val resolver = context.contentResolver
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val cache = mutableMapOf("/" to rootDocId)
      if (node.isDir) {
        ensureDirectoryChain(treeUri, node.path, cache)
      } else {
        val parentDocId = ensureDirectoryChain(treeUri, node.parentPath, cache)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        val existing = findChildDocId(treeUri, parentDocId, node.name)
        val targetUri =
          if (existing != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existing)
          } else {
            createExactDocument(resolver, parentUri, node.name)
              ?: error("Gagal membuat file di folder perangkat.")
          }
        val bytes =
          if (diskFile != null && diskFile.exists() && diskFile.isFile) diskFile.readBytes()
          else node.content.toByteArray(Charsets.UTF_8)
        resolver.openOutputStream(targetUri, "wt")?.use { os -> os.write(bytes) }
        val updatedDevMtime = queryDocMtime(targetUri)
        if (updatedDevMtime != null && diskFile != null && diskFile.exists()) {
          diskFile.setLastModified(updatedDevMtime)
        }
      }
    }
  }

  fun deleteNodeFromDeviceTree(treeUri: Uri, virtualPath: String): Result<Unit> {
    return runCatching {
      val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
      val parts = virtualPath.trim('/').split('/').filter { it.isNotEmpty() }
      if (parts.isEmpty()) return@runCatching
      var curDocId = rootDocId
      for (part in parts) {
        curDocId = findChildDocId(treeUri, curDocId, part) ?: return@runCatching
      }
      val targetUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, curDocId)
      DocumentsContract.deleteDocument(context.contentResolver, targetUri)
    }
  }

  private fun queryDocMtime(docUri: Uri): Long? {
    return context.contentResolver.query(
      docUri,
      arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
      null,
      null,
      null,
    )?.use { cursor ->
      if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }
  }

  private fun resolveSafeWorkspaceFile(canonicalBase: File, basePrefix: String, virtualPath: String): File? {
    val cleanRel = virtualPath.trimStart('/')
    if (cleanRel.isEmpty()) return null
    val resolved = File(canonicalBase, cleanRel).canonicalFile
    return if (resolved.path.startsWith(basePrefix)) resolved else null
  }

  private fun ensureDirectoryChain(
    treeUri: Uri,
    virtualDirPath: String,
    cache: MutableMap<String, String>,
  ): String {
    cache[virtualDirPath]?.let { return it }
    val parts = virtualDirPath.trim('/').split('/').filter { it.isNotEmpty() }
    var accPath = ""
    var curDocId = cache["/"] ?: DocumentsContract.getTreeDocumentId(treeUri)
    for (part in parts) {
      accPath += "/$part"
      val cached = cache[accPath]
      if (cached != null) {
        curDocId = cached
        continue
      }
      val existing = findChildDocId(treeUri, curDocId, part)
      val nextId =
        if (existing != null) {
          existing
        } else {
          val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, curDocId)
          val createdUri =
            DocumentsContract.createDocument(
              context.contentResolver,
              parentUri,
              DocumentsContract.Document.MIME_TYPE_DIR,
              part,
            ) ?: error("Gagal membuat folder $part di perangkat.")
          DocumentsContract.getDocumentId(createdUri)
        }
      cache[accPath] = nextId
      curDocId = nextId
    }
    return curDocId
  }

  private fun findChildDocId(treeUri: Uri, parentDocId: String, targetName: String): String? {
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
    val projection =
      arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      )
    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      while (cursor.moveToNext()) {
        val docId = cursor.getString(0) ?: continue
        val name = cursor.getString(1) ?: continue
        if (name == targetName) return docId
      }
    }
    return null
  }

  internal fun createExactDocument(
    resolver: android.content.ContentResolver,
    parentUri: Uri,
    desiredName: String,
  ): Uri? {
    val createdUri =
      DocumentsContract.createDocument(
        resolver,
        parentUri,
        safMimeForCreateDocument(desiredName),
        desiredName,
      ) ?: return null

    val actualName = queryDisplayName(resolver, createdUri)
    if (actualName != null && actualName != desiredName) {
      val renamed = runCatching { DocumentsContract.renameDocument(resolver, createdUri, desiredName) }.getOrNull()
      if (renamed != null) return renamed
    }
    return createdUri
  }

  private fun queryDisplayName(resolver: android.content.ContentResolver, docUri: Uri): String? {
    return runCatching {
      resolver.query(
        docUri,
        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
        null,
        null,
        null,
      )?.use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
      }
    }.getOrNull()
  }
}

internal fun safMimeForCreateDocument(name: String): String {
  // Always use application/octet-stream when creating files via SAF so Android's
  // ExternalStorageProvider never appends ".txt" or ".text" (e.g. index.php -> index.php.text).
  return "application/octet-stream"
}

private const val MTIME_TOLERANCE_MS = 2_000L
private const val MAX_SYNC_FILE_BYTES = 5_000_000L
private val IGNORED_UNSAFE_EXTS = setOf("dex", "jar", "so", "apk")

private fun shouldIgnoreDeviceName(name: String): Boolean {
  val lower = name.lowercase()
  return lower.startsWith(".trashed-") || lower == ".ds_store" || lower == "thumbs.db"
}

internal fun planBidirectionalSync(
  appFs: Map<String, FsNode>,
  deviceEntries: Map<String, DeviceTreeEntry>,
  lastSyncedPaths: Set<String>,
): SyncPlan {
  val toPull = mutableListOf<DeviceTreeEntry>()
  val toPush = mutableListOf<FsNode>()
  val toDeleteApp = mutableListOf<String>()
  val toDeleteDevice = mutableListOf<DeviceTreeEntry>()
  val nextSynced = linkedSetOf<String>()

  val allPaths = (appFs.keys + deviceEntries.keys).sorted()
  for (path in allPaths) {
    val appNode = appFs[path]
    val devEntry = deviceEntries[path]
    val wasSynced = path in lastSyncedPaths

    when {
      devEntry != null && appNode == null -> {
        if (wasSynced) {
          // Was previously synced and deleted inside the app -> remove from device
          toDeleteDevice.add(devEntry)
        } else {
          // Created on device (or present during initial connect) -> pull into app
          toPull.add(devEntry)
          nextSynced.add(path)
        }
      }
      appNode != null && devEntry == null -> {
        if (wasSynced) {
          // Was previously synced and deleted on device -> delete from app!
          toDeleteApp.add(path)
        } else {
          // Created inside app (or initial workspace seed) -> push to device
          toPush.add(appNode)
          nextSynced.add(path)
        }
      }
      appNode != null && devEntry != null -> {
        nextSynced.add(path)
        if (!appNode.isDir && !devEntry.isDir) {
          when {
            devEntry.mtimeMillis > appNode.mtimeMillis + MTIME_TOLERANCE_MS -> toPull.add(devEntry)
            appNode.mtimeMillis > devEntry.mtimeMillis + MTIME_TOLERANCE_MS -> toPush.add(appNode)
            devEntry.sizeBytes != appNode.sizeBytes && devEntry.mtimeMillis >= appNode.mtimeMillis -> {
              toPull.add(devEntry)
            }
          }
        }
      }
    }
  }

  return SyncPlan(
    toPullFromDevice = toPull,
    toPushToDevice = toPush,
    toDeleteFromApp = toDeleteApp,
    toDeleteFromDevice = toDeleteDevice,
    nextSyncedPaths = nextSynced,
  )
}
