package com.edjo.reminder

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import java.util.concurrent.TimeUnit

/** One app the phone would be better off without, as a suggestion he confirms himself. */
data class AppSuggestion(
    val packageName: String,
    val label: String,
    val sizeBytes: Long,
    val lastUsedDays: Int
)

data class StorageReport(
    val totalBytes: Long,
    val freeBytes: Long,
    val bigApps: List<AppSuggestion>,
    val unusedApps: List<AppSuggestion>,
    val usageAccess: Boolean,
    val note: String
)

/**
 * What is eating the phone. Android does not let one app delete or disable another, so this
 * only measures and suggests: every action ends on the system's own app page, where he confirms.
 */
object StorageAdvisor {
    private const val UNUSED_AFTER_DAYS = 30

    fun hasUsageAccess(ctx: Context): Boolean = runCatching {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    fun report(ctx: Context): StorageReport {
        val stats: Pair<Long, Long> = runCatching {
            val stat = android.os.StatFs(Environment.getDataDirectory().path)
            val total = stat.blockCountLong * stat.blockSizeLong
            val free = stat.availableBlocksLong * stat.blockSizeLong
            total to free
        }.getOrDefault(0L to 0L)

        val usageAccess = hasUsageAccess(ctx)
        val pm = ctx.packageManager
        val self = ctx.packageName

        val installed = runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { it.packageName != self }
        }.getOrDefault(emptyList())

        val sizes = mutableMapOf<String, Long>()
        if (usageAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ssm = ctx.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            installed.forEach { app ->
                runCatching {
                    val s = ssm.queryStatsForPackage(
                        StorageManager.UUID_DEFAULT, app.packageName, Process.myUserHandle()
                    )
                    sizes[app.packageName] = s.appBytes + s.dataBytes + s.cacheBytes
                }
            }
        }

        val lastUsed = mutableMapOf<String, Long>()
        if (usageAccess) {
            val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            runCatching {
                usm.queryUsageStats(UsageStatsManager.INTERVAL_MONTHLY, now - TimeUnit.DAYS.toMillis(60), now)
                    ?.forEach { st ->
                        val prev = lastUsed[st.packageName] ?: 0L
                        if (st.lastTimeUsed > prev) lastUsed[st.packageName] = st.lastTimeUsed
                    }
            }
        }

        val big = sizes.entries
            .sortedByDescending { it.value }
            .take(8)
            .map { (pkg, bytes) ->
                AppSuggestion(pkg, labelOf(pm, pkg), bytes, daysSince(lastUsed[pkg]))
            }

        val unused = if (!usageAccess) emptyList() else installed.mapNotNull { app ->
            val used = lastUsed[app.packageName]
            if (used == null || daysSince(used) >= UNUSED_AFTER_DAYS) {
                AppSuggestion(app.packageName, labelOf(pm, app.packageName), sizes[app.packageName] ?: 0L, daysSince(used))
            } else null
        }.sortedByDescending { it.sizeBytes }.take(10)

        val note = when {
            !usageAccess -> "عشان أقدر أقولك أنهي تطبيقات كبيرة ومش مستخدمة، محتاج إذن «الوصول للاستخدام». من غيره هشوف بس مساحة التليفون."
            big.isEmpty() && unused.isEmpty() -> "مفيش تطبيقات تستاهل تنبيه دلوقتي."
            else -> "التطبيق مش بيمسح حاجة لوحده — كل تطبيق بتدوس عليه بيفتح صفحته في إعدادات أندرويد وانت اللي تأكد."
        }

        return StorageReport(stats.first, stats.second, big, unused, usageAccess, note)
    }

    private fun labelOf(pm: PackageManager, pkg: String): String = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun daysSince(ts: Long?): Int {
        if (ts == null || ts <= 0L) return -1
        return TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - ts).toInt()
    }

    /** The system's own app page: uninstall/disable happens there, with his confirmation. */
    fun openAppSettings(ctx: Context, packageName: String) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openUsageAccessSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun humanSize(bytes: Long): String {
        if (bytes <= 0) return "—"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var i = 0
        while (value >= 1024 && i < units.lastIndex) {
            value /= 1024; i++
        }
        return String.format("%.1f %s", value, units[i])
    }

    fun unusedThresholdDays(): Int = UNUSED_AFTER_DAYS

    fun primaryStorageSizeOf(ctx: Context): Long = runCatching {
        val stat = android.os.StatFs(Environment.getDataDirectory().path)
        stat.blockCountLong * stat.blockSizeLong
    }.getOrDefault(0L)

    fun downloadsFolder(): String = Environment.DIRECTORY_DOWNLOADS
}
