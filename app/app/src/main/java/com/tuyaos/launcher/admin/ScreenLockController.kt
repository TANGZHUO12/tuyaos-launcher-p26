package com.tuyaos.launcher.admin

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * 「轻触锁屏」的落地方案：设备管理器 + lockNow()。
 * 这是普通应用唯一可行的锁屏方式（无障碍的 GLOBAL_ACTION_LOCK_SCREEN 需要开无障碍服务，
 * 而涂鸦OS 是纯触屏零无障碍的）。只在用户主动打开「轻触锁屏」开关并双击时才用到。
 */
class ScreenLockController(private val context: Context) {

    private val dpm: DevicePolicyManager? =
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
    private val admin = ComponentName(context, TuyaAdminReceiver::class.java)

    fun isSupported(): Boolean = dpm != null

    fun isAdminActive(): Boolean = runCatching { dpm?.isAdminActive(admin) == true }.getOrDefault(false)

    /** 已启用设备管理器就直接锁屏并返回 true；否则返回 false，由调用方引导用户去启用 */
    fun lockNow(): Boolean {
        val manager = dpm ?: return false
        if (!isAdminActive()) return false
        return runCatching { manager.lockNow(); true }.getOrDefault(false)
    }

    /** 跳到系统的设备管理器启用页 */
    fun requestAdmin(): Boolean = runCatching {
        context.startActivity(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "启用后，顶条的「轻触锁屏」才能双击关闭屏幕。涂鸦OS 只使用「强制锁屏」这一项权限。"
                )
                // 不能加 FLAG_ACTIVITY_NEW_TASK：系统的 DeviceAdminAdd 会拒绝并立刻关闭
            }
        )
        true
    }.getOrDefault(false)
}
