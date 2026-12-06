# 涂鸦OS · 项目总览

> 为 **Zinwa P26**（黑莓 Passport 复刻机：1440×1440 正方形屏 + 实体键盘，Android 14）定制的 macOS 级桌面单 App 启动器。
> 应用 ID：`com.tuyaos.launcher`　当前版本：`1.53-p26`（versionCode 26）

---

## 架构

```
com.tuyaos.launcher
├── data/                          数据与系统层
│   ├── TuyaSettings               配置（壁纸、主题、Dock、分组、桌面排序）+ 版本化迁移（更新契约）
│   ├── SettingsBackup             设置 + 备忘录的备份导出 / 导入
│   ├── AppRepository              已安装应用、启动
│   ├── TombstoneRepository        左侧「最近访问」栏（UsageStats + UsageEvents + 启动记录融合，2 秒轮询）
│   ├── DesktopRepository          真实文件桌面（/TuyaOS/Desktop，U 盘条目，旧目录自动归并）
│   ├── UsbDriveRepository         U 盘即插即用（StorageManager 卷枚举 + 挂载广播 + 轮询）
│   ├── FileTypes                  文件类型 → 打开方式分流（文本 / PDF / 图片 / APK）
│   ├── NotesRepository            内置备忘录（files/Notes/*.txt，原子写）
│   ├── PdfPageRenderer            只读 PDF 渲染（系统 PdfRenderer，单线程 + LRU 位图缓存）
│   ├── ImageLoader                图片解码（系统 ImageDecoder，含缩略图缓存）
│   ├── WallpaperRepository        内置 + 自定义壁纸
│   ├── SystemStatsMonitor         CPU / GPU / RAM / 信号 / 电量
│   └── TuyaNotificationService    通知监听（右上角横幅）
├── permissions/
│   └── PermissionManager          权限巡检、跳转、APK 安装、切回原生桌面
├── split/
│   └── CurtainActivity            「APP 竖屏」帘幕页：把名单里的应用相邻拉进左右分屏，自己显示帘幕壁纸
└── ui/
    ├── MainActivity               组装、壁纸、U 盘监听、文件分流、浮窗路由
    └── components/                TopMenuBar · LeftSideColumn(左栏两段) · LeftDockBar(右侧Dock) · DesktopCanvas
                                   AppDrawerOverlay · FinderOverlay · NotesOverlay · TextPreviewEditorOverlay
                                   PdfViewerOverlay · ImageViewerOverlay · TuyaFloatingWindow · TuyaSketchDialog
                                   SettingsOverlay · NotificationOverlay · CurtainScreen / DesktopWallpaper
```

**零无障碍、零后台输入服务**：v1.5.0 起桌面为纯触屏操作，`input/` 包（触控板引擎、虚拟光标、双击空格）已整体移除，Manifest 里不再声明任何无障碍服务。

---

## 桌面布局

```
┌────────────────────────────── 顶条 36dp ──────────────────────────────┐
│ 工作生活  │                                          │ 应用             │
│ (1 份高)  │                                          │ 访达             │
│  备忘录   │            文件桌面（4 列网格）            │ ───             │
│──────────│   第 1 格：U 盘（插入时才有）                │ 常用应用 ×4~7   │
│ 最近访问  │   其后：真实文件 / 文件夹，按类型显示图标     │ (背板随数量自适应) │
│ (4 份高)  │   底部：+ 文件夹 / + 文档 / 从访达添加       │                  │
└──────────┴──────────────────────────────────────────┴──────────────────┘
```

- 左栏上:下 ≈ 1:4（`weight(1f)` / `weight(4f)`）。
- 右侧 Dock 的背板只包住内容：`Surface` 不撑满列高，内容超高时栏内滚动，所以 4 / 5 / 6 / 7 个都不会在底部留空。
- 桌面排序按条目 id（真实路径）保存；U 盘是动态条目，固定排第一格、不参与排序，插拔不会打乱已有文件。

---

## APP 竖屏（左右分屏 + 帘幕）

背景：方屏上微信小程序页面在 1440×1440 的方形窗口里加载失败，在竖长条窗口里才正常。这台 ROM 没有自由窗口，启动器也没有把别的应用摆成任意矩形的权限，能做的是让它进入系统左右分屏、得到一个 707×1440 的竖长条窗口。

机制（不需要任何权限，也不用无障碍服务）：
- Android 12L+ 允许一个**全屏的普通 Activity** 用 `FLAG_ACTIVITY_LAUNCH_ADJACENT | FLAG_ACTIVITY_NEW_TASK` 把另一个应用拉到旁边、自己进入左右分屏。
- HOME 类型的任务不能当分屏的一侧，所以由启动器自己的普通 Activity `CurtainActivity`（帘幕页）当调用方：桌面点名单里的应用 → 打开帘幕页 → 帘幕页把应用相邻拉起 → 「应用 | 帘幕」。
- 应用位置：左（**默认**，单步：帘幕页把应用相邻拉起，帘幕在右）；右（两步：帘幕页先把自己的第二页相邻拉到左侧，再由第二页把应用相邻拉起，应用落到右侧叠在第一页上，第一页随即自己关闭）。
- 成败判断一律用 `Activity.isInMultiWindowMode()` 实时查询，不依赖 `onMultiWindowModeChanged` 回调——第二页直接生在分屏里，系统不会给它发这个回调（v1.52 因此误判失败）。
- 每次打开都走完整流程：新帘幕页先收掉残留的旧帘幕，再把应用相邻拉进来，所以第二次、第三次从涂鸦OS 打开也都是分屏（不要用「直接拉回前台」的复用，实测会变成全屏）。
- 收尾：对面被关掉或分隔线被拖到底后帘幕页变成全屏，自动关闭回到桌面；发起相邻启动 6 秒仍没进入分屏则退回普通全屏打开。
- 帘幕壁纸：`CurtainPresets`，7 张 LibTV 生成的素雅涂鸦壁纸（素纸 / 钴蓝 / 珊瑚 / 芥末 / 薄荷 / 墨线 / 夜纸）+「跟随桌面壁纸」（默认）。

限制：名单里的应用只有从涂鸦OS 打开时才会分屏；从通知或系统多任务直接打开仍是全屏方形窗口。分隔线可拖动的范围由系统决定。

---

## 检查更新（设置 → 权限与系统 最下面）

- 读腾讯云 COS 上的 `version.json`，比对 `versionCode`；有新版显示版本名与更新说明，
  点下载带进度，下完校验 SHA-256 与大小，再调系统安装器覆盖安装（同包名同签名，数据不丢）。
- 服务器：桶 `tuyaos-update-1443675672`（广州），渠道目录 `apps/tuyaos-p26/`、`apps/tuyaos-q25/`。
- 硬性约束：
  1. **安装包对象名不能以 `.apk` 结尾**——COS 默认域名会返回 `403 DownloadForbidden`，
     须用 `xxx.apk.bin` + `Content-Type: application/octet-stream`；App 下载后仍存为 `.apk`。
  2. `version.json` 设 `Cache-Control: no-cache`；安装包设长缓存。
  3. `versionCode` 必须大于已装机版本；`sha256` / `sizeBytes` 必须与安装包一致。
- 发布流程见 skill「腾讯云上传」（`~/.zcode/skills/腾讯云上传/SKILL.md`）。

---

## 顶条显示（设置 → 壁纸与外观 → 顶条显示）

- **性能监控**（默认开）：顶条中间的 CPU / GPU / 内存胶囊，点按展开详情。
- **「轻触锁屏」**（默认关）：在性能监控原来的位置显示一个同款胶囊，**连点两下才锁屏，单点没有反应**（防误触）。
- 两个开关互斥（开一个自动关另一个），也可以都关。锁屏走设备管理器 + `lockNow()`，只申请 `force-lock` 一项权限；未启用时双击会直接跳到系统的设备管理器启用页。
- 注意：系统的「启用设备管理器」页不能以 `FLAG_ACTIVITY_NEW_TASK` 启动（会被 `DeviceAdminAdd` 拒绝并自动关闭），代码里这一项单独处理。

---

## 文件点按分流

`FileTypes.kindOf(file)` → `MainActivity.openFile`：

| 类型 | 去向 |
|---|---|
| 目录 | 访达 |
| `txt / md / markdown`（≤ 2MB） | 文本编辑器浮窗；超 2MB 走外部打开 |
| `pdf` | PDF 浮窗（只读） |
| `jpg jpeg png gif webp bmp heic heif avif wbmp` | 图片浮窗（只读） |
| `apk` | 已授权 → 系统安装器；未授权 → 引导弹窗 → 系统页，回来自动继续 |
| 其它 | 系统「打开方式」（FileProvider content URI） |

---

## U 盘即插即用

- 枚举 `StorageManager.storageVolumes` 中「非主存储 + 已挂载」的卷；取不到目录时用 `getExternalFilesDirs()` 反推挂载点。
- 桌面可见时每 1.5 秒轮询一次，并监听 `ACTION_MEDIA_MOUNTED / UNMOUNTED / EJECT / REMOVED / BAD_REMOVAL` 广播即时刷新。
- 读取内容依赖「所有文件访问权限」；未授权时桌面上的 U 盘条目点按会引导去授权。访达里若正在浏览 U 盘时被拔出，会显示「位置读不到」并可返回。
- FileProvider 额外声明了 `<root-path path="storage/">`，用于把 U 盘上的文件交给外部应用。

---

## 更新契约（覆盖安装不丢数据）

后续每次发版都要遵守，写在代码注释里的同一份约定见 `TuyaSettings` 与 `DesktopRepository` 的类注释：

1. **设置**：SharedPreferences 文件名 `tuyaos_settings_v1` 永不改名；已有键名不改、不换类型；新增配置一律给默认值；删除配置由对应版本的迁移步骤清理旧键。结构一旦调整，`CURRENT_SCHEMA_VERSION` +1，并在 `runMigrations()` 里补一条转换。
2. **桌面文件**：规范桌面目录固定为 `/storage/emulated/0/TuyaOS/Desktop`，永不改路径；未授权时回退应用私有目录，一旦拿到权限就把私有目录里的文件无损并入规范目录（同卷优先原子 `renameTo`，否则复制 → 按文件数与字节数校验 → 删除源），桌面排序与旧快捷方式里的路径一并改写。
3. **备忘录**：`files/Notes/*.txt`，每条一个文件，写入先落临时文件再原子替换。
4. **权限**：系统按包名记录，覆盖安装（同包名同签名）后自动保留；不要改包名，不要改 `applicationId`。
5. **版本号**：`versionCode` 单调递增；版本号显示在 设置 → 权限与系统 的最末尾。
6. **新增配置一律带默认值、不改已有键**：例如 v1.51 新增的 `portrait_split_packages` / `portrait_split_side` / `portrait_curtain_preset` 三个键，旧版本升级后直接取默认值，不需要迁移步骤。
7. **备份**：设置 → 更新与数据 → 导出备份，生成 `TuyaOS/Backup/tuyaos_backup_<时间>.json`（设置 + 备忘录），导入时只写回已知的键、已有的备忘录不覆盖。

实测记录：v1.4.0 → v1.5.0 覆盖安装后，桌面文件逐个 MD5 一致，全盘访问 / 使用情况统计 / 通知使用权 / 默认主屏幕 / 电池白名单均在，Dock 与壁纸设置原样保留。

---

## 已知限制

- 「最近访问」是使用记录而非进程级后台：Android 14 无 Root 时 `getRunningAppProcesses()` 与默认桌面的 `getRecentTasks()` 都只返回应用自身（v1.3.x 实测）。
- U 盘热插拔无法用调试接口模拟，需要在真机上实际插拔验证。
- GPU 占用为估算值（MTK 的 `/sys/kernel/ged/` 对普通应用不可读）。
- 输入法弹出时启动器自身会避让，但无法约束第三方输入法窗口位置。
- 覆盖安装后，系统「已启用的无障碍服务」列表里可能残留 v1.4 及更早版本的无障碍组件名；对应服务已不存在，不会被绑定，重启后系统自动清理。

---

## 触控键盘方案的历史（v1.0 ~ v1.4，已移除）

这一块走了很多弯路，结论留在这里避免重蹈覆辙：

- P26 固件的触控键盘（`touch_kbd`）由 Android 14 `TouchpadInputMapper` 接管，分「键盘模式」（方向键步进）和「鼠标模式」（连续相对位移，约 110Hz 的 `AXIS_RELATIVE_X/Y`）。切换入口在 **系统设置 → 键盘功能切换 → 键盘模式**，应用无法代切。
- 鼠标模式下系统只给相对位移，拿不到手指在键盘上的物理位置，所以「边缘滑动翻页」不可行（需要 root 读 `/proc/q20_switch_key_mouse`）。
- 无障碍通道的 `FLAG_SEND_MOTION_EVENTS` 在此 ROM 上要同时声明触摸探索才会被系统启用，而触摸探索会改变主屏触摸行为，与「不影响触屏」冲突。
- 触控板与键盘是同一块物理面，滑动时指腹压键帽会被判定为按键，任何「打字防误触」窗口都会吞掉大量事件。
- v1.5.0 按 PM 决定整体移除鼠标模式与双击空格，改为纯触屏。

---

## 目录

```
.
├── app/                  Android 工程（Gradle 9.8.2 · AGP 9.4.1 · Kotlin 2.4.21 · Compose BOM 2024.12.01）
├── assets/processed/     编译用贴图（壁纸、图标）
├── docs/                 本文档 · P26 硬件档案 · 开发日志
└── scripts/              贴图处理脚本（LibTV 原图 → 裁剪 / 缩放）
```

## 相关文档
- [P26 硬件与系统档案](P26_HARDWARE_PROFILE.md)
- [开发日志](DEV_LOG.md)
