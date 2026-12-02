# 涂鸦OS · 项目总览

> 为 **Zinwa P26**（黑莓 Passport 复刻机：1440×1440 正方形屏 + 电容触控实体键盘，Android 14）定制的 macOS 级桌面单 App 启动器。
> 应用 ID：`com.tuyaos.launcher`　当前版本：`1.4.0-p26`

---

## 架构

```
com.tuyaos.launcher
├── data/                      数据与系统层
│   ├── TuyaSettings           配置（灵敏度、壁纸、Dock、分组、桌面快捷方式）
│   ├── AppRepository          已安装应用、启动
│   ├── TombstoneRepository    左侧「最近访问」栏（UsageStats + UsageEvents + 启动记录融合，2 秒轮询）
│   ├── DesktopRepository      真实文件桌面（/storage/emulated/0/TuyaOS/Desktop，支持复制/移动/新建 MD&TXT）
│   ├── WallpaperRepository    内置 + 自定义壁纸
│   ├── SystemStatsMonitor     CPU / GPU / RAM / 信号 / 电量
│   └── TuyaNotificationService 通知监听（右上角横幅）
├── input/                     触控键盘引擎
│   ├── TuyaInputService       无障碍服务：双击空格回桌面、事件分发、手势注入
│   ├── TouchpadGestureEngine  状态机：光标移动、两指滑动、点击/长按/拖动/缩放
│   ├── OneEuroFilter          1€ 自适应滤波（压抖动、不拖尾）
│   └── CursorOverlayController 涂鸦光标层 + 点击水波纹
├── permissions/
│   └── PermissionManager      6 项权限巡检、冲突服务检测、切回原生桌面
└── ui/
    ├── MainActivity           组装、壁纸、浮窗路由（左最近访问 | 中文件桌面 | 右 Dock）
    └── components/            TopMenuBar · LeftDockBar(右侧Dock) · RightTombstoneBar(左侧最近访问) · DesktopCanvas
                               AppDrawerOverlay · FinderOverlay · TextPreviewEditorOverlay · TuyaSketchDialog
                               SettingsOverlay · NotificationOverlay
```

---

## 触控键盘方案演进

这一块走了几条弯路，记录下来避免重蹈覆辙。

### 1. 系统键盘模式是前提
P26 固件把触控键盘（`touch_kbd`）交给 Android 14 的 `TouchpadInputMapper` 处理，有两种模式：

| 模式 | 行为 |
|---|---|
| **键盘模式**（默认） | 触控板等同方向键，光标一格一格跳 |
| **鼠标模式** | 触控板等同鼠标，产生连续相对位移 |

切换入口：**系统设置 → 键盘功能切换 → 键盘模式**。该开关属于固件，应用无法代切（`settings put` 需要 shell 权限），所以只在涂鸦OS 设置里做文字引导。

### 2. 鼠标模式下的数据
系统以约 110Hz 发出 `ACTION_HOVER_MOVE` 事件，有效载荷是 `AXIS_RELATIVE_X / AXIS_RELATIVE_Y`（每帧相对位移，已经过系统自带的 Chromium 加速曲线）。

**不要用** `event.x / event.y`：那是系统指针的绝对坐标，顶到屏幕边缘后就不再变化，会丢失所有继续滑动的位移。

### 3. 放弃的方案
- **边缘分区翻页**（左缘 13% 竖滑、下缘 18% 横滑）：需要手指在键盘上的物理坐标。鼠标模式下系统不提供此信息，只有 root 读 `/proc/q20_switch_key_mouse` 才能拿到。改为**两指滑动 = 中央安全区滑动**。
- **打字防误触窗口**（按键后 260ms 丢弃触控板事件）：P26 的触控板就是键盘本身，滑动时指腹压到键帽会触发，导致大量事件被丢弃。**已删除**。
- **叠加自定义加速曲线**：系统已经加速过一次，再叠一层会导致匀速滑有快有慢。**已删除**，只乘用户倍率。

### 4. 当前参数（P26 真机实测）
| 参数 | 值 | 说明 |
|---|---|---|
| 箭头移动速度 | **2.5x** | 基准值 |
| 上下滑动灵敏度 | **0.7x** | 基准值 |
| 1€ 滤波 X | minCutoff 1.2 / beta 0.9 | |
| 1€ 滤波 Y | minCutoff 0.8 / beta 0.5 | |
| 起手补偿 | 1.6x | 补回系统判定"滑动 vs 误触"时吃掉的起手量 |

**使用要点**：在键盘上滑动时要**很轻**。用力压键帽会被系统判定为按键，造成光标不灵敏、卡顿或跑偏。

---

## 两指滑动的安全区

注入的触屏滑动严格锚定在屏幕中央 `[24%, 76%]`，目的是避开：
- 顶部下拉通知 / 控制中心
- 底部上拉多任务 / 导航栏
- 左右边缘侧滑返回

光标悬停在右上角通知卡片上时，两指右滑改为直接消除该通知。

---

## 已知限制

- 拿不到手指在键盘上的物理位置，所以没有"边缘"概念
- 点击 / 长按 / 缩放依赖固件把双指动作转换为 `BUTTON_SECONDARY` / `CLASSIFICATION_PINCH` 等鼠标事件
- GPU 占用为估算值（MTK 的 `/sys/kernel/ged/` 对普通应用不可读）
- 无障碍通道的 `FLAG_SEND_MOTION_EVENTS` 在此 ROM 上需同时声明触摸探索才会被系统启用；实际走的是 `motionEventSources` 这条路
- 输入法弹出时启动器自身会避让，但无法约束第三方输入法窗口位置

---

## 目录

```
.
├── app/                  Android 工程（Gradle 9.8.2 · AGP 9.4.1 · Kotlin 2.4.21 · Compose BOM 2024.12.01）
├── assets/processed/     编译用贴图（壁纸、图标、光标）
├── docs/                 本文档 · P26 硬件档案 · 开发日志
└── scripts/              贴图处理脚本（LibTV 原图 → 裁剪 / 缩放 / 热点校准）
```

## 相关文档
- [P26 硬件与系统档案](P26_HARDWARE_PROFILE.md)
- [开发日志](DEV_LOG.md)
