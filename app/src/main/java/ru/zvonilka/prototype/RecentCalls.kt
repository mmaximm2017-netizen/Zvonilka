package ru.zvonilka.prototype

import android.provider.CallLog.Calls
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortTime = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private val exactTime = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
private val russian = Locale("ru")
private val weekday = DateTimeFormatter.ofPattern("EEEE", russian)
private val fullDate = DateTimeFormatter.ofPattern("d MMMM yyyy", russian)

internal fun LocalDate.recentHeading(today: LocalDate): String = when {
    this == today -> "Сегодня"
    this == today.minusDays(1) -> "Вчера"
    isBefore(today) && isAfter(today.minusDays(7)) ->
        format(weekday).replaceFirstChar { it.titlecase(russian) }
    else -> format(fullDate)
}

internal fun HistoryRecord.historyTime(zone: ZoneId, exact: Boolean = false): String =
    Instant.ofEpochMilli(date).atZone(zone).format(if (exact) exactTime else shortTime)

internal class RecentGroup(
    val day: LocalDate,
    val calls: List<HistoryRecord>,
    val cancelled: Boolean
) {
    val latest get() = calls.first()
    val count get() = calls.size
    val kind: String get() = when {
        cancelled -> if (count > 1) "Отменённые" else "Отменённый"
        latest.type == Calls.MISSED_TYPE -> if (count > 1) "Пропущенные" else "Пропущенный"
        latest.type == Calls.OUTGOING_TYPE -> if (count > 1) "Исходящие" else "Исходящий"
        latest.type == Calls.REJECTED_TYPE -> if (count > 1) "Отклонённые" else "Отклонённый"
        latest.type == Calls.BLOCKED_TYPE -> if (count > 1) "Заблокированные" else "Заблокированный"
        else -> if (count > 1) "Входящие" else "Входящий"
    }
}

// Anonymous numbers and provider placeholders must never identify the same caller.
internal fun recentNumberKey(raw: String): String? {
    val value = raw.trim()
    if (value.isEmpty() || value.startsWith('-') || value.any { it !in "0123456789+*# ().-" }) return null
    return NumberTools.key(value).takeIf { key -> key.any { it.isDigit() } }
}

// PhoneData and its snapshot are newest first. Take adjacent runs before filtering,
// otherwise an intervening answered call would disappear in the missed-only tab.
internal fun groupRecentCalls(
    rows: List<HistoryRecord>,
    zone: ZoneId,
    wasCancelled: (HistoryRecord) -> Boolean
): List<RecentGroup> = buildList {
    var start = 0
    var prevKey: String? = null
    var prevDay: LocalDate? = null
    var prevCancelled = false
    rows.forEachIndexed { index, call ->
        val day = Instant.ofEpochMilli(call.date).atZone(zone).toLocalDate()
        val key = recentNumberKey(call.number)
        val cancelled = call.type == Calls.OUTGOING_TYPE && call.seconds == 0L && wasCancelled(call)
        val first = rows[start]
        if (index > 0 && (key == null || key != prevKey || day != prevDay ||
                    call.type != first.type || call.accountId != first.accountId ||
                    cancelled != prevCancelled)) {
            add(RecentGroup(checkNotNull(prevDay), rows.subList(start, index), prevCancelled))
            start = index
        }
        prevDay = day
        prevKey = key
        prevCancelled = cancelled
    }
    prevDay?.let { add(RecentGroup(it, rows.subList(start, rows.size), prevCancelled)) }
}

internal fun List<RecentGroup>.visibleRecents(missedOnly: Boolean, editing: Boolean): List<RecentGroup> {
    val visible = if (missedOnly) filter { it.latest.type == Calls.MISSED_TYPE } else this
    if (!editing) return visible
    // Keep edit mode one-to-one with CallLog IDs, including when selecting all.
    return buildList {
        for (group in visible) {
            if (group.count == 1) add(group)
            else group.calls.forEach { add(RecentGroup(group.day, listOf(it), group.cancelled)) }
        }
    }
}
