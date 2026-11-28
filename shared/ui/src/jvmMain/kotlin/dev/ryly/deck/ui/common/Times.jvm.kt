package dev.ryly.deck.ui.common

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

actual fun clockTime(ms: Long, now: Long, h24: Boolean): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    val sameDay = day.get(Calendar.YEAR) == today.get(Calendar.YEAR) && day.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    val time = SimpleDateFormat(if (h24) "H:mm" else "h:mm a", Locale.getDefault()).format(Date(ms))
    return if (sameDay) time else SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms)) + " " + time
}
