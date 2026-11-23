# BILIBILI看世界 安卓电视外壳

极简安卓电视外壳（包名 `com.home.kanshijie`），不使用 Gradle 或 Android Studio。

## 特点

- **离线打包页面**：构建时由 `build.sh` 自动执行 `python3 tools/build_data.py` 并将 `web/tv.html`、`web/data.js` 打进 APK `assets/`。
- **稳定 https 源**：WebView 打开 `https://kanshijie.app/tv.html`，`shouldInterceptRequest` 将 `kanshijie.app` 映射到 APK 内置 assets，确保 `localStorage` 进度不丢且 B 站嵌入播放器拿到正常 Referer。
- **遥控器接管**：按键经 `dispatchKeyEvent` 转给页面 `tvKey()`，焦点不进入播放器 iframe。
- **无应用内更新**：删去了自更新与安装未知应用权限，清单更新通过重新打包后 `adb install -r` 覆盖安装完成。

## 构建

需要 JDK 17+、Python 3、Android SDK（`build-tools;34.0.0` 与 `platforms;android-34`），并设置 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）：

```bash
bash android/build.sh
```

产物位于 `android/out/BiliPicks-kanshijie.apk`。

可通过环境变量指定签名信息：
- `KEYSTORE`（默认 `~/.android/kanshijie.keystore`，不存在时本地自动生成）
- `KS_PASS`（默认 `kanshijie`）
- `KEY_ALIAS`（默认 `kanshijie`）

安装到局域网电视：

```bash
DEVICE=192.168.0.106:5555 bash android/build.sh install
```

## 调试

```bash
adb forward tcp:9222 localabstract:$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | tail -1)
node android/tools/cdp.mjs 'location.href' 3
```
