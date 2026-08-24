package com.apate.android.operation

internal const val OPERATION_JOURNAL_SCHEMA_VERSION = 2

data class OperationJournal(
    val schemaVersion: Int = OPERATION_JOURNAL_SCHEMA_VERSION,
    val operationId: String,
    val kind: OperationKind,
    val phase: JournalPhase,
    val uri: String,
    val originalLength: Long,
    val disguisedLength: Long,
    val maskLength: Int,
    val savedHeadLength: Int,
    val tailStart: Long,
    val originalDisplayName: String?,
    val targetDisplayName: String?,
    val maskKind: String,
    val customMaskUri: String?,
    val maskSha256: String,
    val savedHeadSha256: String,
    val updatedAtEpochMillis: Long,
)

class JournalFormatException(message: String) : Exception(message)

internal object JournalJson {
    fun encode(journal: OperationJournal): String {
        if (journal.schemaVersion != OPERATION_JOURNAL_SCHEMA_VERSION) {
            throw JournalFormatException("Cannot write unsupported journal schema version: ${journal.schemaVersion}")
        }
        val values = linkedMapOf<String, Any?>(
            "schemaVersion" to OPERATION_JOURNAL_SCHEMA_VERSION,
            "operationId" to journal.operationId,
            "kind" to journal.kind.name,
            "phase" to journal.phase.name,
            "uri" to journal.uri,
            "originalLength" to journal.originalLength,
            "disguisedLength" to journal.disguisedLength,
            "maskLength" to journal.maskLength,
            "savedHeadLength" to journal.savedHeadLength,
            "tailStart" to journal.tailStart,
            "originalDisplayName" to journal.originalDisplayName,
            "targetDisplayName" to journal.targetDisplayName,
            "maskKind" to journal.maskKind,
            "customMaskUri" to journal.customMaskUri,
            "maskSha256" to journal.maskSha256,
            "savedHeadSha256" to journal.savedHeadSha256,
            "updatedAtEpochMillis" to journal.updatedAtEpochMillis,
        )
        return buildString {
            append('{')
            values.entries.forEachIndexed { index, (key, value) ->
                if (index > 0) append(',')
                appendString(key)
                append(':')
                when (value) {
                    null -> append("null")
                    is String -> appendString(value)
                    else -> append(value)
                }
            }
            append('}')
        }
    }

    fun decode(source: String): OperationJournal {
        val objectValues = FlatJsonParser(source).parseObject()
        val version = objectValues.requiredLong("schemaVersion")
        if (version != OPERATION_JOURNAL_SCHEMA_VERSION.toLong()) {
            throw JournalFormatException("Unsupported journal schema version: $version")
        }
        return OperationJournal(
            schemaVersion = OPERATION_JOURNAL_SCHEMA_VERSION,
            operationId = objectValues.requiredString("operationId"),
            kind = enumValueOfOrError("kind", objectValues.requiredString("kind")),
            phase = enumValueOfOrError("phase", objectValues.requiredString("phase")),
            uri = objectValues.requiredString("uri"),
            originalLength = objectValues.requiredLong("originalLength"),
            disguisedLength = objectValues.requiredLong("disguisedLength"),
            maskLength = objectValues.requiredLong("maskLength").toIntChecked("maskLength"),
            savedHeadLength = objectValues.requiredLong("savedHeadLength").toIntChecked("savedHeadLength"),
            tailStart = objectValues.requiredLong("tailStart"),
            originalDisplayName = objectValues.optionalString("originalDisplayName"),
            targetDisplayName = objectValues.optionalString("targetDisplayName"),
            maskKind = objectValues.requiredString("maskKind"),
            customMaskUri = objectValues.optionalString("customMaskUri"),
            maskSha256 = objectValues.requiredString("maskSha256"),
            savedHeadSha256 = objectValues.requiredString("savedHeadSha256"),
            updatedAtEpochMillis = objectValues.requiredLong("updatedAtEpochMillis"),
        )
    }

    private inline fun <reified T : Enum<T>> enumValueOfOrError(key: String, value: String): T = try {
        enumValueOf<T>(value)
    } catch (_: IllegalArgumentException) {
        throw JournalFormatException("Invalid $key in journal")
    }

    private fun Long.toIntChecked(key: String): Int {
        if (this !in Int.MIN_VALUE..Int.MAX_VALUE) throw JournalFormatException("$key is outside Int range")
        return toInt()
    }

    private fun Map<String, FlatJsonValue>.requiredString(key: String): String =
        (this[key] as? FlatJsonValue.StringValue)?.value
            ?: throw JournalFormatException("Missing or invalid journal field: $key")

    private fun Map<String, FlatJsonValue>.optionalString(key: String): String? = when (val value = this[key]) {
        null, FlatJsonValue.NullValue -> null
        is FlatJsonValue.StringValue -> value.value
        else -> throw JournalFormatException("Invalid nullable journal field: $key")
    }

    private fun Map<String, FlatJsonValue>.requiredLong(key: String): Long =
        (this[key] as? FlatJsonValue.NumberValue)?.value
            ?: throw JournalFormatException("Missing or invalid numeric journal field: $key")

    private fun StringBuilder.appendString(value: String) {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
                }
            }
        }
        append('"')
    }
}

private sealed interface FlatJsonValue {
    data class StringValue(val value: String) : FlatJsonValue
    data class NumberValue(val value: Long) : FlatJsonValue
    data object NullValue : FlatJsonValue
}

private class FlatJsonParser(private val source: String) {
    private var index = 0

    fun parseObject(): Map<String, FlatJsonValue> {
        skipWhitespace()
        expect('{')
        val values = linkedMapOf<String, FlatJsonValue>()
        skipWhitespace()
        if (peek() == '}') {
            index++
            return values
        }
        while (true) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            expect(':')
            skipWhitespace()
            if (values.put(key, parseValue()) != null) throw JournalFormatException("Duplicate journal key: $key")
            skipWhitespace()
            when (val next = take()) {
                ',' -> Unit
                '}' -> break
                else -> throw JournalFormatException("Unexpected journal character: $next")
            }
        }
        skipWhitespace()
        if (index != source.length) throw JournalFormatException("Trailing data in journal")
        return values
    }

    private fun parseValue(): FlatJsonValue = when (peek()) {
        '"' -> FlatJsonValue.StringValue(parseString())
        'n' -> {
            expectLiteral("null")
            FlatJsonValue.NullValue
        }
        '-', in '0'..'9' -> FlatJsonValue.NumberValue(parseNumber())
        else -> throw JournalFormatException("Unsupported journal value")
    }

    private fun parseString(): String {
        expect('"')
        return buildString {
            while (true) {
                val char = take()
                when (char) {
                    '"' -> return@buildString
                    '\\' -> append(parseEscape())
                    else -> {
                        if (char.code < 0x20) throw JournalFormatException("Control character in journal string")
                        append(char)
                    }
                }
            }
        }
    }

    private fun parseEscape(): Char = when (val escaped = take()) {
        '"', '\\', '/' -> escaped
        'b' -> '\b'
        'f' -> '\u000c'
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        'u' -> {
            val hex = source.substring(index, index + 4)
            index += 4
            hex.toInt(16).toChar()
        }
        else -> throw JournalFormatException("Invalid journal string escape")
    }

    private fun parseNumber(): Long {
        val start = index
        if (peek() == '-') index++
        if (peek() !in '0'..'9') throw JournalFormatException("Invalid journal number")
        while (peek() in '0'..'9') index++
        return source.substring(start, index).toLongOrNull()
            ?: throw JournalFormatException("Journal number is out of range")
    }

    private fun expectLiteral(value: String) {
        if (!source.startsWith(value, index)) throw JournalFormatException("Invalid journal literal")
        index += value.length
    }

    private fun expect(expected: Char) {
        if (take() != expected) throw JournalFormatException("Expected '$expected' in journal")
    }

    private fun take(): Char {
        if (index >= source.length) throw JournalFormatException("Unexpected end of journal")
        return source[index++]
    }

    private fun peek(): Char = if (index < source.length) source[index] else '\u0000'

    private fun skipWhitespace() {
        while (peek().isWhitespace()) index++
    }
}
