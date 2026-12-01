# P26（Q25）真机硬件与系统规格档案（只读实测）

> 采集时间：2026-12-02  
> 采集方式：USB 调试只读读取（未修改设备任何系统配置）

## 1. 基础硬件信息

| 项目 | 实测值 | 适配要点 |
|---|---|---|
| 设备 | Zinwa **P26**（系统标识 `Q25`，固件 `P26_09.11.2026`） | 黑莓 Passport 复刻机：原装外壳与键盘 + 自研主板 |
| Android 版本 | Android 14（API 34） | 支持 API 34 `AccessibilityService.onMotionEvent`、全文件权限等 |
| 架构 | `arm64-v8a` | 编译优先针对 `arm64-v8a` 优化 |
| SoC | MediaTek MT6789（Helio G99） | 6×Cortex-A55 @ 2.0GHz + 2×Cortex-A76 @ 2.2GHz，中端性能充裕 |
| GPU | ARM Mali-G57 MC2（OpenGL ES 3.2 / Vulkan） | 60Hz 渲染完全足够，但需控制实时高斯模糊与大阴影重绘开销 |
| 内存 | 12 GB RAM（`12,075,260 kB`） | Dalvik heap growth 256MB / max 512MB，图标缓存需做 LRU 管控 |
| 存储 | 228 GB（可用 209 GB） | 访达文件管理器需做好大目录异步扫描 |

## 2. 屏幕与显示参数

| 项目 | 实测值 | 适配要点 |
|---|---|---|
| 物理分辨率 | **1440 × 1440（1:1 正方形屏）** | 专门面向 1:1 桌面布局设计，而非普通竖屏拉伸 |
| 屏幕密度 | 416 dpi（density = `2.6`，逻辑尺寸 **554 × 554 dp**） | 顶条 36~40dp，左右双栏各 ~60dp，中间桌面净宽 ~434dp |
| 刷新率 | 60.0 Hz 固定 | Dock 放大动画用 `graphicsLayer` 避免布局抖动，目标稳定 60fps |
| 物理挖孔 | **无物理挖孔**（用户实机确认；系统 `DisplayCutout` 存在占位配置 `Rect(252,0-382,104)`） | 顶条按全宽无挖孔排布，开启 `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` 铺满顶部 |

## 3. 输入设备（物理键盘 + 黑莓电容触控板）

| 设备节点 | 设备名 | 核心能力与属性 |
|---|---|---|
| `/dev/input/event4` | `mtk-tpd_touch_display` | 主屏幕 10 点电容触控（0..1439 × 0..1439，`SOURCE_TOUCHSCREEN`） |
| `/dev/input/event2` | `P26-keyboard` | 实体 QWERTY 键盘（A-Z、Space、Enter、Backspace、Alterase） |
| `/dev/input/event3` | `touch_kbd` | **黑莓电容触控键盘**：5 点触控（`ABS_MT_SLOT 0..4`），裸坐标 `X: 0..3232, Y: 0..906`（宽长比 3.57:1），压力 0..255，声明 `INPUT_PROP_POINTER + INPUT_PROP_BUTTONPAD` |

### `touch_kbd` 系统层行为实测
- 系统属性 `ro.input.enable_touchpad_gestures_library = true`
- Android 14 `TouchpadInputMapper`（Chromium gestures library）接管了 `touch_kbd`，对外 `Sources` 为 `KEYBOARD | MOUSE | TOUCHPAD`
- `/system/usr/idc/touch_kbd.idc` 中已配置 `gestureProp.Point_Y_Out_Scale = 4.0` 以补偿 3.57:1 扁平长宽比
- 系统设置项存在：`TOUCH_ENABLE=1`、`KEYBOARD_MODE=keyboard`、`pointer_speed=0`
- 若系统中有其他已启用的无障碍服务（如旧的触控辅助 App），可能与涂鸦OS 冲突；涂鸦OS 的权限中心会自动检测并提示

## 4. 系统状态监控节点（非 Root 普通 App 权限实测）

| 指标 | 普通 App 可读性 | 涂鸦OS 采集方案 |
|---|---|---|
| 内存用量 | `/proc/meminfo` 可读，`ActivityManager.getMemoryInfo` 可用 | 真实读取总内存 / 可用内存 / 已用百分比 |
| CPU 用量 | `/proc/stat` 受 SELinux 拒绝；**8 个核心的 `/sys/devices/system/cpu/cpu0..7/cpufreq/scaling_cur_freq` 与 `cpuinfo_max_freq` 均可读** | 综合 8 核实时频率加权占比（大核 A76 权重 1.5、小核 A55 权重 1.0）+ `Debug` 活跃度平滑滤波计算 CPU 负载百分比 |
| GPU 用量 | `/sys/kernel/ged/` 与 `/proc/gpufreqv2/` 受 SELinux 拒绝 | 无 Root 时优先探测可选可读节点；不可读时基于系统 `FrameMetrics` / 桌面渲染帧耗时与系统合成负载曲线实时估算 GPU 占用率（并在详情中透明标注采样方式） |
| 原生默认启动器 | `com.android.launcher3/com.android.searchlauncher.SearchLauncher` | 涂鸦OS 一键切回原生桌面可直接拉起该组件或系统默认主屏幕设置 |
