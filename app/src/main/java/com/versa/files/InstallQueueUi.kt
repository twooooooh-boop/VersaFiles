package com.versa.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The bulk install list: which APKs are done, open now, waiting or failed. */
@Composable
fun InstallQueueDialog() {
    val s = BulkQueue.session ?: return
    val done = s.entries.count { it.state == InstallState.DONE }
    AlertDialog(
        onDismissRequest = { if (!s.running) BulkQueue.closeSession() },
        title = { Text(if (s.running) "Installing $done of ${s.entries.size}" else "Install finished: $done of ${s.entries.size}") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(s.entries) { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            e.file.name,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            e.state.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (e.state) {
                                InstallState.DONE -> MaterialTheme.colorScheme.primary
                                InstallState.FAILED -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (s.running) {
                TextButton(onClick = { BulkQueue.stop() }) { Text("Stop") }
            } else {
                TextButton(onClick = { BulkQueue.closeSession() }) { Text("Close") }
            }
        }
    )
}
