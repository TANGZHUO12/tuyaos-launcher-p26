package com.tuyaos.launcher.admin

import android.app.admin.DeviceAdminReceiver

/**
 * 只用于顶条「轻触锁屏」的设备管理器组件：只声明 force-lock 一项权限，
 * 不做任何其它设备管理操作（不擦除、不改密码、不下发策略）。
 */
class TuyaAdminReceiver : DeviceAdminReceiver()
