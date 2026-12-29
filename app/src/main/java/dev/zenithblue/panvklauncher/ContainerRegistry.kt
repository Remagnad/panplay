package dev.zenithblue.panvklauncher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

data class ContainerProfile(val id: String, val name: String)

object ContainerRegistry {
    private const val PREFS = "container-registry"
    private const val KEY_PROFILES = "profiles"
    private const val KEY_ACTIVE = "active"
    private const val KEY_MIGRATED = "legacy-migrated"
    private const val DEFAULT_ID = "default"
    private val lock = Any()
    // Per-thread scope used while a game launches in its assigned prefix. It never changes the user's global selection.
    private val scopedActiveId = ThreadLocal<String?>()

    fun ensure(context: Context) = synchronized(lock) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = File(context.filesDir, "wine-profiles")
        val previousRoot = File(context.filesDir, "containers")
        val currentPrefix = File(context.filesDir, "container")
        if (!root.isDirectory && !root.mkdirs()) {
            throw IOException("Cannot create Wine profiles directory: ${root.absolutePath}")
        }

        var profiles = readProfiles(prefs.getString(KEY_PROFILES, null))
        if (!prefs.getBoolean(KEY_MIGRATED, false)) {
            val defaultDir = File(root, DEFAULT_ID)
            if (currentPrefix.exists() && !defaultDir.exists()) {
                moveDirectory(currentPrefix, defaultDir)
            } else if (!defaultDir.exists() && !defaultDir.mkdirs()) {
                throw IOException("Could not create default container directory")
            }
            if (profiles.none { it.id == DEFAULT_ID }) {
                profiles = profiles + ContainerProfile(DEFAULT_ID, DEFAULT_ID)
            }
            prefs.edit()
                .putString(KEY_PROFILES, encode(profiles))
                .putBoolean(KEY_MIGRATED, true)
                .apply()
        } else if (profiles.isEmpty()) {
            // A missing/corrupted registry must not hide profile directories that can still be recovered below.
            profiles = listOf(ContainerProfile(DEFAULT_ID, DEFAULT_ID))
            prefs.edit().putString(KEY_PROFILES, encode(profiles)).apply()
        }

        // PanPlay used files/containers/<profile-id> before 1.4.1. The upstream
        // Proton-prefix manager also uses files/containers, so move known profile
        // IDs first and then classify the remaining folders by their metadata.
        val recovered = profiles.toMutableList()
        for (profile in profiles.toList()) {
            val oldDir = File(previousRoot, profile.id)
            val newDir = File(root, profile.id)
            if (oldDir.isDirectory && oldDir.listFiles().orEmpty().isNotEmpty()) {
                when {
                    !newDir.exists() || newDir.listFiles().orEmpty().isEmpty() -> {
                        if (newDir.exists() && !deleteTree(newDir)) {
                            throw IOException("Could not replace empty profile directory: ${newDir.absolutePath}")
                        }
                        moveDirectory(oldDir, newDir)
                    }
                    else -> {
                        val id = uniqueId(recovered, "recovered-${profile.id}")
                        val target = File(root, id)
                        moveDirectory(oldDir, target)
                        recovered += ContainerProfile(id, "${profile.name} (recovered)")
                    }
                }
            }
        }

        // Any remaining folder with use_Proton metadata is an upstream per-Proton
        // prefix. Keep it under the default profile; other Wine prefixes become
        // user-visible profiles instead of being mistaken for Proton versions.
        val defaultDir = File(root, DEFAULT_ID)
        if (!defaultDir.exists() && !defaultDir.mkdirs()) {
            throw IOException("Could not create default container directory")
        }
        for (oldDir in previousRoot.listFiles().orEmpty().filter { it.isDirectory }) {
            val metadata = runCatching { JSONObject(File(oldDir, "container.json").readText()) }.getOrNull()
            if (metadata?.has("use_Proton") == true) {
                val destinationRoot = File(defaultDir, "containers")
                if (!destinationRoot.exists() && !destinationRoot.mkdirs()) {
                    throw IOException("Could not create Proton prefix directory")
                }
                val destination = File(destinationRoot, oldDir.name)
                if (!destination.exists()) {
                    moveDirectory(oldDir, destination)
                } else {
                    // A partially completed migration may leave both copies. Preserve the older one as a
                    // separately visible profile instead of silently abandoning it or overwriting the newer prefix.
                    val id = uniqueId(recovered, "recovered-proton-${oldDir.name}")
                    moveDirectory(oldDir, File(root, id))
                    recovered += ContainerProfile(id, "Recovered Proton ${oldDir.name}")
                }
            } else if (isPrefixDirectory(oldDir)) {
                val preferred = oldDir.name.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,64}")) } ?: "recovered"
                val id = uniqueId(recovered, preferred)
                val target = File(root, id)
                moveDirectory(oldDir, target)
                recovered += ContainerProfile(id, oldDir.name)
            }
        }

        // If an older build had already moved files/container into wine-profiles/default,
        // retain that profile. A second files/container can be a newer prefix created by
        // 1.4.1; expose it as a separate recovered profile instead of overwriting either.
        var legacyAsideProfileId = DEFAULT_ID
        if (currentPrefix.isDirectory && currentPrefix.listFiles().orEmpty().isNotEmpty()) {
            val legacyDefault = File(root, DEFAULT_ID)
            if (!isPrefixDirectory(legacyDefault) && legacyDefault.listFiles().orEmpty().isEmpty()) {
                if (!deleteTree(legacyDefault)) throw IOException("Could not replace empty default profile")
                moveDirectory(currentPrefix, legacyDefault)
            } else {
                val id = uniqueId(recovered, "recovered-current")
                val target = File(root, id)
                moveDirectory(currentPrefix, target)
                recovered += ContainerProfile(id, "Recovered current prefix")
                legacyAsideProfileId = id
            }
        }

        // Before named profiles existed, interrupted setup/repair backups lived beside filesDir/container.
        // Move them with the prefix; otherwise the current profile would look ready and silently ignore
        // the only recoverable Windows files/saves from the interrupted operation.
        val legacyAsidePattern = Regex("container\\.old-\\d+")
        val oldAsides = context.filesDir.listFiles().orEmpty()
            .filter { it.isDirectory && legacyAsidePattern.matches(it.name) }
            .sortedBy { it.name.substringAfterLast("old-").toIntOrNull() ?: Int.MAX_VALUE }
        var nextAside = folders(root, "$legacyAsideProfileId.old-").lastOrNull()
            ?.name?.substringAfterLast("old-")?.toIntOrNull() ?: 0
        for (old in oldAsides) {
            val requested = old.name.substringAfterLast("old-").toIntOrNull() ?: continue
            var number = requested
            var target = File(root, "$legacyAsideProfileId.old-$number")
            while (target.exists()) {
                number = maxOf(number + 1, nextAside + 1)
                target = File(root, "$legacyAsideProfileId.old-$number")
            }
            moveDirectory(old, target)
            nextAside = maxOf(nextAside, number)
        }

        // Recover profile folders if preferences were lost. Backup folders (profile.old-N) are
        // intentionally excluded: ContainerRescue owns those and exposes them in its recovery list.
        val knownIds = recovered.map { it.id }.toMutableSet()
        val asideDirectory = Regex("[A-Za-z0-9_-]{1,64}\\.old-\\d+")
        for (orphan in root.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }) {
            if (orphan.name in knownIds || asideDirectory.matches(orphan.name) || !isPrefixDirectory(orphan)) continue
            val id = orphan.name.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
                ?.takeIf { it !in knownIds } ?: uniqueId(recovered, "recovered-profile")
            if (id != orphan.name) moveDirectory(orphan, File(root, id))
            recovered += ContainerProfile(id, "Recovered ${orphan.name}")
            knownIds += id
        }

        profiles = recovered.distinctBy { it.id }
        profiles.forEach { profile ->
            val dir = File(root, profile.id)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Could not create container directory: ${dir.absolutePath}")
            }
        }
        if (profiles.none { it.id == DEFAULT_ID }) {
            profiles = listOf(ContainerProfile(DEFAULT_ID, DEFAULT_ID)) + profiles
            val dir = File(root, DEFAULT_ID)
            if (!dir.exists() && !dir.mkdirs()) throw IOException("Could not create default container directory")
        }
        if (profiles != readProfiles(prefs.getString(KEY_PROFILES, null))) {
            prefs.edit().putString(KEY_PROFILES, encode(profiles)).apply()
        }

        val active = prefs.getString(KEY_ACTIVE, null)
        if (active == null || profiles.none { it.id == active }) {
            prefs.edit().putString(KEY_ACTIVE, profiles.first().id).apply()
        } else if (active == DEFAULT_ID && !ContainerCheck.isReady(File(root, DEFAULT_ID)) &&
            profiles.firstOrNull { it.id.startsWith("recovered") }?.let { ContainerCheck.isReady(File(root, it.id)) } == true) {
            val recoveredReady = profiles.first { it.id.startsWith("recovered") && ContainerCheck.isReady(File(root, it.id)) }
            prefs.edit().putString(KEY_ACTIVE, recoveredReady.id).apply()
        }
    }

    fun list(context: Context): List<ContainerProfile> {
        ensure(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return readProfiles(prefs.getString(KEY_PROFILES, null))
            .map { profile ->
                if (profile.id == DEFAULT_ID && isDefaultLabel(context, profile)) {
                    profile.copy(name = localized(context, R.string.container_default))
                } else profile
            }
            .sortedWith(compareBy<ContainerProfile>({ it.id != DEFAULT_ID }, { it.name.lowercase() }))
    }

    fun activeId(context: Context): String {
        ensure(context)
        scopedActiveId.get()?.let { scoped ->
            require(list(context).any { it.id == scoped }) { "Unknown scoped container: $scoped" }
            return scoped
        }
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, null) ?: list(context).first().id
    }

    fun activeDir(context: Context): File = directory(context, activeId(context))

    /**
     * Run a synchronous operation against one container without changing the globally selected profile.
     * ContainerManager's process/setup methods are synchronous on their worker thread, so this scope also
     * keeps every activeDir() lookup consistent throughout a complete game launch.
     */
    fun <T> withContainer(context: Context, id: String?, action: () -> T): T {
        val selected = id?.takeIf { it.isNotBlank() } ?: activeId(context)
        require(list(context).any { it.id == selected }) { "Unknown container: $selected" }
        val previous = scopedActiveId.get()
        scopedActiveId.set(selected)
        return try {
            action()
        } finally {
            if (previous == null) scopedActiveId.remove() else scopedActiveId.set(previous)
        }
    }

    fun directory(context: Context, id: String): File {
        ensure(context)
        require(id.matches(Regex("[a-zA-Z0-9_-]{1,64}"))) { "Invalid container ID" }
        val known = list(context).any { it.id == id }
        require(known) { "Unknown container: $id" }
        return File(File(context.filesDir, "wine-profiles"), id)
    }

    fun select(context: Context, id: String) {
        val profiles = list(context)
        require(profiles.any { it.id == id }) { "Unknown container: $id" }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ACTIVE, id).apply()
    }

    fun create(context: Context, name: String): ContainerProfile {
        ensure(context)
        val clean = validateName(name)
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val profiles = readProfiles(prefs.getString(KEY_PROFILES, null))
            val visibleProfiles = profiles.map { profile ->
                if (profile.id == DEFAULT_ID && isDefaultLabel(context, profile)) {
                    profile.copy(name = localized(context, R.string.container_default))
                } else profile
            }
            require(visibleProfiles.none { it.name.equals(clean, ignoreCase = true) }) {
                "A container with this name already exists"
            }
            val profile = ContainerProfile(UUID.randomUUID().toString().replace("-", ""), clean)
            val dir = File(File(context.filesDir, "wine-profiles"), profile.id)
            if (!dir.mkdirs()) throw IOException("Could not create container directory")
            saveProfiles(prefs, profiles + profile)
            return profile
        }
    }

    fun rename(context: Context, id: String, name: String) {
        ensure(context)
        val clean = validateName(name)
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val profiles = readProfiles(prefs.getString(KEY_PROFILES, null))
            require(profiles.any { it.id == id }) { "Unknown container" }
            require(profiles.none { it.id != id && it.name.equals(clean, ignoreCase = true) }) {
                "A container with this name already exists"
            }
            saveProfiles(prefs, profiles.map { if (it.id == id) it.copy(name = clean) else it })
        }
    }

    fun delete(context: Context, id: String): String {
        ensure(context)
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val profiles = readProfiles(prefs.getString(KEY_PROFILES, null))
            val target = profiles.firstOrNull { it.id == id } ?: return localized(context, R.string.container_not_found)
            if (profiles.size <= 1) return localized(context, R.string.container_last_cannot_delete)
            val dir = File(File(context.filesDir, "wine-profiles"), id)
            if (dir.exists() && !deleteTree(dir)) return localized(context, R.string.container_delete_failed)
            val remaining = profiles.filterNot { it.id == id }
            saveProfiles(prefs, remaining)
            if (prefs.getString(KEY_ACTIVE, null) == id) {
                prefs.edit().putString(KEY_ACTIVE, remaining.first().id).apply()
            }
            return localized(context, R.string.container_deleted, target.name)
        }
    }


    private fun isPrefixDirectory(dir: File): Boolean =
        File(dir, ".wine").exists() || File(dir, "container.json").isFile ||
            File(dir, ".setup-ok").isFile || File(dir, "system.reg").isFile

    private fun uniqueId(profiles: List<ContainerProfile>, preferred: String): String {
        val base = preferred.take(48).ifBlank { "recovered" }
        if (profiles.none { it.id == base }) return base
        return generateSequence(2) { it + 1 }.map { "$base-$it" }.first { candidate -> profiles.none { it.id == candidate } }
    }

    private fun moveDirectory(source: File, destination: File) {
        if (destination.exists()) throw IOException("Migration destination already exists: ${destination.absolutePath}")
        destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) throw IOException("Could not create ${it.absolutePath}") }
        if (source.renameTo(destination)) return
        val staging = File(destination.parentFile, ".${destination.name}.migrating")
        if (staging.exists() && !deleteTree(staging)) throw IOException("Could not clear migration staging directory")
        if (!copyTree(source, staging) || !staging.renameTo(destination)) {
            deleteTree(staging)
            throw IOException("Could not safely migrate ${source.absolutePath}")
        }
        if (!deleteTree(source)) {
            // Both copies remain available if cleanup fails; never delete the successful destination.
            throw IOException("Migrated ${source.absolutePath}, but could not remove its old copy")
        }
    }

    private fun isDefaultLabel(context: Context, profile: ContainerProfile): Boolean =
        profile.name == DEFAULT_ID || profile.name == context.getString(R.string.container_default_legacy)

    private fun localized(context: Context, id: Int, vararg args: Any): String {
        val translated = Lang.s(id, *args)
        return translated.ifEmpty {
            if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
        }
    }

    private fun validateName(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "Enter a name for the container" }
        require(name.length <= 40) { "Container names must be 40 characters or fewer" }
        require(name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }) {
            "Container name contains an invalid character"
        }
        return name
    }

    private fun readProfiles(raw: String?): List<ContainerProfile> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val name = item.optString("name")
                if (id.matches(Regex("[a-zA-Z0-9_-]{1,64}")) && name.isNotBlank()) {
                    ContainerProfile(id, name)
                } else null
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encode(profiles: List<ContainerProfile>): String = JSONArray().apply {
        profiles.forEach { profile ->
            put(JSONObject().put("id", profile.id).put("name", profile.name))
        }
    }.toString()

    private fun saveProfiles(prefs: android.content.SharedPreferences, profiles: List<ContainerProfile>) {
        prefs.edit().putString(KEY_PROFILES, encode(profiles)).apply()
    }

    private fun copyTree(source: File, target: File): Boolean {
        return try {
            if (Files.isSymbolicLink(source.toPath())) {
                target.parentFile?.mkdirs()
                Files.createSymbolicLink(target.toPath(), Files.readSymbolicLink(source.toPath()))
                true
            } else if (source.isDirectory) {
                if (!target.isDirectory && !target.mkdirs()) {
                    false
                } else {
                    val children = source.listFiles()
                    children != null && children.all { copyTree(it, File(target, it.name)) }
                }
            } else {
                target.parentFile?.mkdirs()
                Files.copy(source.toPath(), target.toPath(), LinkOption.NOFOLLOW_LINKS)
                true
            }
        } catch (_: Exception) {
            false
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
}
