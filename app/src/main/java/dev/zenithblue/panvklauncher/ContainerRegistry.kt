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
        if (!root.isDirectory && !root.mkdirs()) {
            throw IOException("Cannot create Wine profiles directory: ${root.absolutePath}")
        }

        var profiles = readProfiles(prefs.getString(KEY_PROFILES, null))
        if (!prefs.getBoolean(KEY_MIGRATED, false)) {
            val legacy = File(context.filesDir, "container")
            val defaultDir = File(root, DEFAULT_ID)
            if (legacy.exists() && !defaultDir.exists()) {
                // Both directories live under filesDir on the same filesystem, so prefer an atomic rename:
                // this preserves the Wine prefix and symlinks without temporarily duplicating large game data.
                if (!legacy.renameTo(defaultDir)) {
                    val staging = File(root, ".default-migrating")
                    if (staging.exists()) deleteTree(staging)
                    if (!copyTree(legacy, staging) || !staging.renameTo(defaultDir)) {
                        deleteTree(staging)
                        throw IOException("Could not safely migrate the existing Wine container")
                    }
                    // Leave the legacy copy in place if safe cleanup fails; never risk following a symlink.
                    deleteTree(legacy)
                }
            } else if (!defaultDir.exists()) {
                if (!defaultDir.mkdirs()) throw IOException("Could not create default container directory")
            }
            if (profiles.none { it.id == DEFAULT_ID }) {
                profiles = profiles + ContainerProfile(DEFAULT_ID, DEFAULT_ID)
            }
            prefs.edit()
                .putString(KEY_PROFILES, encode(profiles))
                .putBoolean(KEY_MIGRATED, true)
                .apply()
        } else if (profiles.isEmpty()) {
            throw IllegalStateException("PanPlay has no containers registered")
        }

        profiles.forEach { profile ->
            val dir = File(root, profile.id)
            if (!dir.exists()) dir.mkdirs()
        }

        val active = prefs.getString(KEY_ACTIVE, null)
        if (active == null || profiles.none { it.id == active }) {
            prefs.edit().putString(KEY_ACTIVE, profiles.first().id).apply()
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
