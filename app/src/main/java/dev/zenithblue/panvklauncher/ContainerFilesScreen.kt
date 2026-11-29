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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
fun ContainerDrivesScreen(
    containerReady: Boolean,
    wineRunning: Boolean,
    storageAccess: Boolean,
    onOpenCDrive: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSharedStorage: () -> Unit,
    onOpenContainer: () -> Unit,
    onRequestStorageAccess: () -> Unit
) {
    PageList {
        item {
            Text(
                "Browse and manage the files mapped into the Wine container. These views use Android Files directly and do not start Wine.",
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            DriveCard(
                icon = Icons.Rounded.FolderOpen,
                title = "C: Windows drive",
                description = "The Wine prefix, including Windows, Program Files, users and installed game data.",
                path = "container/.wine/drive_c",
                action = "Open C: drive",
                enabled = containerReady && !wineRunning,
                onClick = onOpenCDrive
            )
        }
        item {
            DriveCard(
                icon = Icons.Rounded.Folder,
                title = "D: Downloads",
                description = "Maps to the Android Downloads folder.",
                path = "/storage/emulated/0/Download",
                action = if (storageAccess) "Open D: drive" else "Grant file access",
                enabled = true,
                onClick = if (storageAccess) onOpenDownloads else onRequestStorageAccess
            )
        }
        item {
            DriveCard(
                icon = Icons.Rounded.Folder,
                title = "E: shared storage",
                description = "Maps to the shared internal storage visible to Android apps.",
                path = "/storage/emulated/0",
                action = if (storageAccess) "Open E: drive" else "Grant file access",
                enabled = true,
                onClick = if (storageAccess) onOpenSharedStorage else onRequestStorageAccess
            )
        }
        item {
            DriveCard(
                icon = Icons.Rounded.FolderOpen,
                title = "Full Wine container",
                description = "Open the complete container directory, including the prefix configuration and Wine drive links.",
                path = "files/container",
                action = "Open container files",
                enabled = containerReady && !wineRunning,
                onClick = onOpenContainer
            )
        }
        if (!containerReady) {
            item {
                Text(
                    "Install Proton and the Bionic root filesystem in Components. The C: drive becomes available after the container is set up.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (wineRunning) {
            item {
                Text(
                    "Stop Wine before editing C: or the full container. This avoids changing files while a game or Wine process is using them.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Text(
                "Z: maps to the Android root filesystem. Android restricts access to protected system locations, so it is intentionally not exposed as an editable Files root.",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun ContainerExplorerScreen(
    canStart: Boolean,
    busy: Boolean,
    running: Boolean,
    runningName: String?,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    PageList {
        item {
            Text(
                "Start Wine directly into its file manager. This launches Explorer as the desktop shell and does not open a game.",
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Wine Explorer", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                    Text(
                        when {
                            running -> "Running: ${runningName ?: "Wine"}"
                            busy -> "The container is busy. Stop the current process before opening Explorer."
                            !canStart -> "Install Proton and the Bionic root filesystem in Components first."
                            else -> "The container will be prepared automatically if this is the first launch."
                        },
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onStart,
                        enabled = canStart && !busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Start container with Explorer")
                    }
                    if (running) {
                        OutlinedButton(
                            onClick = onStop,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("Stop Wine")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveCard(
    icon: ImageVector,
    title: String,
    description: String,
    path: String,
    action: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            }
            Text(description, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
            Text(
                path,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text(action)
            }
        }
    }
}
