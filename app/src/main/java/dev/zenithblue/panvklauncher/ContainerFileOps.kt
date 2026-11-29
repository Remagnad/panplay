package dev.zenithblue.panvklauncher

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * PanPlay-owned filesystem operations. Archive formats are delegated to ContainerArchiveBackend.
 */
object ContainerFileOps {
    fun isArchive(file: File): Boolean {
        if (!file.isFile) return false
        val name = file.name.lowercase()
        return listOf(
            ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz", ".tbz2", ".txz", ".tzst",
            ".zip", ".jar", ".apk", ".epub", ".7z", ".rar", ".tar",
            ".gz", ".xz", ".cab", ".iso", ".lzh", ".lha",
            ".arj", ".cpio", ".wim", ".xar"
        ).any { name.endsWith(it) }
    }

    fun validName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it.isISOControl() }

    fun transfer(sources: List<File>, destination: File, move: Boolean): Int {
        if (!destination.isDirectory && !destination.mkdirs()) {
            throw IOException("Cannot open destination folder")
        }
        val destinationPath = destination.canonicalFile.toPath()
        var failed = 0
        for (source in sources) {
            try {
                if (!source.exists() && !Files.isSymbolicLink(source.toPath())) {
                    failed++
                    continue
                }
                val sourcePath = source.canonicalFile.toPath()
                if (sourcePath == destinationPath) continue
                if (Files.isDirectory(source.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                    destinationPath.startsWith(sourcePath)) {
                    failed++
                    continue
                }

                val target = unique(destination, source.name)
                if (move) {
                    try {
                        Files.move(source.toPath(), target.toPath())
                    } catch (_: IOException) {
                        try {
                            copyTree(source, target)
                            deleteTree(source)
                        } catch (error: Exception) {
                            deleteTree(target)
                            throw error
                        }
                    }
                } else {
                    try {
                        copyTree(source, target)
                    } catch (error: Exception) {
                        deleteTree(target)
                        throw error
                    }
                }
            } catch (_: Exception) {
                failed++
            }
        }
        return failed
    }

    fun deleteAll(files: List<File>): Int {
        var failed = 0
        for (file in files) {
            try {
                deleteTree(file)
            } catch (_: Exception) {
                failed++
            }
        }
        return failed
    }

    fun rename(source: File, newName: String): File {
        require(validName(newName)) { "Invalid file name" }
        val parent = source.parentFile ?: throw IOException("Missing parent folder")
        val target = File(parent, newName)
        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
            throw IOException("A file with this name already exists")
        }
        Files.move(source.toPath(), target.toPath())
        return target
    }

    fun createFolder(parent: File, name: String): File {
        require(validName(name)) { "Invalid folder name" }
        val target = File(parent, name)
        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
            throw IOException("A folder or file with this name already exists")
        }
        Files.createDirectory(target.toPath())
        return target
    }

    fun createZip(sources: List<File>, output: File): Int =
        ContainerArchiveBackend.createArchive(sources, output, "zip")

    fun create7z(sources: List<File>, output: File): Int =
        ContainerArchiveBackend.createArchive(sources, output, "7zip")

    fun extractArchive(archive: File, destination: File): Int =
        ContainerArchiveBackend.extractArchive(archive, destination)

    private fun copyTree(source: File, target: File) {
        if (Files.isSymbolicLink(source.toPath())) {
            Files.createSymbolicLink(target.toPath(), Files.readSymbolicLink(source.toPath()))
        } else if (Files.isDirectory(source.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(target.toPath())
            val children = source.listFiles() ?: throw IOException("Cannot read folder: ${source.name}")
            children.forEach { child -> copyTree(child, File(target, child.name)) }
            target.setLastModified(source.lastModified())
        } else {
            Files.copy(source.toPath(), target.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
        }
    }

    private fun deleteTree(source: File) {
        if (!Files.exists(source.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(source.toPath(), object : SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(file: java.nio.file.Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: java.nio.file.Path, error: IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun unique(directory: File, name: String): File {
        var target = File(directory, name)
        if (!existsNoFollow(target)) return target
        val dot = name.lastIndexOf('.')
        val split = dot > 0 && !File(directory, name).isDirectory
        val base = if (split) name.substring(0, dot) else name
        val extension = if (split) name.substring(dot) else ""
        var index = 1
        do {
            target = File(directory, "$base ($index)$extension")
            index++
        } while (existsNoFollow(target))
        return target
    }

    private fun existsNoFollow(file: File): Boolean =
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
}
