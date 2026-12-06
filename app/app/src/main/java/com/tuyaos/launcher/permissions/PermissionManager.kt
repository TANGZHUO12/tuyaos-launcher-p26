package com.tuyaos.launcher.permissions

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.FileProvider
import com.tuyaos.launcher.admin.TuyaAdminReceiver
import java.io.File

data class PermissionItemStatus(
    val id: String,
    val title: String,
    val subtitle: String,
    val granted: Boolean,
    val required: Boolean,
    val actionLabel: String,
    /** true = 行尾渲染成开关样式（开关状态就是系统权限状态，点按跳到系统页切换） */
    val showAsSwitch: Boolean = false
)

data class PermissionSummary(val items: List<PermissionItemStatus>) {
    val missingRequiredCount: Int get() = items.count { it.required && !it.granted }
    val allGranted: Boolean get() = items.all { it.granted }
}

class PermissionManager(private val context: Context) {

    fun inspect(): PermissionSummary {
        val allFiles = isAllFilesAccessGranted()
        val installApk = canRequestPackageInstalls()
        val notificationAccess = isNotificationListenerEnabled()
        val usageStats = isUsageStatsGranted()
        val defaultHome = isDefaultLauncher()
        val battery = isIgnoringBatteryOptimizations()
        val deviceAdmin = isDeviceAdminActive()

        val items = listOf(
            PermissionItemStatus(
                id = ID_ALL_FILES,
                title = "所有文件访问权限",
                subtitle = "用于 /TuyaOS/Desktop 桌面文件、内置访达全盘浏览与 U 盘读取",
                granted = allFiles,
                required = true,
                actionLabel = if (allFiles) "已授权" else "去授权"
            ),
            PermissionItemStatus(
                id = ID_INSTALL_APK,
                title = "允许访达直接安装 APK",
                subtitle = "开启后，在访达或桌面点按 APK 文件即可调起系统安装器（安装前系统仍会向你确认）",
                granted = installApk,
                required = false,
                actionLabel = if (installApk) "已允许" else "未开启",
                showAsSwitch = true
            ),
            PermissionItemStatus(
                id = ID_NOTIFICATION_LISTENER,
                title = "通知使用权（右上角通知）",
                subtitle = "在桌面右上角弹出系统通知，向右滑动即可消除",
                granted = notificationAccess,
                required = false,
                actionLabel = if (notificationAccess) "已授权" else "去授权"
            ),
            PermissionItemStatus(
                id = ID_USAGE_STATS,
                title = "使用情况访问权限（左侧最近访问栏）",
                subtitle = "读取系统近期使用记录，让左侧最近访问栏实时同步你打开过的应用",
                granted = usageStats,
                required = false,
                actionLabel = if (usageStats) "已授权" else "去授权"
            ),
            PermissionItemStatus(
                id = ID_DEFAULT_HOME,
                title = "设为默认主屏幕",
                subtitle = "按 Home 时始终返回涂鸦OS桌面（随时可切回原生桌面）",
                granted = defaultHome,
                required = false,
                actionLabel = if (defaultHome) "当前默认" else "去设置"
            ),
            PermissionItemStatus(
                id = ID_DEVICE_ADMIN,
                title = "设备管理器（顶条「轻触锁屏」）",
                subtitle = "开启后，双击顶条上的「轻触锁屏」即可关闭屏幕；只使用「强制锁屏」一项权限",
                granted = deviceAdmin,
                required = false,
                actionLabel = if (deviceAdmin) "已开启" else "去开启"
            ),
            PermissionItemStatus(
                id = ID_BATTERY,
                title = "忽略电池优化",
                subtitle = "让涂鸦OS 作为桌面在后台长期稳定运行，右上角通知服务不掉线",
                granted = battery,
                required = false,
                actionLabel = if (battery) "已豁免" else "去设置"
            )
        )

        return PermissionSummary(items = items)
    }

    fun openSettingFor(id: String) {
        val intent = when (id) {
            ID_ALL_FILES -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                }
            }
            ID_INSTALL_APK -> Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
            ID_NOTIFICATION_LISTENER -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            ID_USAGE_STATS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            ID_DEFAULT_HOME -> Intent(Settings.ACTION_HOME_SETTINGS)
            ID_DEVICE_ADMIN -> Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(
                    DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                    ComponentName(context, TuyaAdminReceiver::class.java)
                )
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "启用后，顶条的「轻触锁屏」才能双击关闭屏幕。涂鸦OS 只使用「强制锁屏」这一项权限。"
                )
            }
            ID_BATTERY -> Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            else -> Intent(Settings.ACTION_SETTINGS)
        }
        // 系统的「启用设备管理器」页（DeviceAdminAdd）明确拒绝以新任务方式启动
        // （会打日志 Cannot start ADD_DEVICE_ADMIN as a new task 并自动关闭），
        // 所以这一项不加 NEW_TASK，从 Activity 上下文启动。
        if (id != ID_DEVICE_ADMIN) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(intent) }.onFailure {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    /** 随时切换回 P26 原生安卓启动器桌面 */
    fun switchToStockLauncher(): Boolean {
        val pm = context.packageManager
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val candidates = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.packageName != context.packageName }

        // 优先 P26 原生 Launcher3 (com.android.launcher3)
        val stock = candidates.firstOrNull { it.activityInfo.packageName == "com.android.launcher3" }
            ?: candidates.firstOrNull()

        if (stock != null) {
            val launch = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                component = ComponentName(stock.activityInfo.packageName, stock.activityInfo.name)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            }
            if (runCatching { context.startActivity(launch) }.isSuccess) return true
        }
        // 回退到系统默认主屏幕选择器
        openSettingFor(ID_DEFAULT_HOME)
        return false
    }

    fun openAppDetails(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun isAllFilesAccessGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true

    fun canRequestPackageInstalls(): Boolean = runCatching {
        context.packageManager.canRequestPackageInstalls()
    }.getOrDefault(false)

    /** 调起系统安装器安装这个 APK（需先在设置里打开「允许访达直接安装 APK」） */
    fun installApk(file: File): Boolean {
        if (!file.exists() || !canRequestPackageInstalls()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.recoverCatching {
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.isSuccess
    }

    fun isNotificationListenerEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.contains(context.packageName, ignoreCase = true)
    }

    fun isUsageStatsGranted(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isDefaultLauncher(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val res = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return res?.activityInfo?.packageName == context.packageName
    }

    /** 「轻触锁屏」用的设备管理器是否已启用 */
    fun isDeviceAdminActive(): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return@runCatching false
        dpm.isAdminActive(ComponentName(context, TuyaAdminReceiver::class.java))
    }.getOrDefault(false)

    fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    companion object {
        const val ID_ALL_FILES = "all_files"
        const val ID_INSTALL_APK = "install_apk"
        const val ID_NOTIFICATION_LISTENER = "notification_listener"
        const val ID_USAGE_STATS = "usage_stats"
        const val ID_DEFAULT_HOME = "default_home"
        const val ID_DEVICE_ADMIN = "device_admin"
        const val ID_BATTERY = "battery"
    }
}
