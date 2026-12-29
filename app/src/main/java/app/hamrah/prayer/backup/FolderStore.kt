// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A folder that its owner chose once: on a memory card, or of any cloud that offers its folders to Android, such as
 * Nextcloud. Android lets the app reach this folder and nothing beside it. There is no account and no library of anybody
 * in between.
 */
class FolderAccess(private val context: Context, suffix: String) {
    private val store = context.getSharedPreferences("backup_folder$suffix", Context.MODE_PRIVATE)

    val uri: Uri? get() = store.getString(URI, null)?.toUri()

    /** What the folder is called; null while none is connected. */
    val name: String? get() = store.getString(NAME, null)

    /** False when that place does not let an app write again later. */
    suspend fun connect(tree: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(tree, FLAGS)
        } catch (_: SecurityException) {
            return@withContext false
        }
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = try {
            context.contentResolver.query(folder, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: RuntimeException) {
            null // Whatever a stranger's provider throws.
        }
        store.edit().putString(URI, tree.toString()).putString(NAME, name ?: tree.lastPathSegment.orEmpty()).apply()
        true
    }

    fun disconnect() {
        try {
            uri?.let { context.contentResolver.releasePersistableUriPermission(it, FLAGS) }
        } catch (_: SecurityException) {
            // It was withdrawn in the settings of the phone.
        }
        store.edit().clear().apply()
    }

    private companion object {
        const val URI = "uri"
        const val NAME = "name"
        const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}

/** Copies in the folder of [access]. All that is known of a copy without its password stands in its name. */
class FolderStore(private val context: Context, private val access: FolderAccess) : CopyStore {
    override suspend fun list(): List<CloudCopy> = reach { tree ->
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE)
        val rows = context.contentResolver.query(children, columns, null, null, null) ?: throw CopyException(BackupFailure.PLACE)
        rows.use {
            buildList {
                while (it.moveToNext()) CopyNames.read(it.getString(1).orEmpty())?.let { label -> add(CloudCopy(it.getString(0), label, it.getLong(2), null)) }
            }
        }
    }

    /** Written, read again and compared: only what can be read back is a copy. */
    override suspend fun upload(file: File, label: CopyLabel): CloudCopy = reach { tree ->
        val resolver = context.contentResolver
        val folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val target = DocumentsContract.createDocument(resolver, folder, "application/octet-stream", label.name) ?: throw CopyException(BackupFailure.PLACE)
        (resolver.openOutputStream(target, "wt") ?: throw CopyException(BackupFailure.PLACE)).use { to -> file.inputStream().use { it.copyTo(to) } }
        val check = File.createTempFile("check", null, context.cacheDir)
        try {
            read(target, check)
            CloudCopy(DocumentsContract.getDocumentId(target), label, check.length(), CopyKeeper.md5(check))
        } finally {
            check.delete()
        }
    }

    override suspend fun download(copy: CloudCopy, target: File) = reach { tree -> read(DocumentsContract.buildDocumentUriUsingTree(tree, copy.id), target) }

    override suspend fun delete(id: String) = reach { tree ->
        DocumentsContract.deleteDocument(context.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
        Unit
    }

    private fun read(source: Uri, target: File) {
        val input = context.contentResolver.openInputStream(source) ?: throw CopyException(BackupFailure.PLACE)
        input.use { from -> target.outputStream().use(from::copyTo) }
    }

    /** The providers of clouds throw very different things; for the owner there are only two: no connection, or no folder. */
    private suspend fun <T> reach(block: (Uri) -> T): T = withContext(Dispatchers.IO) {
        val tree = access.uri ?: throw CopyException(BackupFailure.PLACE)
        try {
            block(tree)
        } catch (e: CopyException) {
            throw e
        } catch (e: FileNotFoundException) {
            throw CopyException(BackupFailure.PLACE, e.message.orEmpty())
        } catch (e: IOException) {
            throw CopyException(BackupFailure.OFFLINE, e.message.orEmpty())
        } catch (e: RuntimeException) {
            throw CopyException(BackupFailure.PLACE, e.toString())
        }
    }
}

/** What stands in the name of a copy, readable without the password: when, of which installation and how many records. */
object CopyNames {
    const val ENDING = ".hamrah"
    private val NAME = Regex("""hamrah-(\d{4}-\d{2}-\d{2}T\d{2}-\d{2}-\d{2})_(\d+)_(\w+)_(\w+)\.hamrah(?:\.bin)?""")

    fun of(savedAt: Instant, records: Int, kind: CopyKind, phone: String) =
        CopyLabel("hamrah-${savedAt.toString().take(19).replace(":", "-")}_${records}_${kind.mark}_$phone$ENDING", kind, phone, records, savedAt)

    /** Null for a file that is no copy of this app. */
    fun read(name: String): CopyLabel? {
        val (at, records, mark, phone) = NAME.matchEntire(name)?.destructured ?: return null
        val kind = CopyKind.entries.firstOrNull { it.mark == mark } ?: return null
        val savedAt = try {
            Instant.parse(at.take(10) + "T" + at.drop(11).replace("-", ":") + "Z")
        } catch (_: DateTimeParseException) {
            return null
        }
        return CopyLabel(name, kind, phone, records.toIntOrNull() ?: 0, savedAt)
    }
}
