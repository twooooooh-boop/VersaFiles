package com.versa.files

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the person sees when a backup file can't be used. */
class BackupError(message: String) : Exception(message)

/** The parts of the app's data a backup can carry. */
enum class BackupPart(val label: String) {
    SETTINGS("Settings and view options"),
    FAVORITES("Favorite folders"),
    QUICK("Quick access layout"),
    OPEN_WITH("Open-with rules"),
    FOLDER_SORTS("Folder sort choices")
}

/** A section is null when it is not part of the backup. */
class BackupData(
    val settings: Map<String, Any>? = null,
    val favorites: List<String>? = null,
    val quick: List<String>? = null,
    val openWith: Map<String, String>? = null,
    val folderSorts: Map<String, SortSpec>? = null
) {
    fun has(part: BackupPart): Boolean = when (part) {
        BackupPart.SETTINGS -> settings != null
        BackupPart.FAVORITES -> favorites != null
        BackupPart.QUICK -> quick != null
        BackupPart.OPEN_WITH -> openWith != null
        BackupPart.FOLDER_SORTS -> folderSorts != null
    }

    fun count(part: BackupPart): Int = when (part) {
        BackupPart.SETTINGS -> if (settings.isNullOrEmpty()) 0 else 1
        BackupPart.FAVORITES -> favorites?.size ?: 0
        BackupPart.QUICK -> if (quick.isNullOrEmpty()) 0 else 1
        BackupPart.OPEN_WITH -> openWith?.size ?: 0
        BackupPart.FOLDER_SORTS -> folderSorts?.size ?: 0
    }
}

class ParsedBackup(val data: BackupData, val exportedAt: Long, val appVersion: String)

/** What a restore would do, written as short lines: + added, = kept, ! warning. */
class RestorePlan(val lines: List<String>, val changes: Int)

object Backup {
    const val APP_ID = "com.versa.files"
    const val FORMAT = 1
    private const val ENC_MAGIC = "VFENC1"

    val allParts: Set<BackupPart> = BackupPart.entries.toSet()

    // ---------- reading what the app has now ----------

    fun read(prefs: Prefs, parts: Set<BackupPart>): BackupData = BackupData(
        settings = if (BackupPart.SETTINGS in parts) prefs.settingValues() else null,
        favorites = if (BackupPart.FAVORITES in parts) prefs.favorites else null,
        quick = if (BackupPart.QUICK in parts) prefs.quickConfig else null,
        openWith = if (BackupPart.OPEN_WITH in parts) prefs.openDefaults else null,
        folderSorts = if (BackupPart.FOLDER_SORTS in parts) parseSortSpecs(prefs.locationSorts) else null
    )

    /** A short line for the export sheet, for example "12 favorite folders, 3 open-with rules". */
    fun summary(d: BackupData): String {
        val bits = ArrayList<String>()
        val fav = d.count(BackupPart.FAVORITES)
        if (fav > 0) bits.add("$fav favorite " + if (fav == 1) "folder" else "folders")
        val rules = d.count(BackupPart.OPEN_WITH)
        if (rules > 0) bits.add("$rules open-with " + if (rules == 1) "rule" else "rules")
        val sorts = d.count(BackupPart.FOLDER_SORTS)
        if (sorts > 0) bits.add("$sorts folder " + if (sorts == 1) "sort" else "sorts")
        if (d.count(BackupPart.QUICK) > 0) bits.add("quick access layout")
        if (d.count(BackupPart.SETTINGS) > 0) bits.add("settings")
        return bits.joinToString(", ")
    }

    // ---------- writing a backup ----------

    private fun typedToJson(m: Map<String, Any>): JSONObject {
        val o = JSONObject()
        for ((k, v) in m) {
            val e = JSONObject()
            when (v) {
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                is Long -> e.put("t", "l").put("v", v)
                is String -> e.put("t", "s").put("v", v)
                else -> continue
            }
            o.put(k, e)
        }
        return o
    }

    private fun typedFromJson(o: JSONObject): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (!Prefs.isSettingKey(k)) continue
            val e = o.optJSONObject(k) ?: continue
            when (e.optString("t")) {
                "b" -> out[k] = e.getBoolean("v")
                "i" -> out[k] = e.getInt("v")
                "f" -> out[k] = e.getDouble("v").toFloat()
                "l" -> out[k] = e.getLong("v")
                "s" -> out[k] = e.getString("v")
            }
        }
        return out
    }

    fun toJson(d: BackupData, appVersion: String, exportedAt: Long): String {
        val o = JSONObject()
        o.put("app", APP_ID)
        o.put("format", FORMAT)
        o.put("appVersion", appVersion)
        o.put("exportedAt", exportedAt)
        o.put("exported", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date(exportedAt)))
        d.settings?.let { o.put("settings", typedToJson(it)) }
        d.favorites?.let { o.put("favorites", JSONArray(it)) }
        d.quick?.let { o.put("quickAccess", JSONArray(it)) }
        d.openWith?.let {
            val w = JSONObject()
            for ((k, v) in it) w.put(k, v)
            o.put("openWith", w)
        }
        d.folderSorts?.let { o.put("folderSorts", sortSpecsToText(it)) }
        return o.toString(2)
    }

    /** The same text for the same data, whatever the date, so unchanged data can be skipped. */
    private fun fingerprint(d: BackupData): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(toJson(d, "", 0L).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun toMarkdown(d: BackupData, exportedAt: Long): String {
        val sb = StringBuilder()
        sb.append("# VersaFiles export\n\n")
        sb.append("Exported ").append(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(exportedAt))).append("\n\n")
        d.favorites?.let {
            sb.append("## Favorite folders\n\n")
            if (it.isEmpty()) sb.append("None\n") else it.forEach { f -> sb.append("- ").append(f).append('\n') }
            sb.append('\n')
        }
        d.openWith?.let {
            sb.append("## Open-with rules\n\n")
            if (it.isEmpty()) sb.append("None\n") else it.entries.sortedBy { e -> e.key }
                .forEach { e -> sb.append("- .").append(e.key).append(" opens with ").append(e.value).append('\n') }
            sb.append('\n')
        }
        d.folderSorts?.let {
            sb.append("## Folder sort choices\n\n")
            if (it.isEmpty()) sb.append("None\n") else it.forEach { (folder, spec) ->
                sb.append("- ").append(folder).append(": ").append(spec.sort.name.lowercase())
                    .append(if (spec.asc) ", ascending" else ", descending").append('\n')
            }
            sb.append('\n')
        }
        d.quick?.let {
            sb.append("## Quick access layout\n\n")
            if (it.isEmpty()) sb.append("Default\n") else it.forEach { q -> sb.append("- ").append(q).append('\n') }
            sb.append('\n')
        }
        d.settings?.let {
            sb.append("## Settings\n\n")
            it.entries.sortedBy { e -> e.key }.forEach { e -> sb.append("- ").append(e.key).append(" = ").append(e.value).append('\n') }
        }
        return sb.toString()
    }

    private fun stamp(): String = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())

    /** Writes the export into the cache folder. Old temporary exports are removed first. */
    fun exportFile(
        context: Context,
        prefs: Prefs,
        parts: Set<BackupPart>,
        readable: Boolean,
        password: String?,
        appVersion: String
    ): File {
        val dir = File(context.cacheDir, "exports")
        dir.mkdirs()
        val cutoff = System.currentTimeMillis() - 60L * 60 * 1000
        dir.listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
        val now = System.currentTimeMillis()
        val data = read(prefs, parts)
        val name = if (readable) "versafiles-export-${stamp()}.md" else "versafiles-backup-${stamp()}.json"
        val plain = File(dir, name)
        plain.writeText(if (readable) toMarkdown(data, now) else toJson(data, appVersion, now), Charsets.UTF_8)
        if (password.isNullOrEmpty()) return plain
        val enc = File(dir, "$name.vfenc")
        try {
            Crypto.encrypt(plain, enc, password, null)
        } finally {
            plain.delete()
        }
        return enc
    }

    // ---------- reading a backup file ----------

    class NeedsPassword

    /** Reads a picked file. Returns NeedsPassword when it is encrypted and no password was given. */
    fun load(context: Context, uri: Uri, password: String?): Any {
        val tmp = File(context.cacheDir, "import-" + System.nanoTime() + ".tmp")
        val dec = File(context.cacheDir, "import-" + System.nanoTime() + ".dec")
        try {
            try {
                context.contentResolver.openInputStream(uri).use { input ->
                    if (input == null) throw BackupError("The file can't be read.")
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > 16L * 1024 * 1024) throw BackupError("This file is too big to be a backup.")
                            out.write(buf, 0, n)
                        }
                    }
                }
            } catch (e: BackupError) {
                throw e
            } catch (e: Exception) {
                throw BackupError("The file can't be read.")
            }
            val head = ByteArray(ENC_MAGIC.length)
            val got = tmp.inputStream().use { it.read(head) }
            var source = tmp
            if (got == head.size && String(head, Charsets.US_ASCII) == ENC_MAGIC) {
                if (password.isNullOrEmpty()) return NeedsPassword()
                try {
                    Crypto.decrypt(tmp, dec, password, null)
                } catch (e: IllegalArgumentException) {
                    throw BackupError("Wrong password. Try again.")
                } catch (e: Exception) {
                    throw BackupError("The file is damaged.")
                }
                source = dec
            }
            return parse(source.readText(Charsets.UTF_8))
        } finally {
            tmp.delete()
            dec.delete()
        }
    }

    fun parse(text: String): ParsedBackup {
        val o = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw BackupError("The file is damaged or is not a backup.")
        }
        val app = o.optString("app", "")
        if (app != APP_ID) {
            throw BackupError(
                if (app.isEmpty()) "This is not a VersaFiles backup." else "This looks like a different app's backup."
            )
        }
        val format = o.optInt("format", -1)
        if (format < 1) throw BackupError("The file is damaged.")
        if (format > FORMAT) throw BackupError("This file is from a newer version. Update the app.")
        try {
            val settings = o.optJSONObject("settings")?.let { typedFromJson(it) }
            val favorites = o.optJSONArray("favorites")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            val quick = o.optJSONArray("quickAccess")?.let { a -> (0 until a.length()).map { a.getString(it) } }
            val openWith = o.optJSONObject("openWith")?.let { w ->
                val m = LinkedHashMap<String, String>()
                val keys = w.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    m[k] = w.getString(k)
                }
                m
            }
            val sorts = if (o.has("folderSorts")) parseSortSpecs(o.getString("folderSorts")) else null
            return ParsedBackup(
                BackupData(settings, favorites, quick, openWith, sorts),
                o.optLong("exportedAt", 0L),
                o.optString("appVersion", "")
            )
        } catch (e: Exception) {
            throw BackupError("The file is damaged.")
        }
    }

    // ---------- preview and restore ----------

    fun plan(cur: BackupData, inc: BackupData, parts: Set<BackupPart>, replace: Boolean): RestorePlan {
        val lines = ArrayList<String>()
        var changes = 0
        if (BackupPart.FAVORITES in parts && inc.favorites != null) {
            val have = cur.favorites ?: emptyList()
            val add = inc.favorites.filter { it !in have }.distinct()
            val same = inc.favorites.distinct().size - add.size
            if (replace) {
                lines.add("+ ${inc.favorites.distinct().size} favorite folders restored")
                val lost = have.filter { it !in inc.favorites }.size
                if (lost > 0) lines.add("! $lost of your current favorite folders will be removed")
                changes += inc.favorites.distinct().size
            } else {
                if (add.isNotEmpty()) lines.add("+ ${add.size} favorite folders added")
                if (same > 0) lines.add("= $same already in your favorites")
                changes += add.size
            }
        }
        if (BackupPart.OPEN_WITH in parts && inc.openWith != null) {
            val have = cur.openWith ?: emptyMap()
            val add = inc.openWith.keys.filter { it !in have }
            val same = inc.openWith.size - add.size
            if (replace) {
                lines.add("+ ${inc.openWith.size} open-with rules restored")
                val lost = have.keys.filter { it !in inc.openWith }.size
                if (lost > 0) lines.add("! $lost of your current open-with rules will be removed")
                changes += inc.openWith.size
            } else {
                if (add.isNotEmpty()) lines.add("+ ${add.size} open-with rules added")
                if (same > 0) lines.add("= $same rules you already have are kept")
                changes += add.size
            }
        }
        if (BackupPart.FOLDER_SORTS in parts && inc.folderSorts != null) {
            val have = cur.folderSorts ?: emptyMap()
            val add = inc.folderSorts.keys.filter { it !in have }
            val same = inc.folderSorts.size - add.size
            if (replace) {
                lines.add("+ ${inc.folderSorts.size} folder sort choices restored")
                val lost = have.keys.filter { it !in inc.folderSorts }.size
                if (lost > 0) lines.add("! $lost of your current folder sort choices will be removed")
                changes += inc.folderSorts.size
            } else {
                if (add.isNotEmpty()) lines.add("+ ${add.size} folder sort choices added")
                if (same > 0) lines.add("= $same folder sort choices are kept")
                changes += add.size
            }
        }
        if (BackupPart.QUICK in parts && inc.quick != null) {
            if (replace || cur.quick == null) {
                lines.add("+ Quick access layout restored")
                changes += 1
            } else {
                lines.add("= Your quick access layout is kept")
            }
        }
        if (BackupPart.SETTINGS in parts && inc.settings != null) {
            lines.add("+ Settings and view options restored")
            lines.add("! Your current settings will be overwritten")
            changes += 1
        }
        if (lines.isEmpty()) lines.add("= Nothing to restore from the parts you picked")
        return RestorePlan(lines, changes)
    }

    private fun applyData(prefs: Prefs, inc: BackupData, parts: Set<BackupPart>, replace: Boolean) {
        val cur = read(prefs, allParts)
        if (BackupPart.SETTINGS in parts && inc.settings != null) {
            prefs.writeSettingValues(inc.settings, clearOthers = replace)
        }
        if (BackupPart.FAVORITES in parts && inc.favorites != null) {
            prefs.favorites = if (replace) inc.favorites.distinct()
            else ((cur.favorites ?: emptyList()) + inc.favorites).distinct()
        }
        if (BackupPart.OPEN_WITH in parts && inc.openWith != null) {
            prefs.openDefaults = if (replace) inc.openWith else inc.openWith + (cur.openWith ?: emptyMap())
        }
        if (BackupPart.FOLDER_SORTS in parts && inc.folderSorts != null) {
            val merged: Map<String, SortSpec> =
                if (replace) inc.folderSorts else inc.folderSorts + (cur.folderSorts ?: emptyMap())
            prefs.locationSorts = sortSpecsToText(merged)
        }
        if (BackupPart.QUICK in parts) {
            if (replace) prefs.quickConfig = inc.quick
            else if (inc.quick != null && cur.quick == null) prefs.quickConfig = inc.quick
        }
    }

    /**
     * All or nothing: the current state is kept first, and put back if anything goes wrong.
     * Returns the previous state, which is what Undo uses. A Replace also leaves a safety file.
     */
    fun restore(
        context: Context,
        prefs: Prefs,
        inc: BackupData,
        parts: Set<BackupPart>,
        replace: Boolean,
        appVersion: String
    ): BackupData {
        val before = read(prefs, allParts)
        if (replace) saveSafetyCopy(context, before, appVersion)
        try {
            applyData(prefs, inc, parts, replace)
        } catch (e: Exception) {
            try {
                applyData(prefs, before, allParts, true)
            } catch (e2: Exception) {
            }
            throw BackupError("Restore failed. Nothing was changed.")
        }
        return before
    }

    /** Puts a kept state back exactly (the Undo button). */
    fun undo(prefs: Prefs, before: BackupData) {
        applyData(prefs, before, allParts, true)
    }

    private fun saveSafetyCopy(context: Context, before: BackupData, appVersion: String) {
        try {
            val dir = File(context.filesDir, "safety-backups")
            dir.mkdirs()
            File(dir, "versafiles-before-restore-${stamp()}.json")
                .writeText(toJson(before, appVersion, System.currentTimeMillis()), Charsets.UTF_8)
            dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        } catch (e2: Exception) {
        }
    }

    // ---------- automatic backups ----------

    /** Runs a scheduled backup when one is due. Called when the app starts. */
    fun runAutoIfDue(context: Context, prefs: Prefs, appVersion: String, force: Boolean = false) {
        val mode = prefs.autoMode
        if (mode == 0 && !force) return
        val interval = if (mode == 2) 7L * 24 * 3600 * 1000 else 24L * 3600 * 1000
        val now = System.currentTimeMillis()
        if (!force && now - prefs.autoLast < interval) return
        try {
            val data = read(prefs, allParts)
            val hash = fingerprint(data)
            if (!force && hash == prefs.autoHash) return
            val dir = File(prefs.autoDir)
            if (!dir.exists() && !dir.mkdirs()) throw BackupError("The folder can't be used.")
            val out = File(dir, "versafiles-auto-${stamp()}.json")
            out.writeText(toJson(data, appVersion, now), Charsets.UTF_8)
            val old = dir.listFiles { f -> f.isFile && f.name.startsWith("versafiles-auto-") && f.name.endsWith(".json") }
                ?.sortedByDescending { it.lastModified() } ?: emptyList()
            old.drop(prefs.autoKeep.coerceAtLeast(1)).forEach { it.delete() }
            prefs.autoLast = now
            prefs.autoHash = hash
            prefs.autoFail = ""
        } catch (e: Exception) {
            prefs.autoFail = "Automatic backup failed. Check the folder."
        }
    }

    // ---------- the "last backup" line ----------

    fun lastText(prefs: Prefs): String {
        val t = maxOf(prefs.lastBackup, prefs.autoLast)
        if (t <= 0L) return "Last backup: never"
        val cal = java.util.Calendar.getInstance()
        val today = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        cal.timeInMillis = t
        val day = cal.get(java.util.Calendar.DAY_OF_YEAR) to cal.get(java.util.Calendar.YEAR)
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
        return when {
            day == today -> "Last backup: today, $time"
            day.second == today.second && day.first == today.first - 1 -> "Last backup: yesterday, $time"
            else -> "Last backup: " + SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(t))
        }
    }
}
