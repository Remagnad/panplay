package dev.zenithblue.panvklauncher

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Local filesystem and archive operations used by the in-app container browser.
 * Adapted from the MIT-licensed pFiles FileOps/ZipOps/TarOps implementation.
 * Operations are blocking and must be dispatched off the UI thread.
 */
object ContainerFileOps {
    private const val MAX_DEPTH = 64
    private const val BUFFER_SIZE = 64 * 1024

    fun isArchive(file: File): Boolean {
        if (!file.isFile) return false
        val name = file.name.lowercase()
        return listOf(
            ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".txz", ".tzst",
            ".zip", ".jar", ".apk", ".epub", ".7z", ".tar", ".gz", ".bz2", ".xz", ".zst"
        ).any { name.endsWith(it) }
    }

    fun validName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.isISOControl() }

    fun transfer(sources: List<File>, destination: File, move: Boolean): Int {
        if (!destination.isDirectory && !destination.mkdirs()) throw IOException("Cannot open destination folder")
        val destinationPath = destination.canonicalPath
        var failed = 0
        for (source in sources) {
            if (!source.exists() && !Files.isSymbolicLink(source.toPath())) {
                failed++
                continue
            }
            val sourcePath = source.canonicalPath
            if (move && source.parentFile?.canonicalPath == destinationPath) continue
            if (source.isDirectory && !Files.isSymbolicLink(source.toPath()) &&
                destinationPath.startsWith(sourcePath + File.separator)) {
                failed++
                continue
            }
            val target = unique(destination, source.name)
            try {
                val moved = move && source.renameTo(target)
                if (!moved) {
                    copyTree(source, target, 0)
                    if (move && !deleteTree(source)) failed++
                }
            } catch (_: Exception) {
                failed++
                deleteTree(target)
            }
        }
        return failed
    }

    fun deleteAll(files: List<File>): Int {
        var failed = 0
        files.forEach { if (!deleteTree(it)) failed++ }
        return failed
    }

    fun rename(source: File, newName: String): File {
        require(validName(newName)) { "Invalid file name" }
        val target = File(source.parentFile ?: throw IOException("Missing parent folder"), newName)
        if (target.exists() || Files.isSymbolicLink(target.toPath())) throw IOException("A file with this name already exists")
        if (!source.renameTo(target)) throw IOException("Could not rename ${source.name}")
        return target
    }

    fun createFolder(parent: File, name: String): File {
        require(validName(name)) { "Invalid folder name" }
        val target = File(parent, name)
        if (target.exists() || Files.isSymbolicLink(target.toPath())) throw IOException("A folder or file with this name already exists")
        if (!target.mkdir()) throw IOException("Could not create folder")
        return target
    }

    fun createZip(sources: List<File>, output: File): Int {
        val outputPath = output.canonicalPath
        val visited = HashSet<String>()
        var skipped = 0
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { zip ->
                fun add(file: File, entryName: String, depth: Int) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("Operation cancelled")
                    if (file.canonicalPath == outputPath || Files.isSymbolicLink(file.toPath())) return
                    if (depth > MAX_DEPTH) { skipped++; return }
                    if (file.isDirectory) {
                        val canonical = file.canonicalPath
                        if (!visited.add(canonical)) { skipped++; return }
                        val dirName = entryName.trimEnd('/') + "/"
                        zip.putNextEntry(ZipEntry(dirName))
                        zip.closeEntry()
                        val children = file.listFiles()
                        if (children == null) { skipped++; return }
                        children.sortedBy { it.name.lowercase() }.forEach { add(it, "$dirName${it.name}", depth + 1) }
                    } else {
                        zip.putNextEntry(ZipEntry(entryName))
                        file.inputStream().buffered(BUFFER_SIZE).use { input -> input.copyTo(zip, BUFFER_SIZE) }
                        zip.closeEntry()
                    }
                }
                sources.forEach { add(it, it.name, 0) }
            }
        } catch (t: Throwable) {
            output.delete()
            throw t
        }
        return skipped
    }

    fun extractArchive(archive: File, destination: File, onEntry: (String) -> Unit = {}): Int {
        if (!destination.isDirectory && !destination.mkdirs()) throw IOException("Cannot create extraction folder")
        val name = archive.name.lowercase()
        return when {
            name.endsWith(".zip") || name.endsWith(".jar") || name.endsWith(".apk") || name.endsWith(".epub") ->
                extractZip(archive, destination, onEntry)
            name.endsWith(".7z") -> extractSevenZip(archive, destination, onEntry)
            name.endsWith(".tar") || name.endsWith(".tar.gz") || name.endsWith(".tgz") ||
                name.endsWith(".tar.bz2") || name.endsWith(".tbz2") ||
                name.endsWith(".tar.xz") || name.endsWith(".txz") ||
                name.endsWith(".tar.zst") || name.endsWith(".tzst") ->
                extractTar(archive, destination, onEntry)
            name.endsWith(".gz") || name.endsWith(".bz2") || name.endsWith(".xz") || name.endsWith(".zst") ->
                extractSingle(archive, destination, onEntry)
            else -> throw IOException("Unsupported archive format: ${archive.name}")
        }
    }

    private fun extractZip(archive: File, destination: File, onEntry: (String) -> Unit): Int {
        var failed = 0
        val base = destination.canonicalFile
        ZipFile(archive).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                checkCancelled()
                val entry = entries.nextElement()
                val target = safeTarget(base, entry.name)
                if (target == null) { failed++; continue }
                try {
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create directory")
                    } else {
                        target.parentFile?.mkdirs()
                        zip.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(target)).use { output ->
                                input.copyTo(output, BUFFER_SIZE)
                            }
                        }
                    }
                    if (entry.time > 0L) target.setLastModified(entry.time)
                    onEntry(entry.name)
                } catch (_: Exception) {
                    target.delete()
                    failed++
                }
            }
        }
        return failed
    }

    private fun extractTar(archive: File, destination: File, onEntry: (String) -> Unit): Int {
        var failed = 0
        TarArchiveInputStream(openTarStream(archive)).use { tar ->
            while (true) {
                checkCancelled()
                val entry = tar.nextTarEntry ?: break
                val target = safeTarget(destination.canonicalFile, entry.name)
                if (target == null || entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice ||
                    entry.isBlockDevice || entry.isFIFO) {
                    if (target == null) failed++
                    continue
                }
                try {
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create directory")
                    } else if (entry.isFile) {
                        target.parentFile?.mkdirs()
                        BufferedOutputStream(FileOutputStream(target)).use { output ->
                            tar.copyTo(output, BUFFER_SIZE)
                        }
                    } else {
                        continue
                    }
                    if (entry.modTime.time > 0L) target.setLastModified(entry.modTime.time)
                    onEntry(entry.name)
                } catch (_: Exception) {
                    target.delete()
                    failed++
                }
            }
        }
        return failed
    }

    private fun extractSevenZip(archive: File, destination: File, onEntry: (String) -> Unit): Int {
        var failed = 0
        SevenZFile.builder().setFile(archive).setMaxMemoryLimitKiB(256 * 1024).get().use { seven ->
            while (true) {
                checkCancelled()
                // 7z entry contents are available only after advancing the reader to that entry.
                val entry = seven.nextEntry ?: break
                val target = safeTarget(destination.canonicalFile, entry.name ?: continue)
                if (target == null) { failed++; continue }
                try {
                    if (entry.isDirectory) {
                        if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create directory")
                    } else {
                        target.parentFile?.mkdirs()
                        seven.getInputStream(entry).use { input ->
                            BufferedOutputStream(FileOutputStream(target)).use { output ->
                                input.copyTo(output, BUFFER_SIZE)
                            }
                        }
                    }
                    if (entry.hasLastModifiedDate()) target.setLastModified(entry.lastModifiedDate.time)
                    onEntry(entry.name)
                } catch (_: Exception) {
                    target.delete()
                    failed++
                }
            }
        }
        return failed
    }

    private fun extractSingle(archive: File, destination: File, onEntry: (String) -> Unit): Int {
        val suffix = when {
            archive.name.endsWith(".bz2", true) -> ".bz2"
            archive.name.endsWith(".xz", true) -> ".xz"
            archive.name.endsWith(".zst", true) -> ".zst"
            else -> ".gz"
        }
        val outputName = archive.name.dropLast(suffix.length).ifBlank { "extracted" }
        val target = safeTarget(destination.canonicalFile, outputName)
            ?: throw IOException("Invalid output file name")
        when (suffix) {
            ".bz2" -> BZip2CompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { input.copyTo(it, BUFFER_SIZE) }
            }
            ".xz" -> XZCompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { input.copyTo(it, BUFFER_SIZE) }
            }
            ".zst" -> ZstdCompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { input.copyTo(it, BUFFER_SIZE) }
            }
            else -> GzipCompressorInputStream(BufferedInputStream(FileInputStream(archive))).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { input.copyTo(it, BUFFER_SIZE) }
            }
        }
        onEntry(target.name)
        return 0
    }

    private fun openTarStream(archive: File): java.io.InputStream {
        val input = BufferedInputStream(FileInputStream(archive))
        return when {
            archive.name.endsWith(".tar.gz", true) || archive.name.endsWith(".tgz", true) ->
                GzipCompressorInputStream(input)
            archive.name.endsWith(".tar.bz2", true) || archive.name.endsWith(".tbz2", true) ->
                BZip2CompressorInputStream(input)
            archive.name.endsWith(".tar.xz", true) || archive.name.endsWith(".txz", true) ->
                XZCompressorInputStream(input)
            archive.name.endsWith(".tar.zst", true) || archive.name.endsWith(".tzst", true) ->
                ZstdCompressorInputStream(input)
            else -> input
        }
    }

    private fun safeTarget(root: File, relativeName: String): File? {
        val normalized = relativeName.replace('\\', '/').trimEnd('/')
        if (normalized.isEmpty() || normalized.startsWith('/') || normalized.contains(':') ||
            normalized.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        val target = File(root, normalized).canonicalFile
        val rootPath = root.canonicalPath
        return target.takeIf { it.path == rootPath || it.path.startsWith(rootPath + File.separator) }
    }

    private fun copyTree(source: File, target: File, depth: Int) {
        checkCancelled()
        if (depth > MAX_DEPTH) throw IOException("Folder nesting is too deep")
        if (Files.isSymbolicLink(source.toPath())) {
            target.parentFile?.mkdirs()
            Files.createSymbolicLink(target.toPath(), Files.readSymbolicLink(source.toPath()))
        } else if (source.isDirectory) {
            if (!target.isDirectory && !target.mkdirs()) throw IOException("Cannot create ${target.name}")
            val children = source.listFiles() ?: throw IOException("Cannot read ${source.name}")
            children.forEach { child -> copyTree(child, File(target, child.name), depth + 1) }
        } else {
            target.parentFile?.mkdirs()
            source.inputStream().buffered(BUFFER_SIZE).use { input ->
                BufferedOutputStream(FileOutputStream(target)).use { output -> input.copyTo(output, BUFFER_SIZE) }
            }
            target.setLastModified(source.lastModified())
            if (source.canExecute()) target.setExecutable(true, false)
        }
    }

    private fun deleteTree(file: File): Boolean {
        return try {
            if (Files.isSymbolicLink(file.toPath())) Files.deleteIfExists(file.toPath())
            else if (file.isDirectory) {
                val children = file.listFiles()
                children != null && children.all(::deleteTree) && file.delete()
            } else file.delete() || !file.exists()
        } catch (_: Exception) {
            false
        }
    }

    private fun unique(directory: File, name: String): File {
        var target = File(directory, name)
        if (!existsNoFollow(target)) return target
        val dot = name.lastIndexOf('.')
        val split = dot > 0 && !File(directory, name).isDirectory
        val base = if (split) name.substring(0, dot) else name
        val ext = if (split) name.substring(dot) else ""
        var index = 1
        do {
            target = File(directory, "$base ($index)$ext")
            index++
        } while (existsNoFollow(target))
        return target
    }

    private fun existsNoFollow(file: File): Boolean =
        file.exists() || Files.isSymbolicLink(file.toPath())

    private fun checkCancelled() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Operation cancelled")
    }
}
