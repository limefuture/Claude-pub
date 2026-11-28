package hu.kepnezegeto

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Minden indítás előtt: sorrend, váltási idő, almappák, ismétlés. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideshowSetupDialog(
    request: SlideshowRequest,
    initial: SlideshowSettings,
    onDismiss: () -> Unit,
    onStart: (SlideshowSettings) -> Unit,
) {
    var random by remember(request) { mutableStateOf(initial.random) }
    var secondsText by remember(request) { mutableStateOf(initial.seconds.toString()) }
    var includeSub by remember(request) { mutableStateOf(initial.includeSubfolders) }
    var loop by remember(request) { mutableStateOf(initial.loop) }
    val seconds = secondsText.toIntOrNull()?.takeIf { it in 1..3600 }
    val hasFolders = request.sources.any { it.isFolder }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Diavetítés") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    request.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SwitchRow("Véletlenszerű sorrend", random) { random = it }
                Text("Váltás ennyi másodpercenként:")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        secondsText = ((seconds ?: 2) - 1).coerceAtLeast(1).toString()
                    }) { Icon(Icons.Filled.Remove, "Kevesebb") }
                    OutlinedTextField(
                        value = secondsText,
                        onValueChange = { v -> secondsText = v.filter { it.isDigit() }.take(4) },
                        singleLine = true,
                        isError = seconds == null,
                        suffix = { Text("mp") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(110.dp),
                    )
                    IconButton(onClick = {
                        secondsText = ((seconds ?: 0) + 1).coerceAtMost(3600).toString()
                    }) { Icon(Icons.Filled.Add, "Több") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (v in listOf(3, 5, 10, 30)) {
                        FilterChip(
                            selected = seconds == v,
                            onClick = { secondsText = v.toString() },
                            label = { Text("$v") },
                        )
                    }
                }
                if (hasFolders) {
                    SwitchRow("Almappák képeivel együtt", includeSub) { includeSub = it }
                }
                SwitchRow("Ismétlés a végén", loop) { loop = it }
            }
        },
        confirmButton = {
            TextButton(
                enabled = seconds != null,
                onClick = { if (seconds != null) onStart(SlideshowSettings(random, seconds, includeSub, loop)) },
            ) { Text("Indítás") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}

@Composable
fun AddToPlaylistDialog(store: PlaylistStore, items: List<PlaylistItem>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var newName by remember { mutableStateOf("") }

    fun addTo(p: Playlist) {
        val n = store.addItems(p.id, items)
        val msg = if (n > 0) "$n elem hozzáadva: ${p.name}" else "Már mind szerepel ebben a listában: ${p.name}"
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (items.size == 1) "Hozzáadás listához" else "${items.size} elem hozzáadása listához") },
        text = {
            Column {
                if (store.playlists.isEmpty()) {
                    Text("Még nincs lejátszási lista, hozz létre egyet:")
                } else {
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(store.playlists, key = { it.id }) { p ->
                            ListItem(
                                headlineContent = { Text(p.name) },
                                supportingContent = { Text("${p.items.size} elem") },
                                leadingContent = { Icon(Icons.Filled.PlaylistPlay, null) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable { addTo(p) },
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Új lista neve") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        enabled = newName.isNotBlank(),
                        onClick = { addTo(store.create(newName)) },
                    ) { Icon(Icons.Filled.Add, "Létrehozás és hozzáadás") }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Név") },
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Mégse") } },
    )
}
