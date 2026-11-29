package dev.zenithblue.panvklauncher

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

private data class ContainerFileRoot(
    val id: String,
    val label: String,
    val directory: File,
    val requiresStoragePermission: Boolean = false
)

private data class ContainerPaneState(
    val root: ContainerFileRoot,
    val directory: File,
    val selectedPaths: Set<String> = emptySet()
)

private data class FileTransferClipboard(val files: List<File>, val move: Boolean)

@Composable
fun ContainerFileManagerScreen(
    containerName: String,
    containerDir: File,
    storageAccess: Boolean,
    onBack: () -> Unit,
    onRequestStorageAccess: () -> Unit
) {
    val cDrive = remember(containerDir) { File(containerDir, ".wine/drive_c") }
    val roots = remember(containerDir) {
        listOf(
            ContainerFileRoot("c", "C: Windows", cDrive),
            ContainerFileRoot("d", "D: Downloads", File("/storage/emulated/0/Download"), true),
            ContainerFileRoot("e", "E: shared storage", File("/storage/emulated/0"), true),
            ContainerFileRoot("container", "Container files", containerDir)
        )
    }
    val initialRoot = if (cDrive.isDirectory) roots[0] else roots[3]
    var left by remember(containerDir) { mutableStateOf(ContainerPaneState(initialRoot, initialRoot.directory)) }
    var right by remember(containerDir) { mutableStateOf(ContainerPaneState(roots[3], containerDir)) }
    var clipboard by remember { mutableStateOf<FileTransferClipboard?>(null) }
    var leftRefresh by remember { mutableIntStateOf(0) }
    var rightRefresh by remember { mutableIntStateOf(0) }
    var operationBusy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Tap files to select, tap folders to open, and use Copy or Cut + Paste between the two panes.") }
    var inputMode by remember { mutableStateOf<String?>(null) }
    var inputPane by remember { mutableIntStateOf(0) }
    var inputTarget by remember { mutableStateOf<File?>(null) }
    var inputText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Pair<Int, List<File>>?>(null) }
    val scope = rememberCoroutineScope()

    fun refresh(pane: Int? = null) {
        if (pane == null || pane == 0) leftRefresh++
        if (pane == null || pane == 1) rightRefresh++
    }

    fun runOperation(action: String, clearCutClipboardOnSuccess: Boolean = false, work: () -> String) {
        if (operationBusy) return
        operationBusy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try { work() } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    "Failed: ${t.message ?: t.javaClass.simpleName}"
                }
            }
            status = result
            if (clearCutClipboardOnSuccess && result.startsWith("Moved files")) clipboard = null
            operationBusy = false
            refresh()
        }
    }

    fun selected(state: ContainerPaneState): List<File> =
        state.selectedPaths.map(::File).filter { it.exists() || Files.isSymbolicLink(it.toPath()) }

    fun updatePane(index: Int, value: ContainerPaneState) {
        if (index == 0) left = value else right = value
    }

    fun openRoot(index: Int, root: ContainerFileRoot) {
        if (root.requiresStoragePermission && !storageAccess) {
            onRequestStorageAccess()
            status = "Grant All files access, then select this drive again."
            return
        }
        updatePane(index, ContainerPaneState(root, root.directory))
        refresh(index)
    }

    fun setClipboard(index: Int, move: Boolean) {
        val files = selected(if (index == 0) left else right)
        if (files.isEmpty()) return
        clipboard = FileTransferClipboard(files, move)
        status = "${if (move) "Cut" else "Copied"} ${files.size} item(s). Select the destination folder in the other pane and press Paste."
    }

    fun paste(index: Int) {
        val clip = clipboard ?: return
        val destination = (if (index == 0) left else right).directory
        runOperation("Paste", clearCutClipboardOnSuccess = clip.move) {
            val failed = ContainerFileOps.transfer(clip.files, destination, clip.move)
            if (failed == 0) "${if (clip.move) "Moved" else "Copied"} files into ${destination.name.ifBlank { destination.path }}"
            else "Transfer finished with $failed item(s) failed"
        }
    }

    fun startInput(mode: String, index: Int, target: File? = null) {
        inputMode = mode
        inputPane = index
        inputTarget = target
        inputText = if (mode == "rename") target?.name.orEmpty() else ""
    }

    fun extractSelected(index: Int) {
        val files = selected(if (index == 0) left else right).filter(ContainerFileOps::isArchive)
        if (files.isEmpty()) return
        val destination = (if (index == 0) left else right).directory
        runOperation("Extract") {
            var failed = 0
            for (archive in files) {
                val baseName = archiveBaseName(archive.name)
                val target = uniqueDirectory(destination, baseName)
                if (!target.mkdirs()) { failed++; continue }
                failed += ContainerFileOps.extractArchive(archive, target)
            }
            if (failed == 0) "Extracted ${files.size} archive(s)" else "Extraction finished with $failed item(s) skipped or failed"
        }
    }

    fun createZip(index: Int) {
        val state = if (index == 0) left else right
        val files = selected(state)
        if (files.isEmpty()) return
        runOperation("Compress ZIP") {
            val output = uniqueFile(state.directory, "Archive.zip")
            val skipped = ContainerFileOps.createZip(files, output)
            if (skipped == 0) "Created ${output.name}" else "Created ${output.name}; $skipped item(s) skipped"
        }
    }

    fun create7z(index: Int) {
        val state = if (index == 0) left else right
        val files = selected(state)
        if (files.isEmpty()) return
        runOperation("Compress 7z") {
            val output = uniqueFile(state.directory, "Archive.7z")
            val skipped = ContainerFileOps.create7z(files, output)
            if (skipped == 0) "Created ${output.name}" else "Created ${output.name}; $skipped item(s) skipped"
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ Containers") }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(containerName, style = MaterialTheme.typography.titleMedium)
                Text("File manager · two panes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (!storageAccess) {
            Text(
                "C: and container files are available now. Grant All files access to browse D: Downloads and E: shared storage.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
        if (operationBusy) {
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Text(
            status,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        )
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ContainerFilePane(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                pane = left,
                paneIndex = 0,
                roots = roots,
                storageAccess = storageAccess,
                refreshKey = leftRefresh,
                busy = operationBusy,
                clipboardAvailable = clipboard != null,
                onRoot = { openRoot(0, it) },
                onPane = { left = it },
                onCopy = { setClipboard(0, false) },
                onCut = { setClipboard(0, true) },
                onPaste = { paste(0) },
                onNewFolder = { startInput("folder", 0) },
                onRename = { selected(left).singleOrNull()?.let { startInput("rename", 0, it) } },
                onDelete = { val files = selected(left); if (files.isNotEmpty()) deleteTarget = 0 to files },
                onExtract = { extractSelected(0) },
                onZip = { createZip(0) },
                on7z = { create7z(0) }
            )
            ContainerFilePane(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                pane = right,
                paneIndex = 1,
                roots = roots,
                storageAccess = storageAccess,
                refreshKey = rightRefresh,
                busy = operationBusy,
                clipboardAvailable = clipboard != null,
                onRoot = { openRoot(1, it) },
                onPane = { right = it },
                onCopy = { setClipboard(1, false) },
                onCut = { setClipboard(1, true) },
                onPaste = { paste(1) },
                onNewFolder = { startInput("folder", 1) },
                onRename = { selected(right).singleOrNull()?.let { startInput("rename", 1, it) } },
                onDelete = { val files = selected(right); if (files.isNotEmpty()) deleteTarget = 1 to files },
                onExtract = { extractSelected(1) },
                onZip = { createZip(1) },
                on7z = { create7z(1) }
            )
        }
    }

    if (inputMode != null) {
        val mode = inputMode!!
        AlertDialog(
            onDismissRequest = { inputMode = null; inputTarget = null },
            title = { Text(if (mode == "folder") "New folder" else "Rename item") },
            text = {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    label = { Text("Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = inputText.isNotBlank() && !operationBusy,
                    onClick = {
                        val name = inputText
                        val target = inputTarget
                        val pane = inputPane
                        inputMode = null
                        inputTarget = null
                        runOperation(if (mode == "folder") "Create folder" else "Rename") {
                            if (mode == "folder") {
                                val parent = if (pane == 0) left.directory else right.directory
                                "Created ${ContainerFileOps.createFolder(parent, name).name}"
                            } else {
                                "Renamed to ${ContainerFileOps.rename(target ?: throw IllegalStateException("No file selected"), name).name}"
                            }
                        }
                    }
                ) { Text(if (mode == "folder") "Create" else "Save") }
            },
            dismissButton = {
                TextButton(onClick = { inputMode = null; inputTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { (pane, files) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${files.size} item(s)?") },
            text = { Text("Selected files and folders will be permanently deleted.") },
            confirmButton = {
                TextButton(
                    enabled = !operationBusy,
                    onClick = {
                        deleteTarget = null
                        runOperation("Delete") {
                            val failed = ContainerFileOps.deleteAll(files)
                            if (failed == 0) "Deleted ${files.size} item(s)" else "$failed item(s) could not be deleted"
                        }
                        if (pane == 0) left = left.copy(selectedPaths = emptySet())
                        else right = right.copy(selectedPaths = emptySet())
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContainerFilePane(
    modifier: Modifier,
    pane: ContainerPaneState,
    paneIndex: Int,
    roots: List<ContainerFileRoot>,
    storageAccess: Boolean,
    refreshKey: Int,
    busy: Boolean,
    clipboardAvailable: Boolean,
    onRoot: (ContainerFileRoot) -> Unit,
    onPane: (ContainerPaneState) -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onPaste: () -> Unit,
    onNewFolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExtract: () -> Unit,
    onZip: () -> Unit,
    on7z: () -> Unit
) {
    var rootMenu by remember { mutableStateOf(false) }
    var children by remember { mutableStateOf<List<File>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(pane.directory.absolutePath, refreshKey) {
        loading = true
        children = withContext(Dispatchers.IO) {
            if (!pane.directory.isDirectory) emptyList()
            else pane.directory.listFiles()?.sortedWith(
                compareBy<File>({ if (it.isDirectory && !Files.isSymbolicLink(it.toPath())) 0 else 1 }, { it.name.lowercase() })
            ) ?: emptyList()
        }
        loading = false
    }

    val selectedCount = pane.selectedPaths.size
    val selectedFiles = pane.selectedPaths.map(::File)
    val hasArchive = selectedFiles.any(ContainerFileOps::isArchive)
    val canGoUp = runCatching { pane.directory.canonicalPath != pane.root.directory.canonicalPath }.getOrDefault(false)

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pane ${paneIndex + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { rootMenu = true }) { Text(pane.root.label) }
                DropdownMenu(expanded = rootMenu, onDismissRequest = { rootMenu = false }) {
                    roots.forEach { root ->
                        DropdownMenuItem(
                            text = { Text(if (root.requiresStoragePermission && !storageAccess) "${root.label} · grant access" else root.label) },
                            onClick = { rootMenu = false; onRoot(root) }
                        )
                    }
                }
            }
            Text(
                pane.directory.absolutePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = {
                    if (canGoUp) {
                        val parent = pane.directory.parentFile
                        if (parent != null && isInsideRoot(pane.root.directory, parent)) {
                            onPane(pane.copy(directory = parent, selectedPaths = emptySet()))
                        }
                    }
                }, enabled = canGoUp && !busy) { Text("Up") }
                TextButton(onClick = onCopy, enabled = selectedCount > 0 && !busy) { Text("Copy") }
                TextButton(onClick = onCut, enabled = selectedCount > 0 && !busy) { Text("Cut") }
                TextButton(onClick = onPaste, enabled = clipboardAvailable && !busy) { Text("Paste") }
                TextButton(onClick = onNewFolder, enabled = !busy) { Text("New folder") }
                TextButton(onClick = onRename, enabled = selectedCount == 1 && !busy) { Text("Rename") }
                TextButton(onClick = onDelete, enabled = selectedCount > 0 && !busy) { Text("Delete") }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(onClick = onExtract, enabled = hasArchive && !busy) { Text("Extract") }
                TextButton(onClick = onZip, enabled = selectedCount > 0 && !busy) { Text("Create ZIP") }
                TextButton(onClick = on7z, enabled = selectedCount > 0 && !busy) { Text("Create 7z") }
                if (selectedCount > 0) {
                    Text("Selected: $selectedCount", modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp), style = MaterialTheme.typography.labelSmall)
                }
            }
            androidx.compose.material3.HorizontalDivider()
            when {
                loading -> androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                !pane.directory.isDirectory -> Text(
                    "This folder is not available yet. Start a game or initialize Wine to create the C: drive.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
                children.isEmpty() -> Text(
                    "This folder is empty.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
                else -> LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(children, key = { it.absolutePath }) { file ->
                        val link = Files.isSymbolicLink(file.toPath())
                        val directory = file.isDirectory && !link
                        val selected = pane.selectedPaths.contains(file.absolutePath)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                                .combinedClickable(
                                    enabled = !busy,
                                    onClick = {
                                        if (directory && isInsideRoot(pane.root.directory, file)) {
                                            onPane(pane.copy(directory = file, selectedPaths = emptySet()))
                                        } else {
                                            val set = pane.selectedPaths.toMutableSet()
                                            if (!set.add(file.absolutePath)) set.remove(file.absolutePath)
                                            onPane(pane.copy(selectedPaths = set))
                                        }
                                    },
                                    onLongClick = {
                                        val set = pane.selectedPaths.toMutableSet()
                                        if (!set.add(file.absolutePath)) set.remove(file.absolutePath)
                                        onPane(pane.copy(selectedPaths = set))
                                    }
                                )
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (directory) "📁" else if (link) "↗" else "📄", modifier = Modifier.width(28.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (directory) "Folder" else formatFileSize(file.length()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun isInsideRoot(root: File, candidate: File): Boolean = try {
    val base = root.canonicalPath
    val path = candidate.canonicalPath
    path == base || path.startsWith(base + File.separator)
} catch (_: Exception) {
    false
}

private fun archiveBaseName(name: String): String {
    val lower = name.lowercase()
    val suffixes = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".txz", ".tzst", ".zip", ".7z", ".tar", ".gz", ".bz2", ".xz", ".zst")
    val suffix = suffixes.firstOrNull { lower.endsWith(it) }
    return (if (suffix != null) name.dropLast(suffix.length) else name.substringBeforeLast('.', name))
        .ifBlank { "Extracted" }
}

private fun uniqueDirectory(parent: File, name: String): File {
    var target = File(parent, name)
    var index = 1
    while (target.exists() || Files.isSymbolicLink(target.toPath())) {
        target = File(parent, "$name ($index)")
        index++
    }
    return target
}

private fun uniqueFile(parent: File, name: String): File {
    var target = File(parent, name)
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""
    var index = 1
    while (target.exists() || Files.isSymbolicLink(target.toPath())) {
        target = File(parent, "$base ($index)$extension")
        index++
    }
    return target
}

private fun formatFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024L * 1024L -> "${bytes / (1024 * 1024)} MB"
    else -> "%.2f GB".format(bytes.toDouble() / (1024.0 * 1024.0 * 1024.0))
}
