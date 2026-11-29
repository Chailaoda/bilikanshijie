# BILIBILI看世界（安卓电视版）

给自家索尼电视（KD-55X8000C，Android 7，系统 WebView Chrome 55，1920×1080）定制的遥控器端 B 站精选视频应用。

- 页面与清单打包进 APK 内部，无需外部静态托管，通过本地虚拟源 `https://kanshijie.app/` 提供稳定的 `localStorage` 观看进度与正常播放器 Referer。
- 针对 Chrome 55 去掉了 CSS Grid 与高版本表情符号，纯 Flexbox 实现 7 列 × 2 行首页豆腐块，方向键可到达每一格。
- 遥控器操作拦截在原生外壳里，焦点不会掉进 B 站嵌入播放器，孩子点不到推荐视频，也不会跳出应用。
- 安卓电视上打开单条节目时，会优先尝试 B 站可匿名播放的 720P 单文件视频。实际解码为 720P 时，播放页会标注画质。没有可用的高清文件、加载失败或打开未指定分集的系列视频时，使用原有播放器。

> 本项目为个人自用改编版本，**不是原作者官方版本**，也不是 B 站官方产品。

## 内容来源

1. 上游开源清单（MIT）：
   - [`limin112/bilipicks`](https://github.com/limin112/bilipicks)：面向 10～14 岁的科普、数学、编程与 AI 成长路线（保留为第 8、9 关「长大再看」）。
   - [`ysmo/bilipicks-grade1`](https://github.com/ysmo/bilipicks-grade1)：面向小学一年级的 6 关路线（故事识字、自然动物、历史文博、科学好奇、动手创造等）。
2. 自选补充清单（`sources/new_picks.json`，共 56 条）：
   - **混子哥边画边讲**（人文地理、古建筑与传统文化）
   - **OK哥环球探海记**（海岛风光、海洋生物与世界各地古迹实拍）
   - **浪花姜**（博物馆与古代饮食文化）
   - **叫叫科普乐园**（1 分钟左右的生活趣味小科普）

合并后共 188 条视频、9 关成长路线（前 7 关一年级起可看，后 2 关标为 `later` 留给长大再看）。「随便看看」仅从 `minAge <= 8` 且非 `later` 关卡的视频中抽取。

## 如何修改视频清单并更新到电视

1. 修改 `sources/new_picks.json` 或 `tools/build_data.py`。
2. （可选）本地验证数据生成脚本：
   ```bash
   python3 tools/build_data.py
   ```
3. 提交并推送到 `main` 分支，GitHub Actions（`.github/workflows/build.yml`）会自动运行 `build_data.py` 并打包签名 APK。
4. 在 Actions 页面下载产物 `BiliPicks-kanshijie.apk`，用 ADB 覆盖安装到电视：
   ```bash
   adb connect <电视IP>:5555
   adb install -r BiliPicks-kanshijie.apk
   ```
   只要保持同一把签名钥匙，覆盖安装后电视上的观看进度不会丢失。

### GitHub Actions 签名配置

首次使用前需生成一把长期使用的签名钥匙并写入仓库 Secrets（`Settings → Secrets and variables → Actions`）：
- `KEYSTORE_FILE_BASE64`：keystore 文件的 base64 编码
- `KS_PASS`：keystore 密码
- `KEY_ALIAS`：密钥别名

## 调试方法

1. **浏览器本地预览**：
   ```bash
   python3 tools/build_data.py
   python3 -m http.server 8765 --directory web
   ```
   打开 `http://127.0.0.1:8765/tv.html`，可用键盘方向键、Enter、Esc 操作。
2. **电视加载电脑上的调试页**：本应用只打开内置页面，不接受外部传入地址。调试时用原版 BiliPicks 应用（`com.minlibuilds.bilipicks`，它放行局域网地址）打开：
   ```bash
   adb shell am start -n com.minlibuilds.bilipicks/.MainActivity --es url http://<电脑IP>:8765/tv.html
   ```
   注意：调试页和应用用的是不同的地址，观看进度互不相通。
3. **WebView 远程调试**：
   ```bash
   adb forward tcp:9222 localabstract:$(adb shell cat /proc/net/unix | grep -o 'webview_devtools_remote_[0-9]*' | tail -1)
   node android/tools/cdp.mjs 'location.href' 3
   ```
4. **重新生成图标与横幅**（需 Pillow）：
   ```bash
   python3 android/tools/make_icons.py
   ```

## 许可与致谢

本项目基于 MIT 许可开源，详见 [LICENSE](LICENSE)。

改编自 `limin112/bilipicks` 和 `ysmo/bilipicks-grade1`（MIT），感谢原作者开源清单与电视端外壳代码。
