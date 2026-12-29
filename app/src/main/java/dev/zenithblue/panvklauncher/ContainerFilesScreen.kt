package dev.zenithblue.panvklauncher

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ContainersScreen(
    profiles: List<ContainerProfile>,
    activeId: String,
    busy: Boolean,
    onSelect: (ContainerProfile) -> Unit,
    onCreate: (String) -> Unit,
    onOpenFiles: (ContainerProfile) -> Unit,
    onOpenExplorer: (ContainerProfile) -> Unit,
    onRename: (ContainerProfile, String) -> Unit,
    onDelete: (ContainerProfile) -> Unit,
    footer: @Composable () -> Unit = {}
) {
    var createDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ContainerProfile?>(null) }
    var renameName by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ContainerProfile?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Each container has its own Wine prefix, installed Windows programs and configuration. Choose which one PanPlay uses for new games, or open its tools from the options menu.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Button(
                onClick = { createName = ""; createDialog = true },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Create new container")
            }
        }
        items(profiles, key = { it.id }) { profile ->
            var menuExpanded by remember(profile.id) { mutableStateOf(false) }
            val active = profile.id == activeId
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow
                )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (active) "Currently selected for game launches" else "Separate Wine environment",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Container options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (active) "Selected container" else "Use this container") },
                                enabled = !active && !busy,
                                onClick = { menuExpanded = false; onSelect(profile) }
                            )
                            DropdownMenuItem(
                                text = { Text("Manage files and drives") },
                                enabled = !busy,
                                onClick = { menuExpanded = false; onOpenFiles(profile) }
                            )
                            DropdownMenuItem(
                                text = { Text("Open Wine Explorer") },
                                enabled = !busy,
                                onClick = { menuExpanded = false; onOpenExplorer(profile) }
                            )
                            DropdownMenuItem(
                                text = { Text("Rename") },
                                onClick = {
                                    menuExpanded = false
                                    renameName = profile.name
                                    renameTarget = profile
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete container") },
                                enabled = !busy && profiles.size > 1,
                                onClick = { menuExpanded = false; deleteTarget = profile }
                            )
                        }
                    }
                    if (!active) {
                        OutlinedButton(
                            onClick = { onSelect(profile) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        ) { Text("Use this container") }
                    }
                }
            }
        }
        item { footer() }
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { createDialog = false },
            title = { Text("Create container") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a name for this Wine environment.")
                    OutlinedTextField(
                        value = createName,
                        onValueChange = { createName = it },
                        label = { Text("Container name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = createName.isNotBlank() && !busy,
                    onClick = { createDialog = false; onCreate(createName) }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { createDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { profile ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename container") },
            text = {
                OutlinedTextField(
                    value = renameName,
                    onValueChange = { renameName = it },
                    label = { Text("Container name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameName.isNotBlank(),
                    onClick = {
                        renameTarget = null
                        onRename(profile, renameName)
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { profile ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${profile.name}?") },
            text = {
                Text("This permanently deletes this container's Wine prefix, installed Windows programs and files. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = { deleteTarget = null; onDelete(profile) },
                    enabled = !busy
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}
