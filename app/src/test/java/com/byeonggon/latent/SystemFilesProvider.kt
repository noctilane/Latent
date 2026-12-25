package com.byeonggon.latent

import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import org.robolectric.Robolectric
import java.io.File
import java.io.FileNotFoundException

/**
 * The phone's storage as the system's files provider shows it, for what the app reaches through the library
 * folder it was handed. Like the real one it reads every file, also those shut to the app's own paths: a test
 * shuts a file with [File.setReadable] to stand for one another installation of the app left behind.
 */
internal class SystemFilesProvider : DocumentsProvider() {
    private val volume get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).parentFile!!

    private fun fileOf(documentId: String) = File(volume, documentId.removePrefix("primary:"))

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: arrayOf())

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val file = fileOf(documentId)
        if (!file.exists()) throw FileNotFoundException(documentId)
        val columns = columnsFor(projection)
        return MatrixCursor(columns).apply { addRow(row(columns, documentId, file)) }
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val columns = columnsFor(projection)
        val folder = fileOf(parentDocumentId)
        if (!folder.isDirectory) throw FileNotFoundException(parentDocumentId)
        return MatrixCursor(columns).apply {
            folder.listFiles()!!.sortedBy { it.name }.forEach { addRow(row(columns, "$parentDocumentId/${it.name}", it)) }
        }
    }

    private fun columnsFor(projection: Array<out String>?): Array<out String> =
        if (ownColumns) OWN_COLUMNS else projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID)

    private fun row(columns: Array<out String>, documentId: String, file: File): Array<Any?> = columns.map {
        when (it) {
            Document.COLUMN_DOCUMENT_ID -> documentId
            Document.COLUMN_DISPLAY_NAME -> file.name
            Document.COLUMN_MIME_TYPE -> if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream"
            Document.COLUMN_LAST_MODIFIED -> file.lastModified()
            Document.COLUMN_SIZE -> file.length()
            else -> null
        }
    }.toTypedArray()

    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        documentId.startsWith(if (parentDocumentId.endsWith(":")) parentDocumentId else "$parentDocumentId/")

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        openFails?.let { throw it }
        val file = fileOf(documentId)
        val shut = file.exists() && !file.canRead()
        // Opened past the app's paths, and shut to them again: what is open stays readable.
        if (shut) file.setReadable(true)
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        } finally {
            if (shut) file.setReadable(false)
        }
    }

    /** As the real one: a name that is taken gets a number put before its extension. */
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val folder = fileOf(parentDocumentId)
        if (!folder.isDirectory) throw FileNotFoundException(parentDocumentId)
        var file = File(folder, displayName)
        var number = 0
        while (file.exists()) file = File(folder, "${displayName.substringBeforeLast('.')} (${++number}).${displayName.substringAfterLast('.')}")
        if (!file.createNewFile()) throw FileNotFoundException(displayName)
        return "$parentDocumentId/${file.name}"
    }

    /** As the real one: a name that is taken gets a number put before its extension, and the file is renamed to that. */
    override fun renameDocument(documentId: String, displayName: String): String {
        beforeRename?.invoke()
        val file = fileOf(documentId)
        var renamed = File(file.parentFile, displayName)
        var number = 0
        while (renamed.exists()) renamed = File(file.parentFile, "${displayName.substringBeforeLast('.')} (${++number}).${displayName.substringAfterLast('.')}")
        if (!file.renameTo(renamed)) throw FileNotFoundException(documentId)
        afterRename?.invoke()
        return documentId.substringBeforeLast('/') + "/" + renamed.name
    }

    override fun deleteDocument(documentId: String) {
        val file = fileOf(documentId)
        // As the real one: a document that is not there cannot be deleted.
        if (!file.exists() || !file.deleteRecursively()) throw FileNotFoundException(documentId)
    }

    companion object {
        /** What opening any document throws, for a provider that fails in a way of its own; null for none. */
        @Volatile
        var openFails: Exception? = null

        /** Whether the provider answers with columns of its own choosing and order, whatever was asked for: some do. */
        @Volatile
        var ownColumns = false

        private val OWN_COLUMNS = arrayOf(
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_DISPLAY_NAME,
        )

        /** Called as a document is about to be renamed. */
        @Volatile
        var beforeRename: (() -> Unit)? = null

        /** Called once a document has been renamed, before the provider answers: what it throws is a rename that failed after it was done. */
        @Volatile
        var afterRename: (() -> Unit)? = null

        /** Puts the provider in place of the system's, for this test. */
        fun install() {
            Robolectric.buildContentProvider(SystemFilesProvider::class.java).create(
                ProviderInfo().apply {
                    authority = "com.android.externalstorage.documents"
                    exported = true
                    grantUriPermissions = true
                    readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                    writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
                },
            )
        }
    }
}
