# Mirror · 反向字卡

单文件网页应用（`index.html` + `manifest.webmanifest` + `sw.js`），双击即可当网页用；
同时用 [Capacitor](https://capacitorjs.com/) 包成 Android APK，方便在鸿蒙手机上通过
**卓易通** 安装运行。

```
.
├── index.html                 # 应用本体（样式、逻辑全在里面）
├── manifest.webmanifest       # PWA 清单
├── sw.js                      # 离线缓存（网络优先，断网回退）
├── www/                       # 构建时由根目录三个文件拷贝而来（Capacitor 的 webDir）
├── scripts/sync-web.mjs       # 上面这份拷贝动作
├── capacitor.config.json
├── android/                   # Capacitor 生成的安卓工程（含通知插件）
└── .github/workflows/android-debug.yml
```

## 一、改前端

只改根目录的 `index.html`。改完执行一次同步，Android 工程里的网页资源才会更新：

```bash
npm install          # 只需要第一次
npm run android:sync # 根目录三个文件 -> www/ -> android/app/src/main/assets/public/
```

## 二、打 APK

### 本地

需要 JDK 17 + Android SDK（`platforms;android-34`、`build-tools;34.0.0`）：

```bash
npm install
npm run android:sync
cd android
./gradlew assembleDebug
# 产物：android/app/build/outputs/apk/debug/app-debug.apk
```

`android/local.properties` 里写本机 SDK 路径：

```properties
sdk.dir=/path/to/Android/sdk
```

### GitHub Actions（本机没有构建环境时）

`.github/workflows/android-debug.yml` 会在每次 push（以及手动触发）时：

1. 装 JDK 17 与 Android SDK 34；
2. `npm run android:sync` 把网页同步进安卓工程；
3. `./gradlew assembleDebug`；
4. 把 `app-debug.apk` 作为 artifact `mirror-debug-apk` 上传（保存 90 天）。

在仓库的 **Actions → Android Debug APK → 对应那次 run → Artifacts** 下载即可。

## 三、通知配置（聊天软件场景）

### 代码位置

| 内容 | 位置 |
| --- | --- |
| `POST_NOTIFICATIONS` 等权限声明、前台服务声明 | `android/app/src/main/AndroidManifest.xml` |
| 通知渠道（`IMPORTANCE_HIGH`、横幅/响铃/震动） | `MirrorNotifyPlugin.createChannels()` |
| 消息通知（`PRIORITY_HIGH` + `DEFAULT_ALL`） | `MirrorNotifyPlugin.notifyMessage()` |
| 启动时请求权限、被拒后引导 | `index.html` 里 `notiBoot()` / `notiDeniedHint()` |
| 权限引导页（含鸿蒙手动项） | `index.html` 里 `#ntPage` + `openNotiGuide()` |
| 前台服务保活 | `KeepAliveService` + `nativeKeepAlive()` |

### 行为

- **通知渠道**：`mirror_messages` 重要性 `IMPORTANCE_HIGH`，开震动、锁屏可见、横幅；
  另建 `mirror_keepalive`（`IMPORTANCE_LOW`，无声音）给前台服务的常驻通知用。
- **消息通知**：`setPriority(PRIORITY_HIGH)` + `setDefaults(DEFAULT_ALL)` +
  `CATEGORY_MESSAGE`，点通知回到应用。
- **权限**：同意 18+ 条款后自动弹系统授权框；用户拒绝则弹提示，可跳「系统通知设置」或
  打开引导页。Android 13 以下没有运行时权限，只检查系统开关。
- **后台保活**：设置里的「后台保活」开关同时控制网页静音循环与原生前台服务
  （`KeepAliveService`，`foregroundServiceType="dataSync"`，常驻通知）。进程优先级被抬高
  才能在切后台后继续跑消息逻辑。
- **引导页**：设置 › 通知权限，列出鸿蒙里要手动开的项：
  1. 设置 › 应用和元服务 › Mirror › 通知：允许通知、关闭静默、开启横幅/锁屏通知；
  2. 设置 › 电池：关闭省电模式、允许休眠时通知；
  3. 设置 › 应用和元服务 › 应用启动管理 › Mirror：关闭自动管理，允许自启动/关联启动/后台活动；
  4. 多任务界面下拉卡片加锁，避免被一键清理。

### 通知能力限制（重要）

APK 运行在**卓易通**这个 Android 兼容容器里，容器内**调不到鸿蒙的 Push Kit**，也没有
华为推送服务的厂商通道。因此：

- 只能做**本地通知**：应用进程（或前台服务）还活着时，才能把新消息弹出来；
- 进程被系统彻底清掉、或用户手动清理后台之后，**收不到任何离线推送**，消息只会在下次
  打开应用时补齐；
- 想尽量稳：保持「后台保活」开启，按引导页把通知、电池、应用启动管理、多任务加锁都设置好。

代码里 `MirrorNotifyPlugin` 与 `index.html` 的通知段落都写了这条限制的注释，改代码时别把
它当成"推送已接好"。

## 四、版本

Mirror 0.3.15（2026-12-21）。所有内容本地存放，不上传服务器。
