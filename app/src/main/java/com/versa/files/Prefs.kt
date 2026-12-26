package com.versa.files

import android.content.Context
import android.os.Build

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("versa_prefs", Context.MODE_PRIVATE)

    var sortBy: SortBy
        get() = try {
            SortBy.valueOf(sp.getString("sort", "NAME") ?: "NAME")
        } catch (e: Exception) {
            SortBy.NAME
        }
        set(value) {
            sp.edit().putString("sort", value.name).apply()
        }

    var ascending: Boolean
        get() = sp.getBoolean("asc", true)
        set(value) {
            sp.edit().putBoolean("asc", value).apply()
        }

    var showHidden: Boolean
        get() = sp.getBoolean("hidden", false)
        set(value) {
            sp.edit().putBoolean("hidden", value).apply()
        }

    var gridView: Boolean
        get() = sp.getBoolean("grid", false)
        set(value) {
            sp.edit().putBoolean("grid", value).apply()
        }

    var catGridView: Boolean
        get() = sp.getBoolean("grid_cat", true)
        set(value) {
            sp.edit().putBoolean("grid_cat", value).apply()
        }

    /** Each category keeps its own list or grid choice; the old shared setting is the starting value. */
    fun catGrid(c: Category): Boolean = sp.getBoolean("grid_cat_" + c.name, catGridView)

    fun setCatGrid(c: Category, grid: Boolean) {
        sp.edit().putBoolean("grid_cat_" + c.name, grid).apply()
    }

    /** Each folder's own sort choice (see parseSortSpecs). */
    var locationSorts: String
        get() = sp.getString("loc_sorts", "") ?: ""
        set(value) {
            sp.edit().putString("loc_sorts", value).apply()
        }

    var favorites: List<String>
        get() = (sp.getString("favs", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) {
            sp.edit().putString("favs", value.joinToString("\n")).apply()
        }

    /** Quick access setup, one line per folder: "1|id" (shown) or "0|id" (hidden). null = defaults. */
    var quickConfig: List<String>?
        get() = sp.getString("quick_cfg", null)?.split("\n")?.filter { it.isNotBlank() }
        set(value) {
            if (value == null) sp.edit().remove("quick_cfg").apply()
            else sp.edit().putString("quick_cfg", value.joinToString("\n")).apply()
        }

    var recentSearches: List<String>
        get() = (sp.getString("recent_searches", "") ?: "").split("\n").filter { it.isNotBlank() }
        set(value) {
            sp.edit().putString("recent_searches", value.joinToString("\n")).apply()
        }

    /** "Always open with" choices: file extension -> target id. */
    var openDefaults: Map<String, String>
        get() = (sp.getString("open_defaults", "") ?: "").split("\n").mapNotNull { line ->
            val i = line.indexOf('=')
            if (i > 0) line.substring(0, i) to line.substring(i + 1) else null
        }.toMap()
        set(value) {
            sp.edit().putString(
                "open_defaults",
                value.entries.joinToString("\n") { it.key + "=" + it.value }
            ).apply()
        }

    // ---------- backup and restore ----------

    /** Settings and view options: every key a backup can carry as "settings". */
    fun settingValues(): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for ((k, v) in sp.all) {
            if (v != null && isSettingKey(k)) out[k] = v
        }
        return out
    }

    /** Writes settings keys right away (not in the background). With clearOthers the old ones go first. */
    fun writeSettingValues(values: Map<String, Any>, clearOthers: Boolean) {
        val e = sp.edit()
        if (clearOthers) {
            for (k in sp.all.keys) if (isSettingKey(k)) e.remove(k)
        }
        for ((k, v) in values) {
            if (!isSettingKey(k)) continue
            when (v) {
                is Boolean -> e.putBoolean(k, v)
                is Int -> e.putInt(k, v)
                is Float -> e.putFloat(k, v)
                is Long -> e.putLong(k, v)
                is String -> e.putString(k, v)
            }
        }
        e.commit()
    }

    /** 0 = off, 1 = daily, 2 = weekly. */
    var autoMode: Int
        get() = sp.getInt("auto_mode", 0)
        set(value) {
            sp.edit().putInt("auto_mode", value).apply()
        }

    var autoDir: String
        get() = sp.getString("auto_dir", null) ?: defaultAutoDir()
        set(value) {
            sp.edit().putString("auto_dir", value).apply()
        }

    var autoKeep: Int
        get() = sp.getInt("auto_keep", 5)
        set(value) {
            sp.edit().putInt("auto_keep", value).apply()
        }

    var autoLast: Long
        get() = sp.getLong("auto_last", 0L)
        set(value) {
            sp.edit().putLong("auto_last", value).apply()
        }

    var autoHash: String
        get() = sp.getString("auto_hash", "") ?: ""
        set(value) {
            sp.edit().putString("auto_hash", value).apply()
        }

    /** Empty when the last automatic backup worked. */
    var autoFail: String
        get() = sp.getString("auto_fail", "") ?: ""
        set(value) {
            sp.edit().putString("auto_fail", value).apply()
        }

    /** When the last backup file was exported by hand. */
    var lastBackup: Long
        get() = sp.getLong("last_backup", 0L)
        set(value) {
            sp.edit().putLong("last_backup", value).apply()
        }

    private fun defaultAutoDir(): String = java.io.File(
        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
        "VersaFiles backups"
    ).absolutePath

    private fun themeModeOf(name: String?): ThemeMode = try {
        if (name == null) ThemeMode.SYSTEM else ThemeMode.valueOf(name)
    } catch (e: Exception) {
        ThemeMode.SYSTEM
    }

    private fun startOf(name: String?): StartLocation = try {
        if (name == null) StartLocation.HOME else StartLocation.valueOf(name)
    } catch (e: Exception) {
        StartLocation.HOME
    }

    private fun dateStyleOf(name: String?): DateStyle = try {
        if (name == null) DateStyle.DETAILED else DateStyle.valueOf(name)
    } catch (e: Exception) {
        DateStyle.DETAILED
    }

    fun defaultPalette(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) -1 else 0

    fun loadSettings(): Settings = Settings(
        themeMode = themeModeOf(sp.getString("s_theme", null)),
        palette = sp.getInt("s_palette", defaultPalette()),
        customHue = sp.getFloat("s_hue", 210f),
        amoled = sp.getBoolean("s_amoled", false),
        corners = sp.getInt("s_corners", 1),
        density = sp.getInt("s_density", 1),
        thumbSize = sp.getInt("s_thumbsize", 1),
        showThumbs = sp.getBoolean("s_thumbs", true),
        showDates = sp.getBoolean("s_dates", true),
        showSizes = sp.getBoolean("s_sizes", true),
        foldersFirst = sp.getBoolean("s_foldersfirst", true),
        dateStyle = dateStyleOf(sp.getString("s_datestyle", null)),
        binaryUnits = sp.getBoolean("s_binary", true),
        confirmDelete = sp.getBoolean("s_confirm", true),
        startLocation = startOf(sp.getString("s_start", null)),
        showCategories = sp.getBoolean("s_cats", true),
        showRecent = sp.getBoolean("s_recent", true),
        showQuickAccess = sp.getBoolean("s_quick", true),
        editorFontSize = sp.getInt("s_editorfont", 14),
        trashEnabled = sp.getBoolean("s_trash", true),
        trashAutoEmptyDays = sp.getInt("s_trashdays", 30),
        conflictMode = sp.getInt("s_conflict", 0),
        askOpenWith = sp.getBoolean("s_askopen", true),
        editorMaxKb = sp.getInt("s_editormax", 200),
        thumbMask = sp.getInt("s_thumbmask", 31),
        confirmDangerous = sp.getBoolean("s_confirmall", true),
        extFix = sp.getInt("s_extfix", 0),
        excludeType = sp.getInt("s_excludetype", 0)
    )

    fun saveSettings(s: Settings) {
        sp.edit()
            .putString("s_theme", s.themeMode.name)
            .putInt("s_palette", s.palette)
            .putFloat("s_hue", s.customHue)
            .putBoolean("s_amoled", s.amoled)
            .putInt("s_corners", s.corners)
            .putInt("s_density", s.density)
            .putInt("s_thumbsize", s.thumbSize)
            .putBoolean("s_thumbs", s.showThumbs)
            .putBoolean("s_dates", s.showDates)
            .putBoolean("s_sizes", s.showSizes)
            .putBoolean("s_foldersfirst", s.foldersFirst)
            .putString("s_datestyle", s.dateStyle.name)
            .putBoolean("s_binary", s.binaryUnits)
            .putBoolean("s_confirm", s.confirmDelete)
            .putString("s_start", s.startLocation.name)
            .putBoolean("s_cats", s.showCategories)
            .putBoolean("s_recent", s.showRecent)
            .putBoolean("s_quick", s.showQuickAccess)
            .putInt("s_editorfont", s.editorFontSize)
            .putBoolean("s_trash", s.trashEnabled)
            .putInt("s_trashdays", s.trashAutoEmptyDays)
            .putInt("s_conflict", s.conflictMode)
            .putBoolean("s_askopen", s.askOpenWith)
            .putInt("s_editormax", s.editorMaxKb)
            .putInt("s_thumbmask", s.thumbMask)
            .putBoolean("s_confirmall", s.confirmDangerous)
            .putInt("s_extfix", s.extFix)
            .putInt("s_excludetype", s.excludeType)
            .apply()
    }

    companion object {
        fun isSettingKey(k: String): Boolean =
            k.startsWith("s_") || k == "sort" || k == "asc" || k == "hidden" || k == "grid" ||
                k == "grid_cat" || k.startsWith("grid_cat_")
    }
}
