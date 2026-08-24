package com.apate.android.storage

import android.content.Context
import android.content.pm.ApplicationInfo
import com.apate.android.core.BuiltInMask
import com.apate.android.core.InvalidMaskLength
import com.apate.android.core.LegacyApateCodec
import com.apate.android.core.LegacyConstants
import com.apate.android.core.RandomAccessReader

class MaskRepository(
    private val context: Context,
    private val stagingStore: StagingStore,
) : MaskSource {
    @Volatile
    private var oneKeyAssetVerified = false

    override fun open(reference: MaskReference, operationId: String): OpenedMask = when (reference) {
        is MaskReference.BuiltIn -> openBuiltIn(reference.kind)
        is MaskReference.Custom -> openCustom(reference.document, operationId)
    }

    private fun openBuiltIn(kind: BuiltInMask): OpenedMask {
        val definition = LegacyConstants.definition(kind)
        val reader: RandomAccessReader = if (kind == BuiltInMask.ONE_KEY) {
            PosixFdHandle.fromAssetFileDescriptor(
                context.assets.openFd("masks/apate_v1_4_2_one_key.mp4"),
            )
        } else {
            InMemoryRandomAccessReader(definition.fixedBytes!!.copyOf())
        }
        if (reader.size != definition.length.toLong()) {
            reader.close()
            throw InvalidMaskLength(reader.size)
        }
        if (kind == BuiltInMask.ONE_KEY && isDebuggable() && !oneKeyAssetVerified) {
            synchronized(this) {
                if (!oneKeyAssetVerified) {
                    val actual = LegacyApateCodec().sha256Range(reader)
                    if (actual != definition.sha256) {
                        reader.close()
                        throw IllegalStateException("One-key asset SHA-256 does not match the audited Legacy V1 resource")
                    }
                    oneKeyAssetVerified = true
                }
            }
        }
        return OpenedMask(
            reader = reader,
            descriptor = MaskDescriptor(kind, definition.length, definition.sha256, definition.defaultExtension),
        )
    }

    private fun openCustom(document: DocumentInfo, operationId: String): OpenedMask {
        val staged = stagingStore.materialize(operationId, document.uri, document.size)
        val reader = try {
            stagingStore.openReader(staged)
        } catch (error: Exception) {
            stagingStore.cleanup(operationId)
            throw error
        }
        val length = reader.size
        if (length < 1 || length >= LegacyConstants.MAX_MASK_LENGTH_EXCLUSIVE.toLong()) {
            reader.close()
            stagingStore.cleanup(operationId)
            throw InvalidMaskLength(length)
        }
        return OpenedMask(
            reader = reader,
            descriptor = MaskDescriptor(null, length.toInt(), null, extensionOf(document.displayName)),
            cleanup = { stagingStore.cleanup(operationId) },
        )
    }

    private fun isDebuggable(): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    private fun extensionOf(name: String?): String {
        if (name.isNullOrBlank()) return ""
        val dot = name.lastIndexOf('.')
        return if (dot > 0 && dot < name.length) name.substring(dot) else ""
    }
}

private class InMemoryRandomAccessReader(private val content: ByteArray) : RandomAccessReader {
    override val size: Long
        get() = content.size.toLong()

    override fun readFullyAt(offset: Long, target: ByteArray, targetOffset: Int, length: Int) {
        if (offset < 0 || targetOffset < 0 || length < 0 || offset > content.size - length || targetOffset > target.size - length) {
            throw com.apate.android.core.UnexpectedEof(offset, length)
        }
        System.arraycopy(content, offset.toInt(), target, targetOffset, length)
    }

    override fun close() = Unit
}
