package com.quicknote.app

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("quicknote", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v.trim()).apply()

    var model: String
        get() = sp.getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(v) = sp.edit().putString("model", v.trim().ifBlank { DEFAULT_MODEL }).apply()

    var autoCalendar: Boolean
        get() = sp.getBoolean("auto_calendar", true)
        set(v) = sp.edit().putBoolean("auto_calendar", v).apply()

    var calendarId: Long
        get() = sp.getLong("calendar_id", -1L)
        set(v) = sp.edit().putLong("calendar_id", v).apply()

    var autoStartVoice: Boolean
        get() = sp.getBoolean("auto_voice", false)
        set(v) = sp.edit().putBoolean("auto_voice", v).apply()

    var autoSaveVoice: Boolean
        get() = sp.getBoolean("auto_save_voice", true)
        set(v) = sp.edit().putBoolean("auto_save_voice", v).apply()

    var calendarContext: Boolean
        get() = sp.getBoolean("calendar_context", true)
        set(v) = sp.edit().putBoolean("calendar_context", v).apply()

    /** "SYSTEM", "LIGHT" or "DARK" (see ThemeMode). */
    var themeMode: String
        get() = sp.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        set(v) = sp.edit().putString("theme_mode", v).apply()

    /** Use Android 12+ wallpaper colors instead of the QuickNote palette. */
    var dynamicColor: Boolean
        get() = sp.getBoolean("dynamic_color", false)
        set(v) = sp.edit().putBoolean("dynamic_color", v).apply()

    companion object { const val DEFAULT_MODEL = "claude-haiku-5-5" }
}
