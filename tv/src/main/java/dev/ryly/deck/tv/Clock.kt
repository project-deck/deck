package dev.ryly.deck.tv

import android.text.format.DateFormat
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Calendar

/** The time, with a smaller AM/PM, as on Deck's status bar. Follows the system's 12/24-hour setting. */
@Composable
fun Clock(
    modifier: Modifier = Modifier,
    big: TextUnit = 26.sp,
    small: TextUnit = 15.sp,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val m = cal.get(Calendar.MINUTE)
    val (time, ampm) = if (DateFormat.is24HourFormat(context)) {
        "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), m) to ""
    } else {
        val h = cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        "%d:%02d".format(h, m) to if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
    }
    Text(
        buildAnnotatedString {
            append(time)
            if (ampm.isNotEmpty()) withStyle(SpanStyle(fontSize = small)) { append(ampm) }
        },
        modifier, fontSize = big, fontWeight = FontWeight.Medium, color = color,
    )
}
