package com.apate.android.storage

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.OsConstants
import com.apate.android.core.RandomAccessFileHandle
import com.apate.android.core.RandomAccessReader
import com.apate.android.core.SequentialOutput
import java.util.concurrent.ConcurrentHashMap

class AndroidDocumentGateway(private val context: Context) : DocumentGateway {
    private val resolver: ContentResolver = context.contentResolver
    private val sessionReadableUris = ConcurrentHashMap.newKeySet<String>()

    override fun captureDocument(uri: Uri): DocumentInfo {
        takePersistableReadPermission(uri)
        return query(uri).also { sessionReadableUris += uri.toString() }
    }

    override fun query(uri: Uri): DocumentInfo {
        var name: String? = null
        var size: Long? = null
        try {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_FLAGS),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.stringOrNull(OpenableColumns.DISPLAY_NAME)
                    size = cursor.longOrNull(OpenableColumns.SIZE)?.takeIf { it >= 0 }
                }
            }
        } catch (error: SecurityException) {
            throw StorageFailure(StorageFailureKind.PERMISSION_DENIED, "Unable to query document", error)
        }
        return DocumentInfo(
            uri = uri,
            displayName = name,
            size = size,
            providerDescription = uri.authority?.let { "内容提供方" } ?: "未知来源",
        )
    }

    override fun probeInPlace(uri: Uri): AccessCapability {
        val permissions = resolver.persistedUriPermissions.firstOrNull { it.uri == uri }
        if (permissions?.isReadPermission != true || !permissions.isWritePermission) {
            return AccessCapabilityRules.decide(
                hasReadGrant = permissions?.isReadPermission == true,
                hasWriteGrant = permissions?.isWritePermission == true,
                hasSessionReadAccess = sessionReadableUris.contains(uri.toString()),
            )
        }
        return try {
            val descriptor = resolver.openFileDescriptor(uri, "rw")
                ?: return AccessCapability.UNAVAILABLE("无法打开文件描述符")
            PosixFdHandle.fromParcelFileDescriptor(descriptor).use { handle ->
                val size = handle.size
                if (size > 0) handle.readFullyAt(0, ByteArray(1), 0, 1)
            }
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.READY)
        } catch (error: PosixOperationException) {
            when (error.errnoCode) {
                OsConstants.ESPIPE, OsConstants.EINVAL -> AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.RANDOM_ACCESS_UNSUPPORTED)
                OsConstants.EACCES, OsConstants.EPERM -> AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.WRITE_DENIED)
                OsConstants.EIO, OsConstants.ENODEV -> AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.STORAGE_UNAVAILABLE)
                else -> AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.OTHER)
            }
        } catch (error: SecurityException) {
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.WRITE_DENIED)
        } catch (error: Exception) {
            AccessCapabilityRules.decide(true, true, probe = ProbeOutcome.OTHER)
        }
    }

    override fun openReader(uri: Uri): RandomAccessReader = openDescriptor(uri, "r")

    override fun openReadWrite(uri: Uri): RandomAccessFileHandle = openDescriptor(uri, "rw")

    override fun openOutput(uri: Uri): SequentialOutput = try {
        val descriptor = resolver.openFileDescriptor(uri, "wt")
            ?: throw StorageFailure(StorageFailureKind.IO, "Unable to open output document")
        PfdSequentialOutput(descriptor)
    } catch (error: StorageFailure) {
        throw error
    } catch (error: SecurityException) {
        throw StorageFailure(StorageFailureKind.PERMISSION_DENIED, "Unable to write output document", error)
    } catch (error: Exception) {
        throw StorageFailure(StorageFailureKind.IO, "Unable to open output document", error)
    }

    override fun rename(uri: Uri, displayName: String): Uri = try {
        if (!DocumentsContract.isDocumentUri(context, uri)) {
            throw StorageFailure(StorageFailureKind.RENAME_FAILED, "Provider does not expose document rename")
        }
        DocumentsContract.renameDocument(resolver, uri, displayName)
            ?: throw StorageFailure(StorageFailureKind.RENAME_FAILED, "Provider did not return a renamed URI")
    } catch (error: StorageFailure) {
        throw error
    } catch (error: Exception) {
        throw StorageFailure(StorageFailureKind.RENAME_FAILED, "Unable to rename document", error)
    }

    override fun delete(uri: Uri): Boolean = try {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(resolver, uri)
        } else {
            resolver.delete(uri, null, null) > 0
        }
    } catch (_: Exception) {
        false
    }

    private fun takePersistableReadPermission(uri: Uri) {
        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            return
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // Some DocumentsProviders offer a temporary Activity grant only. Query/read below
                // remains the authority for this session's Save As path.
            }
        }
    }

    private fun openDescriptor(uri: Uri, mode: String): PosixFdHandle = try {
        val descriptor = resolver.openFileDescriptor(uri, mode)
            ?: throw StorageFailure(StorageFailureKind.DOCUMENT_NOT_FOUND, "Provider returned no file descriptor")
        PosixFdHandle.fromParcelFileDescriptor(descriptor)
    } catch (error: StorageFailure) {
        throw error
    } catch (error: SecurityException) {
        throw StorageFailure(StorageFailureKind.PERMISSION_DENIED, "Unable to open document", error)
    } catch (error: Exception) {
        throw StorageFailure(StorageFailureKind.IO, "Unable to open document", error)
    }

    private fun Cursor.stringOrNull(column: String): String? =
        getColumnIndex(column).takeIf { it >= 0 }?.let { index -> if (isNull(index)) null else getString(index) }

    private fun Cursor.longOrNull(column: String): Long? =
        getColumnIndex(column).takeIf { it >= 0 }?.let { index -> if (isNull(index)) null else getLong(index) }
}
