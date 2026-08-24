package com.apate.android.storage

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.StatFs
import com.apate.android.core.RandomAccessReader
import java.io.File
import java.io.FileOutputStream

data class StagedFile(
    val operationId: String,
    val file: File,
    val size: Long,
)

class StagingStore(private val context: Context) : StagingInputStore {
    private val root = File(context.cacheDir, "apate-staging")

    override fun materialize(
        operationId: String,
        uri: Uri,
        expectedSize: Long?,
    ): StagedFile {
        if (!root.exists() && !root.mkdirs()) {
            throw StorageFailure(StorageFailureKind.IO, "Unable to create private staging directory")
        }
        if (expectedSize != null && expectedSize >= 0 && availableBytes() < expectedSize) {
            throw StorageFailure(StorageFailureKind.INSUFFICIENT_SPACE, "Private staging space is insufficient")
        }
        val operationDirectory = File(root, operationId)
        if (!operationDirectory.exists() && !operationDirectory.mkdirs()) {
            throw StorageFailure(StorageFailureKind.IO, "Unable to create private operation staging directory")
        }
        val destination = File(operationDirectory, "source.bin")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(com.apate.android.core.LegacyConstants.BLOCK_SIZE_BYTES)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            } ?: throw StorageFailure(StorageFailureKind.DOCUMENT_NOT_FOUND, "Unable to read staging source")
        } catch (error: StorageFailure) {
            cleanup(operationId)
            throw error
        } catch (error: Exception) {
            cleanup(operationId)
            throw StorageFailure(StorageFailureKind.IO, "Unable to materialize private staging source", error)
        }
        return StagedFile(operationId, destination, destination.length())
    }

    override fun openReader(stagedFile: StagedFile): RandomAccessReader = try {
        PosixFdHandle.fromParcelFileDescriptor(
            ParcelFileDescriptor.open(stagedFile.file, ParcelFileDescriptor.MODE_READ_ONLY),
        )
    } catch (error: Exception) {
        throw StorageFailure(StorageFailureKind.IO, "Unable to reopen staged source", error)
    }

    override fun cleanup(operationId: String): Boolean {
        val directory = File(root, operationId)
        return deleteRecursively(directory)
    }

    private fun availableBytes(): Long = StatFs(root.absolutePath).availableBytes

    private fun deleteRecursively(target: File): Boolean {
        if (!target.exists()) return true
        target.listFiles()?.forEach { child ->
            if (!deleteRecursively(child)) return false
        }
        return target.delete()
    }
}
