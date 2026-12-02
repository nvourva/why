package cz.kutner.why.domain

import cz.kutner.why.data.db.UnlockEvent
import java.time.OffsetDateTime

/** One CSV history row: the event with [reasonLabel] set for answered reasons; [event.reasonId] resolves on import. */
data class ImportedRow(val event: UnlockEvent, val reasonLabel: String? = null)

/** Reads what [writeHistoryCsv] wrote. Throws [IllegalArgumentException] with the record number on malformed input. */
fun readHistoryCsv(content: String): List<ImportedRow> {
    val records = csvRecords(content)
    if (records.isEmpty()) return emptyList()
    val header = records.first()
    if (header != listOf("unlocked_at", "seconds", "answer", "reason")) {
        throw IllegalArgumentException("Unexpected header: $header")
    }
    return records.drop(1).mapIndexedNotNull { index, fields ->
        val record = index + 2
        if (fields.size == 1 && fields[0].isEmpty()) return@mapIndexedNotNull null
        check(fields.size == 4) { "Record $record: expected 4 fields, got ${fields.size}" }
        val at = at(fields[0], record)
        val seconds = fields[1].takeIf { it.isNotEmpty() }?.let {
            val parsed = it.toIntOrNull()
            if (parsed == null || parsed < 0) throw IllegalArgumentException("Record $record: seconds is not a duration: $it")
            parsed
        }
        val lockedAt = seconds?.let { at + it * 1000L }
        val label = fields[3]
        val event = when (fields[2]) {
            "habit" -> UnlockEvent(unlockedAt = at, lockedAt = lockedAt, isHabit = true)
            "app" -> UnlockEvent(unlockedAt = at, lockedAt = lockedAt, isAppCheck = true)
            "none" -> UnlockEvent(unlockedAt = at, lockedAt = lockedAt)
            "typed" -> UnlockEvent(unlockedAt = at, lockedAt = lockedAt, customText = label.ifEmpty { null })
            "reason" -> {
                check(label.isNotEmpty()) { "Record $record: reason label is empty" }
                UnlockEvent(unlockedAt = at, lockedAt = lockedAt)
            }
            else -> throw IllegalArgumentException("Record $record: unknown answer kind: ${fields[2]}")
        }
        ImportedRow(event, if (fields[2] == "reason") label else null)
    }
}

private fun at(value: String, record: Int): Long = try {
    OffsetDateTime.parse(value).toInstant().toEpochMilli()
} catch (e: Exception) {
    throw IllegalArgumentException("Record $record: not a timestamp: $value")
}

/** Splits CSV content into records of fields; quoted fields may contain commas, quotes (as "") and newlines. */
private fun csvRecords(content: String): List<List<String>> {
    val records = ArrayList<List<String>>()
    val field = StringBuilder()
    val record = ArrayList<String>()

    fun endField() {
        record.add(field.toString())
        field.setLength(0)
    }

    fun endRecord() {
        endField()
        records.add(record.toList())
        record.clear()
    }

    var inQuotes = false
    var i = 0
    while (i < content.length) {
        val c = content[i]
        when {
            inQuotes ->
                if (c == '"') {
                    if (i + 1 < content.length && content[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(c)
                }
            c == '"' && field.isEmpty() -> inQuotes = true
            c == ',' -> endField()
            c == '\n' || c == '\r' -> {
                if (c == '\r' && i + 1 < content.length && content[i + 1] == '\n') i++
                endRecord()
            }
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || record.isNotEmpty()) endRecord()
    return records
}
