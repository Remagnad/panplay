// SPDX-License-Identifier: MIT
package dev.zenithblue.panvklauncher

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One Wine prefix per Proton. The original prefix owns drive_c/users with the saves;
 * every other prefix only links to that folder. No Android imports: unit-tested on the JVM.
 */
object ProtonPrefix {
    const val USERS_FROM = "users-from-"
    private val NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")

    private fun original(filesDir: File) = File(filesDir, "container")

    /** Backwards-compatible layout used by the JVM tests and older callers. */
    fun folder(filesDir: File, use: String, originalUse: String): File =
        folder(original(filesDir), File(filesDir, "containers"), use, originalUse)

    /** Folder for Proton [use] inside a named profile. [originalUse] belongs to [original]. */
    fun folder(original: File, extraRoot: File, use: String, originalUse: String): File {
        if (use == originalUse) return original
        require(NAME.matches(use)) { "bad Proton version '$use'" }
        return File(extraRoot, use)
    }

    /** Backwards-compatible wrapper for a prefix rooted at filesDir/container. */
    fun linkUsers(filesDir: File, folder: File) = linkUsersIn(original(filesDir), folder)

    /** Links drive_c/users of [folder] to the named profile's original prefix. */
    fun linkUsersIn(original: File, folder: File) {
        val owner = users(original)
        val link = users(folder)
        if (link == owner) return
        if (!owner.isDirectory) throw UserMessage(R.string.prefix_no_saves_folder)
        val path = link.toPath()
        if (Files.isSymbolicLink(path)) {
            if (link.canonicalPath == owner.canonicalPath) return
            Files.delete(path) // only the link itself
        } else if (link.exists()) throw UserMessage(R.string.prefix_own_users)
        link.parentFile!!.mkdirs()
        // Relative, so that it still fits when Android moves the app data to another path.
        Files.createSymbolicLink(path, path.parent.relativize(owner.toPath()))
    }

    /** The users folder that [folder] has in place of the link, or null. It can hold saves. */
    fun ownUsers(folder: File): File? = users(folder).takeIf { it.isDirectory && !Files.isSymbolicLink(it.toPath()) }

    /** Backwards-compatible wrapper for a prefix rooted at filesDir/container. */
    fun moveOwnUsers(filesDir: File, folder: File): File? = moveOwnUsersFrom(original(filesDir), folder)

    /** Moves a private users folder into the named profile's original prefix. */
    fun moveOwnUsersFrom(original: File, folder: File): File? {
        val own = ownUsers(folder)
        if (own == null || folder == original) return null
        if (!original.isDirectory) throw UserMessage(R.string.prefix_no_folder)
        val to = generateSequence(1) { it + 1 }
            .map { File(original, USERS_FROM + folder.name + if (it == 1) "" else "-$it") }.first { !it.exists() }
        Files.move(own.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return to
    }

    /** Backwards-compatible wrapper for a prefix rooted at filesDir/containers. */
    fun delete(filesDir: File, folder: File) = deleteFrom(File(filesDir, "containers"), folder)

    /** Deletes an extra prefix under [extraRoot] without following links or removing independent saves. */
    fun deleteFrom(extraRoot: File, folder: File) {
        require(folder.parentFile == extraRoot && NAME.matches(folder.name)) { "not an extra prefix: ${folder.path}" }
        val users = users(folder)
        if (users.exists() && !Files.isSymbolicLink(users.toPath())) throw UserMessage(R.string.prefix_not_deleted)
        ContentManager.deleteTree(folder)
    }

    private fun users(folder: File) = File(folder, ".wine/drive_c/users")
}
