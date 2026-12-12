package com.quicknote.app

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("quicknote", Context.MODE_PRIVATE)
    /** Kept in its own file so Android cloud backup / device transfer rules exclude it. */
    private val secrets = context.getSharedPreferences("quicknote_secrets", Context.MODE_PRIVATE)

    var apiKey: String
        get() {
            val saved = secrets.getString("api_key", null)
            if (saved != null) return saved
            val legacy = sp.getString("api_key", "") ?: ""
            if (legacy.isNotEmpty()) {
                secrets.edit().putString("api_key", legacy).apply()
                sp.edit().remove("api_key").apply()
            }
            return legacy
        }
        set(v) {
            secrets.edit().putString("api_key", v.trim()).apply()
            if (sp.contains("api_key")) sp.edit().remove("api_key").apply()
        }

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

    /** The accent colour theme (a Palette name). */
    var palette: String
        get() = sp.getString("palette", "INDIGO") ?: "INDIGO"
        set(v) = sp.edit().putString("palette", v).apply()

    /** Low-stimulation mode: muted colours and no motion. */
    var calmMode: Boolean
        get() = sp.getBoolean("calm_mode", false)
        set(v) = sp.edit().putBoolean("calm_mode", v).apply()

    /** Multiplies the phone's text size inside the app (0.9 to 1.3). */
    var textScale: Float
        get() = sp.getFloat("text_scale", 1f).coerceIn(0.8f, 1.5f)
        set(v) = sp.edit().putFloat("text_scale", v).apply()

    /** Stop movement and bounce in the app's own animations. */
    var reduceMotion: Boolean
        get() = sp.getBoolean("reduce_motion", false)
        set(v) = sp.edit().putBoolean("reduce_motion", v).apply()

    /** The "connect Claude" card on the home screen was closed; don't show it again. */
    var setupHintDismissed: Boolean
        get() = sp.getBoolean("setup_hint_dismissed", false)
        set(v) = sp.edit().putBoolean("setup_hint_dismissed", v).apply()

    /** File every new note into a folder automatically (Claude picks or creates one). */
    var autoFolder: Boolean
        get() = sp.getBoolean("auto_folder", true)
        set(v) = sp.edit().putBoolean("auto_folder", v).apply()

    /** Remove a folder by itself once its last note has left it. Off unless switched on. */
    var autoRemoveEmptyFolders: Boolean
        get() = sp.getBoolean("auto_remove_empty_folders", false)
        set(v) = sp.edit().putBoolean("auto_remove_empty_folders", v).apply()

    /** Split a brain dump that holds several separate thoughts into separate, linked notes. */
    var splitDumps: Boolean
        get() = sp.getBoolean("split_dumps", true)
        set(v) = sp.edit().putBoolean("split_dumps", v).apply()

    /** Once a week, look for folders that mean the same thing and offer to merge them. */
    var weeklyTidy: Boolean
        get() = sp.getBoolean("weekly_tidy", true)
        set(v) = sp.edit().putBoolean("weekly_tidy", v).apply()

    /** When the weekly folder tidy last looked (epoch millis). */
    var lastTidyCheck: Long
        get() = sp.getLong("last_tidy_check", 0L)
        set(v) = sp.edit().putLong("last_tidy_check", v).apply()

    /** Notes the user moved to another folder by hand, newest first, so filing learns from them. */
    var filingLessons: List<String>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("filing_lessons", "[]"))
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("filing_lessons", org.json.JSONArray(v.take(15)).toString()).apply()

    /** Set a reminder automatically when a note has a date or time. */
    var autoReminder: Boolean
        get() = sp.getBoolean("auto_reminder", true)
        set(v) = sp.edit().putBoolean("auto_reminder", v).apply()

    /** One notification each morning listing what's due today. */
    var morningNudge: Boolean
        get() = sp.getBoolean("morning_nudge", true)
        set(v) = sp.edit().putBoolean("morning_nudge", v).apply()

    /** Minutes after midnight for the morning nudge (default 8:00 AM). */
    var morningMinutes: Int
        get() = sp.getInt("morning_minutes", 8 * 60)
        set(v) = sp.edit().putInt("morning_minutes", v.coerceIn(0, 24 * 60 - 1)).apply()

    /** One notification each evening: what got done, and what to carry to tomorrow. */
    var eveningWrap: Boolean
        get() = sp.getBoolean("evening_wrap", true)
        set(v) = sp.edit().putBoolean("evening_wrap", v).apply()

    /** Minutes after midnight for the evening wrap-up (default 8:00 PM). */
    var eveningMinutes: Int
        get() = sp.getInt("evening_minutes", 20 * 60)
        set(v) = sp.edit().putInt("evening_minutes", v.coerceIn(0, 24 * 60 - 1)).apply()

    /** Show one older idea a day on the Now screen. */
    var resurfaceIdeas: Boolean
        get() = sp.getBoolean("resurface_ideas", true)
        set(v) = sp.edit().putBoolean("resurface_ideas", v).apply()

    /** The day (yyyy-MM-dd) the resurfaced idea was last answered, so there is only one a day. */
    var resurfaceHandledDay: String
        get() = sp.getString("resurface_day", "") ?: ""
        set(v) = sp.edit().putString("resurface_day", v).apply()

    /** Folders the user created, in their chosen order (folders can also exist only on notes). */
    var folders: List<String>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("folders", "[]"))
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("folders", org.json.JSONArray(v).toString()).apply()

    /** Simple keyword rules that file new notes into folders without AI. */
    var folderRules: List<FolderRule>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("folder_rules", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                FolderRule(o.getString("keyword"), o.getString("folder"))
            }
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("folder_rules", org.json.JSONArray().apply {
            v.forEach { put(org.json.JSONObject().put("keyword", it.keyword).put("folder", it.folder)) }
        }.toString()).apply()

    /** A colour and an optional emoji per folder, keyed by the folder's lowercase name. */
    var folderStyles: Map<String, FolderStyle>
        get() = runCatching {
            val o = org.json.JSONObject(sp.getString("folder_styles", "{}") ?: "{}")
            o.keys().asSequence().associateWith { k ->
                val v = o.getJSONObject(k)
                FolderStyle(
                    color = if (v.isNull("color") || !v.has("color")) null else v.optInt("color"),
                    emoji = if (v.isNull("emoji")) null else v.optString("emoji").ifBlank { null },
                )
            }
        }.getOrDefault(emptyMap())
        set(v) = sp.edit().putString("folder_styles", org.json.JSONObject().apply {
            v.forEach { (k, s) ->
                put(k, org.json.JSONObject().put("color", s.color ?: org.json.JSONObject.NULL).put("emoji", s.emoji ?: org.json.JSONObject.NULL))
            }
        }.toString()).apply()

    /** Keep voice listening across long pauses until the user taps Stop. */
    var handsFreeVoice: Boolean
        get() = sp.getBoolean("hands_free_voice", false)
        set(v) = sp.edit().putBoolean("hands_free_voice", v).apply()

    /** The last few things searched for, newest first. */
    var recentSearches: List<String>
        get() = runCatching {
            val a = org.json.JSONArray(sp.getString("recent_searches", "[]"))
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        set(v) = sp.edit().putString("recent_searches", org.json.JSONArray(v.take(6)).toString()).apply()

    /** Records token usage from one Claude call under the current calendar month (yyyy-MM). */
    fun recordUsage(input: Long, output: Long, cacheRead: Long = 0L, cacheWrite: Long = 0L, month: String = java.time.YearMonth.now().toString()) {
        val reset = sp.getString("usage_month", "") != month
        val inTotal = (if (reset) 0L else sp.getLong("usage_in", 0L)) + input.coerceAtLeast(0L)
        val outTotal = (if (reset) 0L else sp.getLong("usage_out", 0L)) + output.coerceAtLeast(0L)
        val crTotal = (if (reset) 0L else sp.getLong("usage_cr", 0L)) + cacheRead.coerceAtLeast(0L)
        val cwTotal = (if (reset) 0L else sp.getLong("usage_cw", 0L)) + cacheWrite.coerceAtLeast(0L)
        val calls = (if (reset) 0 else sp.getInt("usage_calls", 0)) + 1
        sp.edit()
            .putString("usage_month", month)
            .putLong("usage_in", inTotal)
            .putLong("usage_out", outTotal)
            .putLong("usage_cr", crTotal)
            .putLong("usage_cw", cwTotal)
            .putInt("usage_calls", calls)
            .apply()
    }

    /** Current month's (calls, estimated USD) based on the active model tier. */
    fun monthUsage(month: String = java.time.YearMonth.now().toString()): Pair<Int, Double> {
        if (sp.getString("usage_month", "") != month) return 0 to 0.0
        val calls = sp.getInt("usage_calls", 0)
        val input = sp.getLong("usage_in", 0L)
        val output = sp.getLong("usage_out", 0L)
        val cacheRead = sp.getLong("usage_cr", 0L)
        val cacheWrite = sp.getLong("usage_cw", 0L)
        val m = model.lowercase()
        val (inPerM, outPerM) = when {
            "opus" in m -> 15.0 to 75.0
            "sonnet" in m -> 3.0 to 15.0
            else -> 1.0 to 5.0 // Haiku pricing tier
        }
        val usd = (input * inPerM + output * outPerM + cacheRead * (inPerM * 0.1) + cacheWrite * (inPerM * 1.25)) / 1_000_000.0
        return calls to usd
    }

    companion object { const val DEFAULT_MODEL = "claude-haiku-5-5" }
}
