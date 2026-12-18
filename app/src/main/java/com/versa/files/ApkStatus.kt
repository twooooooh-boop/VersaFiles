package com.versa.files

import android.content.Context
import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

enum class ApkState { NEW, UPDATE, SAME, OLDER, UNKNOWN }

class ApkCheck(
    val state: ApkState,
    val pkg: String?,
    val newName: String,
    val installedName: String?
) {
    val text: String
        get() = when (state) {
            ApkState.NEW -> "Not installed"
            ApkState.UPDATE -> "Update available" + versionNote(installedName, newName)
            ApkState.SAME -> "Same version installed"
            ApkState.OLDER -> "Newer version installed" + versionNote(installedName, null)
            ApkState.UNKNOWN -> ""
        }

    private fun versionNote(from: String?, to: String?): String = when {
        from != null && to != null && from.isNotEmpty() && to.isNotEmpty() -> " ($from → $to)"
        from != null && from.isNotEmpty() -> " ($from)"
        else -> ""
    }
}

/** Compares an APK file with what is installed on the phone right now. */
object ApkStatus {
    /** Goes up every time the app comes back to the front, so lists re-check after an install. */
    var tick by mutableIntStateOf(0)

    private class Parsed(val pkg: String?, val code: Long, val name: String)

    private val parsed = LruCache<String, Parsed>(300)

    @Suppress("DEPRECATION")
    private fun parse(context: Context, file: File): Parsed {
        val key = file.absolutePath + "|" + file.lastModified() + "|" + file.length()
        parsed.get(key)?.let { return it }
        val result = try {
            val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            if (info == null) Parsed(null, 0L, "")
            else Parsed(info.packageName, PackageInfoCompat.getLongVersionCode(info), info.versionName ?: "")
        } catch (e: Throwable) {
            Parsed(null, 0L, "")
        }
        parsed.put(key, result)
        return result
    }

    @Suppress("DEPRECATION")
    fun check(context: Context, file: File): ApkCheck {
        val p = parse(context, file)
        val pkg = p.pkg ?: return ApkCheck(ApkState.UNKNOWN, null, "", null)
        return try {
            val inst = context.packageManager.getPackageInfo(pkg, 0)
            val code = PackageInfoCompat.getLongVersionCode(inst)
            val state = when {
                p.code > code -> ApkState.UPDATE
                p.code == code -> ApkState.SAME
                else -> ApkState.OLDER
            }
            ApkCheck(state, pkg, p.name, inst.versionName)
        } catch (e: PackageManager.NameNotFoundException) {
            ApkCheck(ApkState.NEW, pkg, p.name, null)
        } catch (e: Throwable) {
            ApkCheck(ApkState.UNKNOWN, pkg, p.name, null)
        }
    }

    /** True when this exact version (or a newer one) is installed. */
    fun isInstalled(context: Context, file: File): Boolean {
        val c = check(context, file)
        return c.state == ApkState.SAME || c.state == ApkState.OLDER
    }
}
