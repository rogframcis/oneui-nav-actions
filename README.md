# One UI Nav Actions（导航键动作）

面向三星 One UI（Android 13–17 / `minSdk 33`, `targetSdk 36`）的极简 LSPosed 模块：自定义三大金刚键（返回 / 主页 / 最近任务）长按动作，**0 后台常驻进程、0 无障碍服务**。

## 核心特性

- **Hook 范围**：仅作用域 `com.android.systemui`（`NavigationBar` + `KeyButtonView`），按需通过单线程短生命周期执行器（`ThreadPoolExecutor(0, 1, 15s)`）处理动作。
- **支持动作**：
  - 系统默认（不拦截）
  - 强制停止当前前台应用（返回键默认）
  - 一键强制清理后台应用（任务键默认）
  - 打开指定应用
  - 一键锁屏
  - 切换上一个应用
  - 开关手电筒
  - 展开通知栏
- **可调参数**：长按触发时长（`250ms+`，默认 `400ms`）、震动反馈、Toast 提示、清理时移除最近任务卡片、跳过当前前台应用。
- **白名单保护**：自动保护系统界面、电话、桌面、蓝牙/NFC、GMS 等核心包；默认白名单预置 `com.follow.clash`、`com.github.metacubex.clash.meta`、`com.tencent.mm`、`com.tencent.mobileqq`、`com.samsung.android.app.watchmanager`，可在 App 内自由编辑。

## 安装与启用

1. 前往 [Releases](../../releases) 下载 `OneUINavActions-v1.0.0.apk` 并安装。
2. 在 LSPosed 中启用 **导航键动作**，作用域仅勾选 **系统界面 (`com.android.systemui`)**。
3. 重启 SystemUI（或重启手机），打开 App 配置各按键动作与白名单。

> 包名 `io.github.vtop.navactions` 保持不变以确保后续版本可平滑覆盖升级。

## 从源码构建

无需 Gradle，直接使用 JDK 17/21 + Android SDK Build-Tools (`36.0.0`) + Platform (`android-36`) + `xposed-api-82.jar` 构建。

```powershell
$env:JAVA_HOME      = "C:\path\to\jdk21"
$env:ANDROID_HOME   = "C:\path\to\android-sdk"
$env:XPOSED_API_JAR = "C:\path\to\xposed-api-82.jar"

# 签名构建（推荐）
$env:KEYSTORE_PATH = "C:\path\to\release.jks"
$env:KEYSTORE_PASS = "your-store-password"
$env:KEY_PASS      = "your-key-password"
$env:KEY_ALIAS     = "your-alias"
.\build.ps1

# 或仅验证编译（输出未签名 APK）
.\build.ps1 -Unsigned
```

## 参考与致谢

- [`samahmed/KillAppNow`](https://github.com/samahmed/KillAppNow)（`MPL-2.0`）— 强杀当前应用思路参考
- [`1ndevelopment/lsp-forcekill-focused`](https://github.com/1ndevelopment/lsp-forcekill-focused)（`Apache-2.0`）— SystemUI 导航键 Hook 与 `xposed-api-82.jar` 编译依赖参考

## 许可

本项目以 [MIT License](LICENSE) 开源。
