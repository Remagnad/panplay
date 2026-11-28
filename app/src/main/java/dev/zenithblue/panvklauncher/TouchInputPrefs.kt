package dev.zenithblue.panvklauncher

import android.content.Context

/** Global touchscreen pointer behavior shared by Settings, the in-game menu and TouchpadView. */
object TouchInputPrefs {
    const val TRACKPAD = "trackpad"
    const val ABSOLUTE = "absolute"
    private const val PREFS = "touch_input"
    private const val KEY_MODE = "mode"

    fun get(context: Context): String {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, ABSOLUTE)
        return if (stored == TRACKPAD) TRACKPAD else ABSOLUTE
    }

    fun set(context: Context, mode: String) {
        val normalized = if (mode == TRACKPAD) TRACKPAD else ABSOLUTE
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, normalized).apply()
    }
}
