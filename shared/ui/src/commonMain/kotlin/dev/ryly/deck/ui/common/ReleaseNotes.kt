package dev.ryly.deck.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

// Release notes, as written on GitHub: Markdown with headings, lists, paragraphs, bold, italic, code
// and links. Anything else shows as its text. Links aren't followed: the notes are read on the deck.

/**
 * [markdown] as text. Each version's notes are short, so this is a plain Column: put it in a
 * scrolling parent.
 */
@Composable
fun ReleaseNotes(markdown: String, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { NotesBlock.parse(markdown) }
    val c = MaterialTheme.colorScheme
    val accent = c.primary
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (b in blocks) when (b) {
            is NotesBlock.Heading -> Text(
                inline(b.text, accent), style = MaterialTheme.typography.titleMedium, color = c.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
            is NotesBlock.Item -> Row(Modifier.padding(start = (b.depth * 20).dp)) {
                Text(b.marker, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, modifier = Modifier.width(24.dp))
                Text(inline(b.text, accent), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
            }
            is NotesBlock.Paragraph -> Text(inline(b.text, accent), style = MaterialTheme.typography.bodyLarge, color = c.onSurface)
        }
    }
}

internal sealed interface NotesBlock {
    data class Heading(val text: String) : NotesBlock
    /** A list item. [marker] is "•" or its number ("2."). */
    data class Item(val text: String, val marker: String, val depth: Int) : NotesBlock
    data class Paragraph(val text: String) : NotesBlock

    companion object {
        private val COMMENT = Regex("""<!--[\s\S]*?-->""")
        private val HEADING = Regex("""^#{1,6}\s+(.*?)\s*#*$""")
        private val BULLET = Regex("""^(\s*)[-*+]\s+(.*)$""")
        private val NUMBER = Regex("""^(\s*)(\d+)[.)]\s+(.*)$""")
        private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")

        fun parse(markdown: String): List<NotesBlock> {
            val out = mutableListOf<NotesBlock>()
            val para = StringBuilder()
            fun flush() {
                if (para.isNotBlank()) out += Paragraph(para.toString().trim())
                para.clear()
            }
            for (raw in COMMENT.replace(markdown.replace("\r\n", "\n"), "").lines()) {
                val line = raw.trimEnd()
                if (line.isBlank() || RULE.matches(line)) { flush(); continue }
                val heading = HEADING.matchEntire(line.trimStart())
                val bullet = BULLET.matchEntire(line)
                val number = NUMBER.matchEntire(line)
                val last = out.lastOrNull()
                when {
                    heading != null -> { flush(); out += Heading(heading.groupValues[1]) }
                    bullet != null -> { flush(); out += Item(bullet.groupValues[2], "•", bullet.groupValues[1].length / 2) }
                    number != null -> { flush(); out += Item(number.groupValues[3], number.groupValues[2] + ".", number.groupValues[1].length / 2) }
                    // A line indented under a list item continues it.
                    para.isEmpty() && last is Item && raw.startsWith(" ") -> out[out.lastIndex] = last.copy(text = last.text + " " + line.trim())
                    else -> para.append(if (para.isEmpty()) "" else " ").append(line.trim())
                }
            }
            flush()
            return out
        }
    }
}

private val INLINE = Regex("""\*\*(.+?)\*\*|__(.+?)__|`([^`]+)`|\[([^\]]+)]\(([^)\s]+)\)|\*(\S(?:.*?\S)?)\*""")

/** Bold, italic, code and links in one line of [text]; links show their text in [accent]. */
internal fun inline(text: String, accent: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(at, m.range.first))
        val g = m.groupValues
        when {
            g[1].isNotEmpty() || g[2].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(g[1].ifEmpty { g[2] }) }
            g[3].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(g[3]) }
            g[4].isNotEmpty() -> withStyle(SpanStyle(color = accent)) { append(g[4]) }
            else -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[6]) }
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}
