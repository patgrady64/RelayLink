package com.pgdevhouse.callerlens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.pgdevhouse.callerlens.data.CallOutcome
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
internal fun outcomeColor(outcome: CallOutcome): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (light, night) = when (outcome) {
        CallOutcome.ANSWERED -> 0xFF1B6E2D to 0xFF81C784
        CallOutcome.OUTGOING -> 0xFF1257B0 to 0xFF90CAF9
        CallOutcome.MISSED -> 0xFFB3261E to 0xFFF2B8B5
        CallOutcome.VOICEMAIL -> 0xFF6A1B9A to 0xFFCE93D8
        CallOutcome.DECLINED -> 0xFF9A4600 to 0xFFFFB74D
        CallOutcome.ELSEWHERE -> 0xFF00695C to 0xFF80CBC4
        CallOutcome.BLOCKED, CallOutcome.UNKNOWN -> 0xFF5F6368 to 0xFFBDC1C6
    }
    return Color(if (dark) night else light)
}

@Composable
internal fun CallOutcomeIcon(outcome: CallOutcome) {
    val icon = when (outcome) {
        CallOutcome.ANSWERED -> Icons.Default.CallReceived
        CallOutcome.OUTGOING -> Icons.Default.CallMade
        CallOutcome.MISSED -> Icons.Default.CallMissed
        CallOutcome.VOICEMAIL -> Icons.Default.Voicemail
        CallOutcome.DECLINED -> Icons.Default.CallEnd
        CallOutcome.BLOCKED -> Icons.Default.Block
        CallOutcome.ELSEWHERE -> Icons.Default.Devices
        CallOutcome.UNKNOWN -> Icons.Default.Help
    }
    Icon(icon, "${outcome.label} call", tint = outcomeColor(outcome))
}

internal fun callDayLabel(time: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = time }
    val other = Calendar.getInstance()
    fun same() = day.get(Calendar.YEAR) == other.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)
    if (same()) return "Today"
    other.add(Calendar.DAY_OF_YEAR, -1)
    return if (same()) "Yesterday" else DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))
}
