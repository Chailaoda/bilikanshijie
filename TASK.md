# 任务：做出「BILIBILI看世界」安卓电视应用（给自家索尼电视用）

你是执行方。只改本工作树里的文件；不运行命令（命令权限不开放），不提交、不推送、不联网、不委派。做完在 `HANDOFF.md` 写清：改了哪些文件、行为变化、没验证的地方。

## 背景
- 两个上游开源项目（MIT）已复制在 `upstream/`：
  - `upstream/original/`：limin112/bilipicks 原版，81 条视频，面向 10～14 岁（AI、编程、数学…），9 关成长路线。
  - `upstream/grade1/`：ysmo/bilipicks-grade1 一年级版，56 条视频，面向 6～7 岁，6 关路线。
  - 两个版本的 `tv.html` 只差 2 行（注释和 `DONE_KEY`）。`data.js` 是单行 `const DATA = {...};`，结构：`site`、`videos[]`、`channels[]`、`categories[]`、`path{title,intro,tips,stages[]}`、`tiers[]`、`originals`、`tierGaps`、`tierSource`、`built`。请先读两份 data.js 和 tv.html 弄清字段（尤其 video 的 `id,title,url,channel,channelUrl,category,minAge,caution,reason,cover,duration,page,orig`，stage 的 `icon,name,age,goal,mission,videos[]/items,later` 以及 stage 里每条视频的 note 写法——以实际 data.js 为准）。
- `android/` 是原版的安卓外壳（4 个 Java 文件，不用 Gradle），全屏 WebView 打开网站上的 tv.html，遥控器按键转给页面 `tvKey()`。
- `sources/new_picks.json`：家长已经选定要新增的 56 条视频（B 站编号、标题、UP 主、时长秒数、封面地址 `pic`、分组 `group`）。数据已核对过，直接用，不要编造新的 BV 号。
- 目标电视：索尼 KD-55X8000C，Android 7，**系统 WebView 是 Chrome 55**，1920×1080。实测：B 站嵌入播放器在这个 WebView 里能播、能暂停；但 `display:grid` 不生效（首页豆腐块排成一长条），Unicode 10 以后的表情（如 🤩 🧠）显示成方框。

## 要做的事

### 1. 合并数据 → `web/data.js`
写一个只用 Python 标准库的脚本 `tools/build_data.py`，读 `upstream/*/data.js` 和 `sources/new_picks.json`，生成 `web/data.js`（同样单行 `const DATA = {...};` 格式，`ensure_ascii=False`）。规则：
- 视频按 `id` 去重（两版有 5 条重复）：重复时保留一年级版那条（minAge 更低、提示更细），但如果原版有 `page`/`orig` 字段而一年级版没有，要补上。
- 新增 56 条：`url` = `https://www.bilibili.com/video/<id>`；`cover` = 把 `pic` 规范成 https，并加 `@672w_378h_1c.webp` 后缀（与 upstream 的 cover 格式一致；只接受 hdslb.com / biliimg.com 的主机，否则留空）；`category` 和 `minAge`、`reason`、`caution` 按下表：

  | group | category | minAge | caution | reason 写法 |
  |---|---|---|---|---|
  | 混子哥 | 人文地理 | 7 | "" | 一句话，按标题写给家长看的推荐理由，如「漫画讲故宫怎么排布，几分钟看懂」 |
  | OK哥 | 人文地理 | 7 | "旅行实拍，可能有抓鱼、处理海鲜的画面，请爸爸陪看。" | 按标题一句话说看什么（海岛、鲸鱼、金字塔神庙…），不要渲染惊险 |
  | 浪花姜 | 人文地理 | 9 | "一集十几到三十分钟，周末请爸爸陪看，可以分两次看完。" | 一句话 |
  | 叫叫科普 | 科学好奇 | 6 | ""（标题含"竖版"的写"竖屏视频，两边会有黑边。"） | 一句话 |

  新增视频的 `title`：去掉「混子哥边画边讲：」「混子哥边走边画边讲：」「《环球探海记》」「《环球探岛记》」这类前缀和「高清终版竖版」之类后缀，保留可读的标题；原始标题放进 `origTitle` 字段备查（页面不用显示）。
- `categories` 顺序：`故事识字, 自然动物, 人文地理, 科学好奇, 历史文博, 动手创造, 科学实验, 地理天文, 数学, AI 入门, AI 进阶, 计算机编程`（只保留实际有视频的分类）。同名分类合并；同一分类里按 `minAge` 升序、再保持原顺序。
- `path.stages`（必须正好 9 关，首页豆腐块只放得下 9 关）：
  1～6 关：一年级版原样 6 关（第 4 关「为什么会这样」末尾追加 3 条叫叫科普：BV1yD421p71i 蝌蚪、BV1Js421M7rK 猫鼬、BV1CLniz6EAR 臭水）。
  第 7 关（新增）：`icon` 用 🌏，`name`「走遍山河」，`age`「一年级 · 请爸爸陪着」，`goal`「看看别的地方的人怎么生活、房子长什么样。」，`mission.text`「看完后在地图或地球仪上找一找这个地方，告诉爸爸它离我们家远不远。」；视频选 8 条：混子哥 故宫的布局、亭台楼阁、中国人眼中山有多少种、吐鲁番的葡萄；OK哥 斐济第1天（BV17d4y1N745）、汤加追座头鲸（BV1Xe4y1q7SX）、马尔代夫海龟（BV1LB4y1X7iQ）、埃及卡纳克神庙（BV1q34y1Q78R）。
  第 8 关：把原版第 1～5 关合成一关「长大再看：AI 和科学」，`later: true`，`age`「三年级以后」，`goal`/`mission` 取原版第 1 关的意思改写成一句，视频按原顺序合并。
  第 9 关：把原版第 6～9 关合成一关「长大再看：深度学习」，`later: true`，`age`「小学毕业以后」，同上。
  每关里各视频的关内说明（原数据里如果有）要跟着视频走，不能丢。
- `site`：`curator` 用「爸爸」，`audience`「一年级起」，`timezone` `Asia/Shanghai`。`channels`/`tiers` 合并两版并按名字去重，再给三位新 UP 主和叫叫科普乐园各加一条 channel（category 人文地理/科学好奇，reason 一句话，caution 照上表）。`built` 写生成日期。
- 脚本最后自检并在出错时 `sys.exit(非0)`：所有 stage 引用的 id 都存在；id 无重复；每条视频必填字段齐全；stage 数 = 9；所有 icon 都在下面第 2 条的表情白名单里。

### 2. 页面 → `web/tv.html`（基于 `upstream/original/tv.html`）
- **兼容 Chrome 55**：去掉对 CSS Grid 的依赖（`.metro`、`.duo` 以及其它用到 grid 的地方），用 flexbox 或绝对定位做出和原来一样的布局：左边 2×2 大块「继续闯关」，右边 5 列 × 2 行共 10 格（9 关 + 右下角上下分成「随便看看」「设置」两小块）。保证方向键焦点移动逻辑不受影响（读一下焦点导航是按 DOM 顺序还是按坐标算的）。同时排查 tv.html 里其它 Chrome 55 不支持的写法（例如 `gap` 用于 flex、CSS 变量在 55 是支持的、`Object.values/entries` 55 不支持、`String.prototype.padStart` 55 不支持、`NodeList.forEach` 55 支持、可选链/空值合并不支持、`aspect-ratio` 不支持、`inset` 不支持、`:focus-visible` 不支持），一律换成 55 能用的写法。
- **表情**：页面和数据里只能用 Unicode 9.0 及以前的表情。白名单：🌏 📖 🐼 🏛 🔍 ✂️ 🌙 🎲 ⚙️ 🎉 🎓 💻 📐 🔬 🕸 🛠 ✓ ▶ ◀ ▲ ▼ ⏩ ⏪ 🤖（🤖 是 Unicode 8，可以）。原版里的 🤩 → 用 🤖，🧠 → 用 💡。
- `DONE_KEY` 改成 `'kanshijie-done-v1'`，其它 localStorage 键前缀同样改成 `kanshijie-`。
- 「随便看看」只从 `minAge <= 8` 且不属于 `later` 关卡的视频里抽。
- 标题栏的应用名改成「BILIBILI看世界」，副标题「爸爸挑的节目单」。
- **去掉应用内更新**：原版设置里的「检查更新」会去网站下载 tv-app.json 和 APK，我们不用。设置页只保留显示版本号（`BiliPicksApp.versionName()` 若存在）、清单条数、生成日期、改编出处一行：「改编自 limin112/bilipicks 和 ysmo/bilipicks-grade1（MIT）」。删掉相关的 fetch、tvUpdateState 等代码，别留死代码。
- 页面里所有「去 B 站看高清」、外链、二维码之类会离开应用的入口，在电视版里去掉或不显示。

### 3. 安卓外壳 → `android/`
- 包名改为 `com.home.kanshijie`（目录、`package` 声明、manifest 都要改），应用名 `BILIBILI看世界`，versionCode 1，versionName 1.0。
- **页面打包进 APK**：把 `web/tv.html`、`web/data.js` 作为 assets 打进去（`android/assets/` 由构建脚本从 `web/` 复制，不要手工放一份进仓库）。WebView 打开 `https://kanshijie.app/tv.html`，在 `WebViewClient.shouldInterceptRequest(WebView, WebResourceRequest)`（API 21）里把主机为 `kanshijie.app` 的请求映射到 assets 返回（tv.html → text/html，.js → application/javascript，utf-8），其它请求照常走网络。还要覆盖老版本的 `shouldInterceptRequest(WebView, String)` 做同样处理。这样页面有一个稳定的 https 源，localStorage 不会丢，B 站播放器也能拿到正常的 Referer。
- `allowed()` 改为：主机是 `kanshijie.app` 放行；调试时局域网 `http://192.168.*` / `10.*` 放行；其它一律拦下。
- 删掉 `Updater.java`、`InstallReceiver.java`、`UpdatedReceiver.java` 和 manifest 里对应的 receiver、`REQUEST_INSTALL_PACKAGES` 权限，以及 `AppBridge.update()`、`updateState`、`openInstallPermissionSettings`；`AppBridge` 只保留 `versionCode()`、`versionName()`。JS 接口名保持 `BiliPicksApp` 以免改页面太多（或者两边一起改成 `KanApp`，二选一，保持一致）。
- 离线提示页文案改成「连不上网，检查一下电视的网络，然后按 OK 重试」。
- 保留原版处理过的坑（不用匿名类/非静态内部类、`ValueCallback` 不带泛型、`getDefaultVideoPoster`、补按键扫描码）。
- `android/build.sh` 改成在 Linux（GitHub Actions ubuntu）上跑：SDK 用 `$ANDROID_HOME`（或 `$ANDROID_SDK_ROOT`），build-tools 34.0.0、platforms;android-34；JAVA_HOME 用环境变量，不调用 `/usr/libexec/java_home`；构建前先运行 `python3 tools/build_data.py`，再把 `web/` 复制到 `android/build/assets/` 并在 `aapt2 link` 加 `-A`；签名钥匙路径、密码、别名都从环境变量读（`KEYSTORE`、`KS_PASS`、`KEY_ALIAS`），钥匙不存在时才自动生成；产物 `android/out/BiliPicks-kanshijie.apk`。删掉 `release.sh`、`release/` 目录、`tools/cdp.mjs` 以外和发布相关的东西（`tools/cdp.mjs` 调试用保留）。
- 图标：`android/tools/make_icons.py` 改成画我们自己的图标（蓝绿色圆角方块 + 白色地球/播放三角形状，或「看」字），以及 Android TV 横幅 banner（320×180，写「BILIBILI看世界」）。你不能运行命令，所以只改脚本，主控会去运行。

### 4. 云端打包 → `.github/workflows/build.yml`
- 触发：push 到 main、手动 `workflow_dispatch`。
- ubuntu-latest；`actions/setup-java@v4` JDK 17（temurin）；用 `$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager` 安装 `build-tools;34.0.0` 和 `platforms;android-34`（已有则跳过）。
- 从 secret `KEYSTORE_FILE_BASE64` 还原 keystore；`KS_PASS`、`KEY_ALIAS` 来自 secrets（没有 secret 时让构建失败并提示，不要自动生成新钥匙——否则每次签名都不一样，电视上没法覆盖安装）。
- 运行 `bash android/build.sh`，用 `actions/upload-artifact@v4` 上传 apk。

### 5. 文档
- 根目录 `README.md`（中文）：这是什么、内容来源（两个上游 + 新增的 UP 主和叫叫科普）、怎么改清单（改 `sources/new_picks.json` 或 `tools/build_data.py` 后推送，云端出包，`adb install -r` 装上，进度不丢）、调试方法、MIT 许可和改编出处、「不是原作者官方版本」。
- 保留 `LICENSE`（MIT，原作者署名），并在其后追加一行改编说明。

## 验收标准（主控会逐条核对）
1. `python3 tools/build_data.py` 无错退出，`web/data.js` 里：视频数 = 两版去重后条数 + 56；9 关；第 7 关 8 条；第 4 关末尾 3 条叫叫；所有新增视频有 cover 和 duration。
2. `web/tv.html` 中不再出现 `display:grid`、`grid-template`、`grid-column`、`grid-row`、`grid-gap`；不出现白名单外的表情；不出现 `tv-app.json`、`minlibuilds`、`update()`。
3. Java 源码里不再出现 `minlibuilds`、`Updater`；manifest 包名 `com.home.kanshijie`。
4. 首页在 1920×1080 下 9 关 + 随便看看 + 设置排成 7 列 2 行，方向键能走到每一格。
5. `HANDOFF.md` 写清改动和未验证项。

## 停止条件
遇到上游数据结构和本说明对不上、或某条要求做不到，先按最接近的意思做，并在 HANDOFF.md 里写明差异，不要卡住。
