package com.versa.files

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.storage.StorageManager
import androidx.compose.runtime.Immutable
import java.io.File

@Immutable
data class AppInfo(
    val pkg: String,
    val label: String,
    val version: String,
    val apkPath: String,
    val splits: List<String>,
    val size: Long,
    val system: Boolean,
    val installTime: Long = 0L,
    val updateTime: Long = 0L
)

/** Cache and data sizes need Usage access, so they are loaded on their own after the list. */
@Immutable
class AppStats(val data: Long, val cache: Long, val total: Long)

enum class AppSort(val label: String, val needsStats: Boolean = false) {
    NAME("Name"),
    INSTALLED("Date installed"),
    UPDATED("Last updated"),
    SIZE("App size"),
    DATA("Data size", true),
    CACHE("Cache size", true),
    TOTAL("Total size", true)
}

object AppsRepo {
    @Suppress("DEPRECATION")
    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = ops.checkOpNoThrow("android:get_usage_stats", Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Data (without cache), cache and total size per package; apps that refuse are left out. */
    fun stats(context: Context, pkgs: List<String>): Map<String, AppStats> {
        val ssm = context.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager
            ?: return emptyMap()
        val user = Process.myUserHandle()
        val out = HashMap<String, AppStats>()
        for (p in pkgs) {
            try {
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, p, user)
                val data = (s.dataBytes - s.cacheBytes).coerceAtLeast(0L)
                out[p] = AppStats(data, s.cacheBytes, s.appBytes + s.dataBytes)
            } catch (e: Exception) {
            }
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun list(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val out = ArrayList<AppInfo>()
        for (pi in pm.getInstalledPackages(0)) {
            val ai = pi.applicationInfo ?: continue
            val src = ai.sourceDir ?: continue
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            val label = try {
                pm.getApplicationLabel(ai).toString()
            } catch (e: Exception) {
                pi.packageName
            }
            val splits = ai.splitSourceDirs?.toList() ?: emptyList()
            val size = File(src).length() + splits.sumOf { File(it).length() }
            out.add(
                AppInfo(
                    pi.packageName, label, pi.versionName ?: "", src, splits, size, isSystem,
                    pi.firstInstallTime, pi.lastUpdateTime
                )
            )
        }
        return out.sortedBy { it.label.lowercase() }
    }
}
