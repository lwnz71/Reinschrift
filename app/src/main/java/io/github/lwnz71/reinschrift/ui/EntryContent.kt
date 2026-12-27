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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.lwnz71.reinschrift.R
import io.github.lwnz71.reinschrift.data.Entry

/** Kurzfassung oben, bereinigter Wortlaut darunter, jeweils einzeln kopierbar. */
@Composable
fun EntryContent(entry: Entry, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (entry.summary.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                TextBlock("Kurzfassung", entry.summary, Modifier.padding(start = 14.dp, end = 4.dp, bottom = 14.dp))
            }
        }
        TextBlock(
            if (entry.summary.isEmpty()) "Text" else "Ganzer Text",
            entry.text,
            Modifier.padding(start = 14.dp, end = 4.dp),
        )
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
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
