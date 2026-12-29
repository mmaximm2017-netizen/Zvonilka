package ru.zvonilka.prototype

import android.provider.CallLog.Calls
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RecentCallsTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 29)
    private val now = today.atTime(19, 18, 35).atZone(zone).toInstant().toEpochMilli()
    private fun call(i: Int) = HistoryRecord(i.toLong(), "+7 000 000-00-01", Calls.INCOMING_TYPE,
        now - i * 60_000L, i + 1L, "a")
    private fun groups(vararg rows: HistoryRecord) = groupRecentCalls(rows.toList(), zone) { false }

    @Test fun oneRowWithJustTheLatestTimeAndAllOriginalDetails() {
        for (size in listOf(1, 2, 10, 100)) {
            val rows = List(size, ::call)
            val group = groupRecentCalls(rows, zone) { false }.single()
            assertEquals(size, group.count)
            assertEquals("19:18", group.latest.historyTime(zone))
            assertEquals(if (size == 1) "Входящий" else "Входящие", group.kind)
            assertEquals(rows, group.calls)
            assertEquals("19:18:35", group.calls.first().historyTime(zone, exact = true))
            assertEquals(size.toLong(), group.calls.last().seconds)
        }
    }

    @Test fun editShowsEveryOriginalIdSeparately() {
        val rows = List(100, ::call)
        val edit = groupRecentCalls(rows, zone) { false }.visibleRecents(false, true)
        assertEquals(rows, edit.map { it.calls.single() })
        assertTrue(groups().visibleRecents(true, false).isEmpty())
    }

    @Test fun normalizeButDoNotMixNumbersAccountsOrHiddenCallers() {
        val rows = groups(call(0), call(1).copy(number = "8 (000) 000-00-01"),
            call(2).copy(accountId = "b"), call(3).copy(number = "123", accountId = "b"), call(4))
        assertEquals(listOf(2, 1, 1, 1), rows.map { it.count })
        for (raw in listOf("", "-1", "-2", "unknown", "user1@example.invalid")) {
            assertEquals(2, groups(call(0).copy(number = raw), call(1).copy(number = raw)).size)
        }
    }

    @Test fun missedFilterDoesNotJoinAcrossOtherCalls() {
        fun missed(i: Int) = call(i).copy(type = Calls.MISSED_TYPE, seconds = 0)
        val rows = groups(missed(0), missed(1), call(2), missed(3))
        assertEquals(listOf(2, 1), rows.visibleRecents(true, false).map { it.count })
        assertEquals(listOf(0L, 1L, 3L), rows.visibleRecents(true, true).map { it.latest.id })
        assertEquals("Пропущенные", rows.first().kind)
    }

    @Test fun localMidnightIsABoundaryEvenOnSameUtcDate() {
        val midnight = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = groups(call(0).copy(date = midnight), call(1).copy(date = midnight - 1))
        assertEquals(listOf("Сегодня", "Вчера"), rows.map { it.day.recentHeading(today) })
        assertEquals(listOf("00:00", "23:59"), rows.map { it.latest.historyTime(zone) })
        assertEquals("Воскресенье", today.minusDays(2).recentHeading(today))
        assertEquals("22 декабря 2026", today.minusDays(7).recentHeading(today))
    }

    @Test fun separateOutgoingCancelledAndRejected() {
        val outgoing = List(3) { call(it).copy(type = Calls.OUTGOING_TYPE, seconds = 0) }
        val rows = groupRecentCalls(outgoing + call(3).copy(type = Calls.REJECTED_TYPE), zone) { it.id != 0L }
        assertEquals(listOf("Исходящий", "Отменённые", "Отклонённый"), rows.map { it.kind })
    }
}
