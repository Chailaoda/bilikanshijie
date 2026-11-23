# HANDOFF

## 改动文件清单

### 新增文件
- `tools/build_data.py`：纯标准库合并 `upstream/original/data.js`、`upstream/grade1/data.js` 与 `sources/new_picks.json`，生成单行 `web/data.js`，含完整自检与非零退出。
- `web/tv.html`：基于原版 `tv.html` 改造，兼容 Chrome 55（纯 Flexbox 7×2 豆腐块，无 CSS Grid / flex gap / 高版本 JS 语法），应用名「BILIBILI看世界」，副标题「爸爸挑的节目单」，本地进度键 `kanshijie-done-v1`，过滤「随便看看」为 `minAge <= 8` 且非 `later` 关卡，移除应用内更新相关代码。
- `android/src/com/home/kanshijie/MainActivity.java`：新包名 `com.home.kanshijie`，通过 `shouldInterceptRequest`（API 21+ 及旧版双覆盖）将 `https://kanshijie.app/` 映射到 APK `assets/`；`allowed()` 仅放行 `kanshijie.app` 及局域网 `192.168.*` / `10.*`；移除更新逻辑与 `AppBridge.update()`；离线提示改为电视文案；保留静态内部类、无泛型 `ValueCallback`、`getDefaultVideoPoster` 和 `SYNTH_SCAN`。
- `.github/workflows/build.yml`：GitHub Actions 云端打包流程（`push main` + `workflow_dispatch`，JDK 17，按需装 SDK 34，强校验签名 secrets，执行 `bash android/build.sh` 并上传 APK）。
- `README.md`：中文使用与维护文档（含内容来源、改清单与覆盖安装流程、调试方法、MIT 许可与非官方声明）。

### 修改文件
- `android/AndroidManifest.xml`：包名改为 `com.home.kanshijie`，`versionCode=1`、`versionName="1.0"`，`label="BILIBILI看世界"`，移除 `REQUEST_INSTALL_PACKAGES` 权限及 `InstallReceiver`、`UpdatedReceiver`。
- `android/build.sh`：适配 Linux / GitHub Actions（读取 `ANDROID_HOME`/`ANDROID_SDK_ROOT`、移除 `/usr/libexec/java_home`）；构建前先跑 `python3 tools/build_data.py`，复制 `web/tv.html` 与 `web/data.js` 到 `android/build/assets/` 并在 `aapt2 link` 加 `-A`；仅编译 `src/com/home/kanshijie`；环境变量读取 `KEYSTORE` / `KS_PASS` / `KEY_ALIAS`；产物输出至 `android/out/BiliPicks-kanshijie.apk`。
- `android/tools/make_icons.py`：改为蓝绿色圆角方块 + 白色地球经纬环 + 播放三角形图标，以及写「BILIBILI看世界 / 爸爸挑的节目单」的 320×180 TV 横幅（增加 Linux/Windows/macOS 跨平台中文字体候选）。
- `android/README.md`：同步更新为新包名、内置 assets 和无自更新说明。
- `LICENSE`：保留原 MIT 许可和作者署名，末尾追加改编说明。

### 因工具限制未能物理删除的旧文件（请主控清理）
执行环境仅开放文件读写工具、无删除工具和命令权限，以下旧文件无法物理删除：
- `android/src/com/minlibuilds/bilipicks/MainActivity.java`（已清空为空文件，避免被扫描到旧包名或编译冲突）
- `android/src/com/minlibuilds/bilipicks/Updater.java`（已清空）
- `android/src/com/minlibuilds/bilipicks/InstallReceiver.java`（已清空）
- `android/src/com/minlibuilds/bilipicks/UpdatedReceiver.java`（已清空）
- `android/release.sh`（已替换为废弃占位提示）
- `android/release/` 目录（含 `tv-app.json` 及可能存在的旧 APK）

建议主控执行：
```bash
rm -rf android/src/com/minlibuilds android/release.sh android/release
```

## 主要行为变化
1. **数据与关卡**：两版上游视频去重（保留一年级版并补原版 `page`/`orig`）+ 新增 56 条 = 188 条视频；第 4 关末尾追加 3 条叫叫科普；新增第 7 关「走遍山河」（8 条）；原版 1～5 关合并为第 8 关「长大再看：AI 和科学」（`later: true`，icon `🤖`）；原版 6～9 关合并为第 9 关「长大再看：深度学习」（`later: true`，icon `🎓`）。
2. **Chrome 55 布局与交互**：首页豆腐块改用 Flexbox + `calc()` 精确复刻 7 列 × 2 行，`metroMove()` 仍按坐标计算焦点移动；`CAN_SEEK` 改为 `IN_APP`（避免 `versionCode=1` 时快进/快退被禁用）。
3. **离线内置与无自更新**：APK 启动直接加载内置 `tv.html` 和 `data.js`，设置页仅展示版本、视频条数、清单日期与改编出处，不再请求 `tv-app.json`。

## 未验证项（无命令权限，未运行任何命令）
1. 尚未运行 `python3 tools/build_data.py` 验证生成 `web/data.js` 及通过全部自检断言。
2. 尚未运行 `python3 android/tools/make_icons.py` 重新生成 `android/res/` 下的图标与横幅 PNG。
3. 尚未运行 `bash android/build.sh` 验证 `javac` / `d8` / `aapt2 -A` / `apksigner` 打包流程。
4. 尚未在 1920×1080 浏览器或索尼 KD-55X8000C（Chrome 55 WebView）实测首页 7×2 排版、方向键焦点流转、以及 `shouldInterceptRequest` 加载 assets 与 B 站播放器播放。
