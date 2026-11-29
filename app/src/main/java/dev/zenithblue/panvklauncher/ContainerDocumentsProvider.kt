package dev.zenithblue.panvklauncher

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.webkit.MimeTypeMap
import android.widget.Toast
import java.io.File
import java.io.FileNotFoundException

/**
 * Exposes the Wine prefix and mapped Android storage drives through the system Files app.
 * Browsing these roots does not start Wine.
 */
class ContainerDocumentsProvider : DocumentsProvider() {
    private val base: File by lazy { File(context!!.filesDir, "container").also { it.mkdirs() }.canonicalFile }
    private val driveC: File by lazy { File(base, ".wine/drive_c").canonicalFile }
    private val driveD: File by lazy {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
    }
    private val driveE: File by lazy { Environment.getExternalStorageDirectory().canonicalFile }

    private fun externalAccessGranted() = StorageAccess.granted(context!!)

    private fun rootFor(id: String): Pair<File, String> = when {
        id == "root" -> base to "root"
        id == "drive-c" || id.startsWith("drive-c/") -> driveC to "drive-c"
        id == "drive-d" || id.startsWith("drive-d/") -> driveD to "drive-d"
        id == "drive-e" || id.startsWith("drive-e/") -> driveE to "drive-e"
        else -> base to "root"
    }

    private fun file(documentId: String): File {
        val (root, rootId) = rootFor(documentId)
        val relative = when {
            documentId == "root" || documentId == rootId -> ""
            documentId.startsWith("$rootId/") -> documentId.removePrefix("$rootId/")
            else -> documentId
        }
        val external = rootId == "drive-d" || rootId == "drive-e"
        if (external && !externalAccessGranted()) {
            throw SecurityException("All files access is required for Android storage drives")
        }
        val canonicalRoot = root.canonicalFile
        val target = if (relative.isEmpty()) canonicalRoot else File(canonicalRoot, relative).canonicalFile
        if (target != canonicalRoot && !target.path.startsWith(canonicalRoot.path + File.separator)) {
            throw SecurityException("Document is outside its drive: $documentId")
        }
        if (!target.exists() && target != base) throw FileNotFoundException(documentId)
        return target
    }

    private fun id(f: File): String {
        val absolute = f.absoluteFile
        val canonical = try { f.canonicalFile } catch (_: Exception) { absolute }
        val roots = listOf(
            "drive-c" to driveC,
            "drive-d" to driveD,
            "drive-e" to driveE
        )
        for ((rootId, rootFile) in roots) {
            val root = rootFile.canonicalFile
            if (canonical == root) return rootId
            if (canonical.path.startsWith(root.path + File.separator)) {
                return "$rootId/" + canonical.path.removePrefix(root.path + File.separator)
            }
        }
        if (canonical == base) return "root"
        if (absolute.path.startsWith(base.path + File.separator)) {
            return absolute.path.removePrefix(base.path + File.separator)
        }
        throw SecurityException("Document is outside the exposed roots")
    }

    private fun isRoot(f: File): Boolean =
        f == base || f == driveC || f == driveD || f == driveE

    private fun row(c: MatrixCursor, f: File) {
        val dir = f.isDirectory
        var flags = if (isRoot(f)) 0 else Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        if (dir) flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE
        else flags = flags or Document.FLAG_SUPPORTS_WRITE
        val name = when (f) {
            base -> "PanPlay Wine container"
            driveC -> "C: drive"
            driveD -> "D: Downloads"
            driveE -> "E: shared storage"
            else -> f.name
        }
        c.newRow().add(Document.COLUMN_DOCUMENT_ID, id(f))
            .add(Document.COLUMN_DISPLAY_NAME, name)
            .add(Document.COLUMN_SIZE, if (dir) null else f.length())
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
            .add(Document.COLUMN_MIME_TYPE, if (dir) Document.MIME_TYPE_DIR else mime(f))
    }

    private fun mime(f: File) =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "application/octet-stream"

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_TITLE, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_FLAGS, Root.COLUMN_ICON
        )).apply {
            newRow().add(Root.COLUMN_ROOT_ID, "container")
                .add(Root.COLUMN_TITLE, "PanPlay Wine container")
                .add(Root.COLUMN_DOCUMENT_ID, "root")
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY)
                .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            if (driveC.isDirectory) {
                newRow().add(Root.COLUMN_ROOT_ID, "drive-c")
                    .add(Root.COLUMN_TITLE, "PanPlay C: drive")
                    .add(Root.COLUMN_DOCUMENT_ID, "drive-c")
                    .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY)
                    .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
            }
            if (externalAccessGranted()) {
                if (driveD.isDirectory) {
                    newRow().add(Root.COLUMN_ROOT_ID, "drive-d")
                        .add(Root.COLUMN_TITLE, "PanPlay D: Downloads")
                        .add(Root.COLUMN_DOCUMENT_ID, "drive-d")
                        .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY)
                        .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                }
                if (driveE.isDirectory) {
                    newRow().add(Root.COLUMN_ROOT_ID, "drive-e")
                        .add(Root.COLUMN_TITLE, "PanPlay E: shared storage")
                        .add(Root.COLUMN_DOCUMENT_ID, "drive-e")
                        .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_LOCAL_ONLY)
                        .add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                }
            }
        }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        MatrixCursor(projection ?: DOC_COLS).also { row(it, file(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        MatrixCursor(projection ?: DOC_COLS).also { cursor ->
            file(parentDocumentId).listFiles()?.sortedBy { it.name }?.forEach { child ->
                runCatching { row(cursor, child) }
            }
        }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val target = File(file(parentDocumentId), displayName.substringAfterLast('/'))
        if (mimeType == Document.MIME_TYPE_DIR) target.mkdir() else target.createNewFile()
        return id(target.canonicalFile)
    }

    override fun deleteDocument(documentId: String) {
        val target = file(documentId)
        if (isRoot(target)) throw SecurityException("Cannot delete a drive root")
        target.deleteRecursively()
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val source = file(documentId)
        if (isRoot(source)) throw SecurityException("Cannot rename a drive root")
        val target = File(source.parentFile, displayName.substringAfterLast('/'))
        if (!source.renameTo(target)) throw FileNotFoundException(displayName)
        return id(target.canonicalFile)
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean =
        runCatching {
            val parent = file(parentDocumentId)
            val child = file(documentId)
            child == parent || child.path.startsWith(parent.path + File.separator)
        }.getOrDefault(false)

    private companion object {
        val DOC_COLS = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE,
            Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS, Document.COLUMN_MIME_TYPE
        )
    }
}

/** Open a registered PanPlay DocumentsProvider root in the Android Files app. */
fun openContainerDocuments(context: Context, rootId: String) {
    val documentId = if (rootId == "container") "root" else rootId
    val uri = DocumentsContract.buildDocumentUri(
        "dev.zenithblue.panvklauncher.documents",
        documentId
    )
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, Document.MIME_TYPE_DIR)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = listOf("com.google.android.documentsui", "com.android.documentsui", null).any { packageName ->
        runCatching {
            context.startActivity(Intent(intent).also { if (packageName != null) it.setPackage(packageName) })
        }.isSuccess
    }
    if (!opened) {
        Toast.makeText(context, "No file manager can open this PanPlay folder.", Toast.LENGTH_LONG).show()
    }
}
