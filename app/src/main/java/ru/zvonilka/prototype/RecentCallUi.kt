package ru.zvonilka.prototype

import android.provider.CallLog.Calls
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun CallDirection(group: RecentGroup) {
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val type = group.latest.type
    val tint = when {
        group.cancelled -> neutral
        type == Calls.OUTGOING_TYPE -> Color(0xFF219653)
        type == Calls.INCOMING_TYPE -> Color(0xFF2684EA)
        type == Calls.MISSED_TYPE -> Red
        else -> neutral
    }
    val arrow = when (type) {
        Calls.OUTGOING_TYPE -> Icons.Default.CallMade
        Calls.MISSED_TYPE -> Icons.Default.CallMissed
        else -> Icons.Default.CallReceived
    }
    Box(Modifier.size(24.dp)) {
        Icon(Icons.Default.Call, null, Modifier.size(18.dp).align(Alignment.BottomStart), tint = neutral)
        Icon(arrow, null, Modifier.size(12.dp).align(Alignment.TopEnd), tint = tint)
    }
}

@Composable
internal fun RecentCallRow(
    group: RecentGroup,
    name: String,
    zone: ZoneId,
    editing: Boolean,
    chosen: Boolean,
    select: () -> Unit,
    onCall: () -> Unit,
    onInfo: () -> Unit,
    onLong: () -> Unit,
    deleteSingle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint = historyColor(group.latest.type)
    SwipeCall(
        shape = RoundedCornerShape(0.dp), containerColor = colors.background,
        enabled = !editing, onCall = onCall, onTap = onInfo, onLong = onLong
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .then(if (editing) Modifier.clickable(onClick = select) else Modifier)
                    .background(if (chosen) colors.primaryContainer else Color.Transparent)
                    .heightIn(min = 56.dp).padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (editing) {
                    IconButton(onClick = deleteSingle) {
                        Icon(Icons.Default.RemoveCircle, "Удалить вызов", tint = Red)
                    }
                }
                CallDirection(group)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                    // Reserve the count before ellipsizing a long contact name.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f, fill = false), color = tint,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (group.count > 1) {
                            Text(" (${group.count})", color = tint, style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                    Text(group.kind, color = colors.onSurfaceVariant, fontSize = 13.sp,
                        lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(group.latest.historyTime(zone), Modifier.padding(start = 6.dp, end = 2.dp),
                    fontSize = 14.sp, color = colors.onSurfaceVariant, maxLines = 1)
                if (!editing) {
                    IconButton(onClick = onInfo) {
                        Icon(Icons.Outlined.Info, "Сведения о вызовах: $name",
                            tint = colors.primary.copy(alpha = .85f), modifier = Modifier.size(20.dp))
                    }
                }
            }
            HorizontalDivider(Modifier.padding(start = if (editing) 52.dp else 4.dp),
                thickness = .5.dp, color = colors.outlineVariant.copy(alpha = .68f))
        }
    }
}

private val detailDate = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecentDetails(
    group: RecentGroup,
    name: String,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onCall: () -> Unit,
    onCopy: () -> Unit,
    onContact: (() -> Unit)?,
    onDelete: (Long) -> Unit,
    loading: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val number = NumberTools.display(group.latest.number)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (number.isNotBlank() && number != name && recentNumberKey(group.latest.number) != null)
                        Text(number, color = colors.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Закрыть") }
            }
            if (recentNumberKey(group.latest.number) != null) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = onCall) { Text("Позвонить") }
                    TextButton(onClick = onCopy) { Text("Копировать") }
                    if (onContact != null) TextButton(onClick = onContact) { Text("Контакт") }
                }
            }
            Text(group.day.format(detailDate), style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            Row(Modifier.fillMaxWidth().padding(end = 48.dp)) {
                Text(group.kind + if (group.count > 1) " (${group.count})" else "",
                    Modifier.weight(1f), color = historyColor(group.latest.type), fontWeight = FontWeight.SemiBold)
                Text("Длительность", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                items(group.calls, key = { it.id }) { call ->
                    val time = call.historyTime(zone, exact = true)
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(time, Modifier.weight(1f))
                        Text(NumberTools.duration(call.seconds), color = colors.onSurfaceVariant)
                        IconButton(enabled = !loading, onClick = { onDelete(call.id) }) {
                            Icon(Icons.Default.Delete, "Удалить вызов в $time",
                                modifier = Modifier.size(19.dp), tint = colors.error)
                        }
                    }
                }
            }
        }
    }
}
