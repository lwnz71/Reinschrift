package io.github.lwnz71.reinschrift.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.data.Entry

/** Drei Stufen: Kurzfassung, alle Informationen in Stichpunkten und bei Bedarf der ganze Text. */
@Composable
fun EntryContent(entry: Entry, modifier: Modifier = Modifier) {
    val inner = Modifier.padding(start = 14.dp, end = 4.dp)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entry.summary.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                TextBlock("Kurzfassung", entry.summary, inner.padding(bottom = 14.dp))
            }
        }
        if (entry.points.isEmpty()) {
            TextBlock(if (entry.summary.isEmpty()) "Text" else "Ganzer Text", entry.text, inner)
        } else {
            var open by rememberSaveable(entry.id) { mutableStateOf(false) }
            TextBlock("Alles in Stichpunkten", entry.points, inner)
            TextButton({ open = !open }) { Text(if (open) "Ganzen Text ausblenden" else "Ganzen Text anzeigen") }
            if (open) TextBlock("Ganzer Text", entry.text, inner)
        }
    }
}

@Composable
private fun TextBlock(title: String, text: String, modifier: Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            ActionIcon(R.drawable.ic_copy, "$title kopieren") { context.copyText(text) }
            ActionIcon(R.drawable.ic_share, "$title teilen") { context.shareText(text) }
        }
        SelectionContainer(Modifier.padding(end = 10.dp)) {
            Text(remember(text) { withBoldHeadings(text) }, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Hebt Themenzeilen über Stichpunkten hervor; anderer Text bleibt, wie er ist. */
private fun withBoldHeadings(text: String) = buildAnnotatedString {
    val lines = text.lines()
    lines.forEachIndexed { index, line ->
        if (index > 0) append('\n')
        val heading = line.endsWith(':') && lines.getOrNull(index + 1)?.startsWith("•") == true && !line.startsWith("•")
        if (heading) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line) } else append(line)
    }
}
