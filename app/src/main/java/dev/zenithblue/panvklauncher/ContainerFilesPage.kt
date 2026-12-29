// SPDX-License-Identifier: MIT
package dev.zenithblue.panvklauncher

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun ContainerFilesPage(
    enabled: Boolean,
    onOpenExplorer: (ContainerProfile) -> Unit,
    onSelectionChanged: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var revision by remember { mutableIntStateOf(0) }
    var fileProfile by remember { mutableStateOf<ContainerProfile?>(null) }
    var storageAccess by remember { mutableStateOf(StorageAccess.granted(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) storageAccess = StorageAccess.granted(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val profiles = remember(revision) {
        runCatching { ContainerRegistry.list(context) }.getOrElse { emptyList() }
    }
    val activeId = remember(revision) {
        runCatching { ContainerRegistry.activeId(context) }.getOrNull() ?: profiles.firstOrNull()?.id.orEmpty()
    }

    fun refresh() { revision++ }
    fun report(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    val open = fileProfile
    if (open != null) {
        val directory = remember(open.id) { ContainerRegistry.directory(context, open.id) }
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { fileProfile = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = Lang.s(R.string.common_back))
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(open.name, style = MaterialTheme.typography.titleMedium)
                    Text("Container file manager", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            ContainerFileManagerScreen(
                containerName = open.name,
                containerDir = directory,
                storageAccess = storageAccess,
                onBack = { fileProfile = null },
                onRequestStorageAccess = {
                    StorageAccess.request(context) {
                        report("Storage permission is not available on this Android version.")
                    }
                }
            )
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Wine containers", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Each profile keeps its own Windows files, programs and settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        ContainersScreen(
            profiles = profiles,
            activeId = activeId,
            busy = !enabled,
            onSelect = { profile ->
                runCatching { ContainerRegistry.select(context, profile.id) }
                    .onSuccess { refresh(); onSelectionChanged() }
                    .onFailure { report(it.message ?: "Could not select this container.") }
            },
            onCreate = { name ->
                runCatching {
                    ContainerRegistry.create(context, name).also { ContainerRegistry.select(context, it.id) }
                }.onSuccess { created ->
                    refresh()
                    onSelectionChanged()
                    report("Created container ${created.name}")
                }
                    .onFailure { report(it.message ?: "Could not create this container.") }
            },
            onOpenFiles = { profile -> fileProfile = profile },
            onOpenExplorer = { profile ->
                runCatching { ContainerRegistry.select(context, profile.id) }
                    .onSuccess { refresh(); onSelectionChanged(); onOpenExplorer(profile) }
                    .onFailure { report(it.message ?: "Could not select this container.") }
            },
            onRename = { profile, name ->
                runCatching { ContainerRegistry.rename(context, profile.id, name) }
                    .onSuccess { refresh(); report("Container renamed.") }
                    .onFailure { report(it.message ?: "Could not rename this container.") }
            },
            onDelete = { profile ->
                val message = runCatching { ContainerRegistry.delete(context, profile.id) }
                    .getOrElse { it.message ?: "Could not delete this container." }
                refresh()
                onSelectionChanged()
                report(message)
            },
            footer = { OldContainerList(enabled = enabled) }
        )
    }
}
