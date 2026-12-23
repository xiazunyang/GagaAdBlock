# 光速虚拟机去广告（Vector / LSPosed）

针对 **光速虚拟机 5.2.1（`com.vphonegaga.titan`，versionCode 6816）** 的
Vector / LSPosed 模块，屏蔽进入 App 与启动虚拟机时的两次广告。

- 包名：`io.github.xiazunyang.gagoadblock`
- 源码仓库：https://github.com/xiazunyang/GagaAdBlock
- 模块仓库：https://github.com/Xposed-Modules-Repo/io.github.xiazunyang.gagoadblock
- 许可证：MIT

## 功能

- 屏蔽进入 App 时的启动广告。
- 屏蔽启动虚拟机实例时的全屏视频广告。
- 只阻止广告请求和展示，不修改账号状态、不伪造会员、不修改虚拟机镜像或其他功能。

## 安装与启用

1. 安装 Vector（或支持 libxposed API 102 的 LSPosed）。
2. 在 Vector 管理器的模块仓库中搜索 **光速虚拟机去广告 / GagaAdBlock**，或从
   [Releases](https://github.com/xiazunyang/GagaAdBlock/releases) 下载 APK 安装。
3. 启用模块，作用域只勾选 **光速虚拟机（`com.vphonegaga.titan`）**。
4. 强制停止光速虚拟机后重新打开。

也可以使用 Vector CLI：

```sh
adb install -r GagaAdBlock.apk
adb shell 'su -c "/data/adb/lspd/cli modules enable io.github.xiazunyang.gagoadblock"'
adb shell 'su -c "/data/adb/lspd/cli scope set io.github.xiazunyang.gagoadblock com.vphonegaga.titan/0"'
```

安装或更新模块后，需要强制停止 `com.vphonegaga.titan` 再启动，使目标进程加载新模块。

## 逆向定位

目标包名：`com.vphonegaga.titan`

| 场景 | 调用路径 |
| --- | --- |
| 进入 App | `StartActivity` 收到事件 6 → `ADHelper.loadStartAd()` → Pangle/CSJ `loadSplashAdView()`（默认广告位 `887850077`）→ `showStartAd()` |
| 启动虚拟机 | `:instanceN` 进程的 `MyNativeActivity` 收到 `NORMAL_MESSAGE_EXTRACT_ROM_REQUIRE_MASK=0` → `ADHelper.loadSplashAd()`；主进程通过 `HomePageActivity` 的 IPC 事件 17/18 调用 `TTADHelper.loadFullScreenVideoAD("988693167")` 并展示 |

原版设备日志（未启用模块时）可见：

```text
Titan.StartActivity: onShowStartAD
Titan.ADHelper: loadStartAd: mSourceId=1
Titan.TTADHelper: loadSplashAdView: codeId=887850077
Titan.TTADHelper: onSplashLoadSuccess
Titan.ADHelper: showStartAd: mSourceId=1
```

虚拟机启动时可见：

```text
Titan.MyNativeActivity1: NORMAL_MESSAGE_EXTRACT_ROM_REQUIRE_MASK: value=0
Titan.ADHelper: loadSplashAd: mSourceId=1
Titan.TTADHelper: loadFullScreenVideoAD: adId=988693167
Titan.HomePageActivity: LOAD_FULL_SCREEN_VIDEO_AD
Titan.HomePageActivity: SHOW_FULL_SCREEN_VIDEO_AD
```

关闭该广告后，应用还会尝试 `ADHelper.loadLauncherAD()`（广告位
`947846539`）。该广告位在当前版本返回 `40006 广告位ID不合法`，模块也一并
做了保护性拦截。

## Hook 设计

模块使用现代 libxposed API 102（Vector 2.2 支持），在
`com.vphonegaga.titan` 的主进程和 `:instanceN` 进程中安装 Hook。

对 `ADHelper` 的三个加载方法：

```text
loadStartAd(Activity, IADLoadCallback)
loadSplashAd(Activity, IADLoadCallback)
loadLauncherAD(Activity, IADLoadCallback)
```

模块直接返回、不调用原方法，并通过公共接口 `IADLoadCallback`
调用 `onADLoadResult(false)`，模拟“无广告填充”。这样：

- `StartActivity` 收到原有回调后直接进入 `HomePageActivity`；
- 虚拟机启动流程不进入广告展示事件，引擎启动进度和 `onVmStarted` 不受影响。

此外将 `showStartAd`、`showSplashAd`、`showLauncherAd` 设为 no-op，
防止已缓存广告在 Hook 安装前被展示。

实现：[GagaAdBlockModule.java](src/io/github/xiazunyang/gagoadblock/GagaAdBlockModule.java)

## 构建

需要 JDK 17+、Android SDK 36 与 build-tools 36.0.0。首次构建会从 Maven Central
下载 libxposed API / Service 102.0.0 的 AAR 并校验 SHA-256，提取到被 `.gitignore`
忽略的 `libs/` 目录：

```bash
./build.sh
```

输出：`build/GagaAdBlock.apk`

## 验证结果

测试环境：

- 设备：nubia NX769J（Android 14，arm64）
- 框架：Vector 2.2（API 102）
- 目标应用：光速虚拟机 5.2.1（versionCode 6816）

### 1. 进入 App

```text
I/GagaAdBlock: hooks installed in com.vphonegaga.titan (loads=3, shows=3)
D/Titan.StartActivity: onShowStartAD
I/GagaAdBlock: blocked loadStartAd in com.vphonegaga.titan
D/Titan.StartActivity: onShowHomePage
```

2 秒时前台 Activity 已是 `com.vphonegaga.titan/.homepage.HomePageActivity`。
日志中没有 Pangle/CSJ 的 `loadSplashAdView`、`onSplashLoadSuccess` 或
`showStartAd` 调用。

### 2. 启动虚拟机

```text
I/GagaAdBlock: hooks installed in com.vphonegaga.titan:instance1 (loads=3, shows=3)
Titan.MyNativeActivity1: NORMAL_MESSAGE_EXTRACT_ROM_REQUIRE_MASK: value=0
I/GagaAdBlock: blocked loadSplashAd in com.vphonegaga.titan:instance1
D/Titan.MyNativeActivity1: loadSplashAd: onADLoadResult: success=false
...
D/Titan.MyNativeActivity1: Engine Start Progress:100
I/Titan.MyNativeActivity1: onVmStarted: done
```

启动 3 秒及虚拟机启动完成后，前台 Activity 均为
`com.vphonegaga.titan/.MyNativeActivity1`，没有进入 Pangle 的
`com.byazt.dv.Stub_Standard_Portrait_Activity`。日志中没有
`loadFullScreenVideoAD`、`LOAD_FULL_SCREEN_VIDEO_AD`、
`SHOW_FULL_SCREEN_VIDEO_AD`。

## 兼容性

已针对光速虚拟机 5.2.1（6816）验证。类名和方法名为该版本实际观测值；
若应用升级后修改广告调用路径，需要重新抓取日志并更新 Hook。

## 许可证

项目代码使用 [MIT License](LICENSE)。编译期依赖的 libxposed API / Service
采用 Apache License 2.0，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
