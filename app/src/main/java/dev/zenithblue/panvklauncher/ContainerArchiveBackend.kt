package dev.zenithblue.panvklauncher

import java.io.File
import java.io.IOException

/**
 * Archive engine backed by libarchive. The Compose UI and ordinary filesystem operations stay in Kotlin.
 */
object ContainerArchiveBackend {
    init {
        System.loadLibrary("panarchive")
    }

    @JvmStatic
    private external fun nativeCreateArchive(
        outputPath: String,
        sourcePaths: Array<String>,
        format: String,
        compressionLevel: Int
    ): Int

    @JvmStatic
    private external fun nativeExtractArchive(archivePath: String, destinationPath: String): Int

    fun createArchive(
        sources: List<File>,
        output: File,
        format: String,
        compressionLevel: Int = 5
    ): Int {
        require(sources.isNotEmpty()) { "Select at least one file or folder" }
        require(format == "zip" || format == "7zip") { "Unsupported archive format: $format" }
        val destination = output.absoluteFile
        destination.parentFile?.let { parent ->
            if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create archive destination")
        }
        val paths = sources.map { it.absolutePath }.toTypedArray()
        return nativeCreateArchive(destination.absolutePath, paths, format, compressionLevel.coerceIn(0, 9))
    }

    fun extractArchive(archive: File, destination: File): Int {
        require(archive.isFile) { "Archive does not exist: ${archive.name}" }
        if (!destination.isDirectory && !destination.mkdirs()) {
            throw IOException("Cannot create extraction destination")
        }
        return nativeExtractArchive(archive.absolutePath, destination.canonicalPath)
    }
}
