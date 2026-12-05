package com.example.safepath_test1.session

import android.content.Context

internal class WatchDetectionSettings(context: Context, private val uid: String) {
    private val preferences = context.getSharedPreferences("safe_path_detection", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean(
            "$uid.watch",
            preferences.getBoolean("$uid.voice", false) ||
                preferences.getBoolean("$uid.sound", false) ||
                preferences.getBoolean("$uid.motion", false),
        )
        set(value) {
            preferences.edit().putBoolean("$uid.watch", value).apply()
        }
}
