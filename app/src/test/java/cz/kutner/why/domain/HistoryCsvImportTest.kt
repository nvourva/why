package cz.kutner.why.domain

import cz.kutner.why.data.db.Reason
import cz.kutner.why.data.db.UnlockEvent
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryCsvImportTest {

    private val zone = ZoneId.of("Europe/Prague")
    private val base = 1732540800000L // 2024-11-25 15:00 UTC

    private fun write(vararg events: UnlockEvent, reasons: Map<Long, Reason> = emptyMap()): String {
        val out = StringBuilder()
        writeHistoryCsv(out, events.toList(), reasons, zone)
        return out.toString()
    }

    private fun reason(id: Long, label: String) = Reason(id = id, label = label, shape = "Circle", color = "Blue")

    @Test
    fun `round trip restores every answer kind`() {
        val events = listOf(
            UnlockEvent(id = 1, unlockedAt = base, lockedAt = base + 65_000, reasonId = 2),
            UnlockEvent(id = 2, unlockedAt = base + 600_000, lockedAt = base + 660_000, isHabit = true),
            UnlockEvent(id = 3, unlockedAt = base + 1_200_000, lockedAt = base + 1_260_000, isAppCheck = true),
            UnlockEvent(id = 4, unlockedAt = base + 1_800_000, lockedAt = base + 1_860_000),
            UnlockEvent(id = 5, unlockedAt = base + 2_400_000, lockedAt = base + 2_460_000, customText = "Reading news", customKey = "reading news"),
        )
        val csv = write(*events.toTypedArray(), reasons = mapOf(2L to reason(2, "Messages")))
        val rows = readHistoryCsv(csv)

        assertEquals(5, rows.size)
        assertEquals(base, rows[0].event.unlockedAt)
        assertEquals(base + 65_000, rows[0].event.lockedAt)
        assertEquals("Messages", rows[0].reasonLabel)
        assertNull(rows[0].event.isHabit.takeIf { it })
        assertTrue(rows[1].event.isHabit)
        assertTrue(rows[2].event.isAppCheck)
        assertNull(rows[3].event.reasonId)
        assertEquals(base + 1_860_000, rows[3].event.lockedAt)
        assertEquals("Reading news", rows[4].event.customText)
    }

    @Test
    fun `a still open session imports with no end`() {
        val csv = write(UnlockEvent(id = 1, unlockedAt = base))
        val row = readHistoryCsv(csv).single()
        assertNull(row.event.lockedAt)
        assertEquals(base, row.event.unlockedAt)
    }

    @Test
    fun `labels with commas quotes and newlines survive the round trip`() {
        val label = "Work, \"deep\" focus\nafter lunch"
        val csv = write(UnlockEvent(id = 1, unlockedAt = base, lockedAt = base + 1000, reasonId = 3), reasons = mapOf(3L to reason(3, label)))
        assertEquals(label, readHistoryCsv(csv).single().reasonLabel)
    }

    @Test
    fun `unknown kind fails with the record number`() {
        val csv = write(UnlockEvent(id = 1, unlockedAt = base, isHabit = true)).replace("habit", "sleep")
        val error = assertFailsWith<IllegalArgumentException> { readHistoryCsv(csv) }
        assertTrue(error.message!!.contains("Record 2"), error.message)
    }

    @Test
    fun `wrong header fails`() {
        val error = assertFailsWith<IllegalArgumentException> { readHistoryCsv("a,b,c,d\n1,2,3,4") }
        assertTrue(error.message!!.contains("header"), error.message)
    }

    @Test
    fun `trailing newline is fine`() {
        val csv = write(UnlockEvent(id = 1, unlockedAt = base))
        assertTrue(csv.endsWith("\n"))
        assertEquals(1, readHistoryCsv(csv).size)
    }

    @Test
    fun `empty input yields nothing`() {
        assertEquals(0, readHistoryCsv("").size)
    }

    @Test
    fun `bad seconds fail with the record number`() {
        val csv = "unlocked_at,seconds,answer,reason\n2026-11-25T15:00:00+01:00,soon,habit,"
        val error = assertFailsWith<IllegalArgumentException> { readHistoryCsv(csv) }
        assertTrue(error.message!!.contains("Record 2"), error.message)
    }
}
