package com.apate.android.operation

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** Single durable-record boundary shared by normal admission and recovery. */
interface OperationJournalStore {
    fun write(journal: OperationJournal)

    fun read(): OperationJournal?

    fun delete()
}

class AtomicOperationJournal(context: Context) : OperationJournalStore {
    private val file = AtomicFile(File(context.filesDir, "journal/active-operation.json"))

    override fun write(journal: OperationJournal) {
        file.baseFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) {
                throw JournalUnavailable("Unable to create private journal directory")
            }
        }
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(JournalJson.encode(journal).toByteArray(Charsets.UTF_8))
            stream.flush()
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (error: Exception) {
            stream?.let { file.failWrite(it) }
            throw JournalUnavailable("Unable to durably write operation journal", error)
        }
    }

    override fun read(): OperationJournal? {
        if (!file.baseFile.exists()) return null
        return try {
            file.openRead().use { input ->
                JournalJson.decode(input.readBytes().toString(Charsets.UTF_8))
            }
        } catch (error: JournalFormatException) {
            throw JournalUnavailable("Operation journal is corrupt or unsupported", error)
        } catch (error: Exception) {
            throw JournalUnavailable("Unable to read operation journal", error)
        }
    }

    override fun delete() {
        try {
            file.delete()
        } catch (error: Exception) {
            throw JournalUnavailable("Unable to remove completed operation journal", error)
        }
    }
}

class JournalUnavailable(message: String, cause: Throwable? = null) : Exception(message, cause)
