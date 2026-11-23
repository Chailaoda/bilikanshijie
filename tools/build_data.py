#!/usr/bin/env python3
"""合并上游两份 data.js 与 sources/new_picks.json，生成 web/data.js。

只使用 Python 标准库。运行：python3 tools/build_data.py
"""
from datetime import date
import json
from pathlib import Path
import re
import sys
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parent.parent
ORIG_DATA = ROOT / "upstream" / "original" / "data.js"
GRADE1_DATA = ROOT / "upstream" / "grade1" / "data.js"
NEW_PICKS = ROOT / "sources" / "new_picks.json"
OUT_DATA = ROOT / "web" / "data.js"

ALLOWED_COVER_HOSTS = ("hdslb.com", "biliimg.com")
CATEGORY_ORDER = [
    "故事识字",
    "自然动物",
    "人文地理",
    "科学好奇",
    "历史文博",
    "动手创造",
    "科学实验",
    "地理天文",
    "数学",
    "AI 入门",
    "AI 进阶",
    "计算机编程",
]

# Unicode 9.0 及以前表情白名单（与 web/tv.html 一致）
EMOJI_WHITELIST = {
    "🌏", "📖", "🐼", "🏛", "🔍", "✂️", "🌙", "🎲", "⚙️",
    "🎉", "🎓", "💻", "📐", "🔬", "🕸", "🛠", "✓", "▶",
    "◀", "▲", "▼", "⏩", "⏪", "🤖", "💡",
}

GROUP_RULES = {
    "混子哥": {
        "category": "人文地理",
        "minAge": 7,
        "caution": "竖屏视频，两边会有黑边。",
    },
    "OK哥": {
        "category": "人文地理",
        "minAge": 7,
        "caution": "旅行实拍，可能有抓鱼、处理海鲜的画面，请爸爸陪看。",
    },
    "浪花姜": {
        "category": "人文地理",
        "minAge": 9,
        "caution": "一集十几到三十分钟，周末请爸爸陪看，可以分两次看完。",
    },
    "叫叫科普": {
        "category": "科学好奇",
        "minAge": 6,
        "caution": "",
    },
}

NEW_REASONS = {
    # 浪花姜
    "BV1Gs4y1c7XT": "盘点全国值得逛的宝藏博物馆，了解各地特色馆藏。",
    "BV1hSt9zdEmX": "轻松讲清三星堆的发掘故事和青铜文物之谜。",
    "BV12s5q6QEMZ": "逛博物馆怎么看才不走马观花，实用的入门攻略。",
    "BV1GH3F6EEne": "顺着景德镇的故事，了解中国瓷器的发展历程。",
    "BV1PJmGYvE9G": "通过海昏侯墓出土的文物，认识汉代贵族的真实生活。",
    "BV1Zu4y1A71U": "讲讲常吃的水果哪些是本土的、哪些是古代传进来的。",
    "BV1gw411x788": "聊一聊中国古人餐桌上的蔬菜是怎么一步步丰富起来的。",
    "BV1m64y1V7rW": "一片茶叶的故事：古人是怎么煮茶、点茶和泡茶的。",
    "BV1cjXLBGE5B": "聊聊瓜子、核桃、开心果等常见坚果是怎么走进中国人生活的。",
    # OK哥
    "BV17d4y1N745": "看看南太平洋岛国斐济的海岸风景和当地日常。",
    "BV1Qe4y1k7BU": "乘船前往汤加海域，寻找大翅鲸出没的地方。",
    "BV1Xe4y1q7SX": "在汤加清澈的海水里近距离观察座头鲸游动。",
    "BV1SY4y1q7yT": "在马尔代夫海中观察优雅游过的蝠鲼（魔鬼鱼）。",
    "BV1PS4y1P7De": "在马尔代夫海域偶遇体型庞大的鲸鲨。",
    "BV15Y411c77a": "看马尔代夫水下成群的珊瑚礁和热带鱼。",
    "BV1LB4y1X7iQ": "在马尔代夫的新岛附近看海龟在海底悠闲游动。",
    "BV1Qv4y1m7y1": "看看瓦努阿图海底的珊瑚，是什么让它们大片死掉。",
    "BV1pT411y7wG": "实地看看瓦努阿图的活火山地貌和火山口景象。",
    "BV1EQ4y117Kk": "去埃及红海边的国家公园，看清澈海水里的鱼群。",
    "BV11q4y1N7AW": "跟着去埃及沙漠里的锡瓦盐湖看一看。",
    "BV1q34y1Q78R": "走进埃及三千年前的卡纳克神庙，看高大的石柱和古埃及雕刻。",
    "BV1D34y1Q7nq": "在埃及红海里同时遇见大海龟和珍稀的海洋动物儒艮。",
    "BV1X54y1E7z5": "看看土耳其独特的自然地貌和风景遗址。",
    "BV1FA411P7Fn": "逛一逛土耳其两千年前的古城遗迹，看看古罗马时期的建筑。",
    # 混子哥
    "BV16PKzzyESY": "漫画讲清峰、岭、峦、岳这些带山的字各自长什么样。",
    "BV1qtg6zQEuA": "几分钟分清古建筑里的亭、台、楼、阁有什么不同。",
    "BV1BAGMziE1j": "漫画图解中国古建筑屋顶的几种常见样式和讲究。",
    "BV1WMn1zTE5c": "认识故宫和古建筑屋檐上排成一队的小神兽们。",
    "BV1K11PBMEya": "漫画讲故宫怎么排布，几分钟看懂前朝后寝和中轴线。",
    "BV1TMtP6aEb2": "从地理和气候讲清吐鲁番的葡萄为什么特别甜。",
    "BV11tTj6CEk3": "跟着漫画逛殷墟博物馆，看看商朝留下的甲骨和青铜器。",
    "BV1SuU6BEEwj": "漫画讲清陶和瓷的区别，以及中国瓷器是怎么发展起来的。",
    "BV1LjexzTEyB": "几分钟看懂古人是怎么铸造青铜器、又拿它们做什么用。",
    "BV1BrB5BNES1": "用漫画讲中国古代马车的结构和背后的礼仪文化。",
    "BV1YkrbBrEDZ": "漫画解释为什么夏天热冬天冷，和太阳远近其实不是一回事。",
    "BV1jHiyBCEGK": "几分钟搞清楚公历、农历、阴历和阳历是怎么算出来的。",
    "BV1cWYDz1EnL": "漫画认识中国古代夜空里的青龙白虎朱雀玄武和二十八星宿。",
    "BV13A9NBNE2q": "讲讲清明节既是节气又是节日的来历和传统习俗。",
    "BV1rNyUBJEi5": "漫画讲重阳节的来历，以及登高、赏菊这些传统习俗。",
    "BV1FVWXzZEdu": "几分钟看懂客家人的迁徙故事和独特的土楼文化。",
    "BV11dDrBXEUX": "漫画回顾中国一百年来从马车绿皮车到高铁的出行变化。",
    "BV1ADDZBwE6r": "漫画讲一颗咖啡豆从产地到变成饮品的奇妙旅程。",
    # 叫叫科普
    "BV1Jz421o7YN": "不到一分钟的小动画：大人为什么总叫你多喝热水？",
    "BV1yD421p71i": "几十秒分清青蛙蝌蚪和蟾蜍蝌蚪怎么认，好玩又好记。",
    "BV1wr421c7Ry": "一分钟小动画，聊聊广东菜到底辣不辣。",
    "BV1sz421z74p": "看看签字笔笔尖里的小钢珠是怎么让墨水顺畅写出来的。",
    "BV1Js421M7rK": "一分钟认识沙漠里机灵的猫鼬，看看它为什么不怕毒蛇。",
    "BV1gmiKeQEbA": "一分钟了解乒乓球在中国流行起来的小故事。",
    "BV1fBYvezE6z": "一分钟小动画：吃的东西里怎么会有「兴奋剂」？",
    "BV1U9CJYSEM6": "一分钟认识豌豆尖，看看这种嫩芽蔬菜为什么这么受欢迎。",
    "BV1CLniz6EAR": "一分钟小动画：为什么小朋友都爱往瓶子里泡「臭水」？",
    "BV1YVLiz5ELP": "一分钟小动画：小宝宝一出生为什么要大哭？",
    "BV1iCoQY9ESE": "一分钟小动画：为什么啃指甲会停不下来？",
    "BV1DJQ3YnEJa": "一分钟小动画：盗版书有什么不好？",
    "BV1GjXQYBEFm": "一分钟记住几个实用的日常安全小常识。",
    "BV1nU411F7e8": "一分钟小动画：香蕉为什么会有灭绝的危险？",
}

NEW_CHANNELS = [
    {
        "name": "混子哥边画边讲",
        "url": "https://space.bilibili.com/3546918961547843",
        "category": "人文地理",
        "minAge": 7,
        "caution": "",
        "reason": "用漫画讲清地理、古建筑和传统文化，风趣好懂",
        "hasVideos": True,
    },
    {
        "name": "OK哥环球探海记",
        "url": "https://space.bilibili.com/1497330079",
        "category": "人文地理",
        "minAge": 7,
        "caution": "旅行实拍，可能有抓鱼、处理海鲜的画面，请爸爸陪看。",
        "reason": "实拍世界各地海岛、海洋生物和古迹风光",
        "hasVideos": True,
    },
    {
        "name": "浪花姜",
        "url": "https://space.bilibili.com/102584256",
        "category": "人文地理",
        "minAge": 9,
        "caution": "一集十几到三十分钟，周末请爸爸陪看，可以分两次看完。",
        "reason": "系统讲博物馆和古代饮食文化，内容扎实",
        "hasVideos": True,
    },
    {
        "name": "叫叫科普乐园",
        "url": "https://space.bilibili.com/3493130940713655",
        "category": "科学好奇",
        "minAge": 6,
        "caution": "",
        "reason": "一分钟左右的生活趣味小科普，适合低年级",
        "hasVideos": True,
    },
]

STAGE4_EXTRA_ITEMS = [
    {"id": "BV1yD421p71i", "note": "黑色蝌蚪竟然是蛤蟆？几十秒分清青蛙和蟾蜍"},
    {"id": "BV1Js421M7rK", "note": "沙漠里的猫鼬为什么不怕毒蛇？"},
    {"id": "BV1CLniz6EAR", "note": "为什么小孩喜欢养「臭水」？"},
]

STAGE7 = {
    "icon": "🌏",
    "name": "走遍山河",
    "age": "一年级 · 请爸爸陪着",
    "goal": "看看别的地方的人怎么生活、房子长什么样。",
    "mission": {
        "text": "看完后在地图或地球仪上找一找这个地方，告诉爸爸它离我们家远不远。"
    },
    "items": [
        {"id": "BV1K11PBMEya", "note": "漫画看懂故宫怎么排布"},
        {"id": "BV1qtg6zQEuA", "note": "分清古建筑里的亭、台、楼、阁"},
        {"id": "BV16PKzzyESY", "note": "中国人眼里的山有多少种"},
        {"id": "BV1TMtP6aEb2", "note": "吐鲁番的葡萄为什么这么甜"},
        {"id": "BV17d4y1N745", "note": "去地球上最早看到日出的岛国斐济"},
        {"id": "BV1Xe4y1q7SX", "note": "在汤加的海水里看座头鲸"},
        {"id": "BV1LB4y1X7iQ", "note": "马尔代夫海边随处可见的大海龟"},
        {"id": "BV1q34y1Q78R", "note": "打卡埃及三千年前的卡纳克神庙"},
    ],
}


def load_data_js(path: Path) -> dict:
    text = path.read_text(encoding="utf-8")
    m = re.search(r"^const DATA = (\{.*\});\s*$", text, re.M)
    if not m:
        raise ValueError(f"无法从 {path} 解析 const DATA = ...;")
    return json.loads(m.group(1))


def normalize_cover(pic: str) -> str:
    if not pic:
        return ""
    url = pic.strip()
    if url.startswith("//"):
        url = "https:" + url
    elif url.startswith("http://"):
        url = "https://" + url[len("http://"):]
    try:
        parsed = urlparse(url)
        host = (parsed.hostname or "").lower()
    except ValueError:  # 畸形地址（比如方括号不配对）按不合格处理，封面留空
        return ""
    if parsed.scheme != "https":
        return ""
    if not any(host == h or host.endswith("." + h) for h in ALLOWED_COVER_HOSTS):
        return ""
    base = re.sub(r"@[^/]*$", "", url)
    return base + "@672w_378h_1c.webp"


def clean_title(raw: str) -> str:
    t = raw.strip()
    prefixes = (
        "混子哥边走边画边讲：",
        "混子哥边走边画边讲:",
        "混子哥边画边讲：",
        "混子哥边画边讲:",
        "《环球探海记》",
        "《环球探岛记》",
        "[宝藏]",
    )
    changed = True
    while changed:
        changed = False
        for p in prefixes:
            if t.startswith(p):
                t = t[len(p):].strip()
                changed = True
    m = re.match(r"^短视频《(.+?)》(?:\s*高清终版竖版)?$", t)
    if m:
        t = m.group(1).strip()
    else:
        t = re.sub(r"\s*高清终版竖版\s*$", "", t).strip()
    return t or raw.strip()


def merge_upstream_videos(grade1_videos: list, orig_videos: list) -> list:
    by_id = {}
    order = []
    for v in grade1_videos:
        vid = v["id"]
        if vid not in by_id:
            by_id[vid] = dict(v)
            order.append(vid)
    for v in orig_videos:
        vid = v["id"]
        if vid in by_id:
            kept = by_id[vid]
            for extra_key in ("page", "orig"):
                if extra_key in v and v[extra_key] and not kept.get(extra_key):
                    kept[extra_key] = v[extra_key]
        else:
            by_id[vid] = dict(v)
            order.append(vid)
    return [by_id[vid] for vid in order]


def convert_new_picks(picks: list) -> list:
    result = []
    for item in picks:
        group = item["group"]
        if group not in GROUP_RULES:
            raise ValueError(f"未知分组: {group} ({item['id']})")
        rule = GROUP_RULES[group]
        raw_title = item["title"]
        caution = rule["caution"]
        if group == "叫叫科普" and "竖版" in raw_title:
            caution = "竖屏视频，两边会有黑边。"
        vid = item["id"]
        reason = NEW_REASONS.get(vid)
        if not reason:
            raise ValueError(f"缺少推荐理由: {vid} {raw_title}")
        result.append({
            "id": vid,
            "title": clean_title(raw_title),
            "origTitle": raw_title,
            "url": f"https://www.bilibili.com/video/{vid}",
            "channel": item["channel"],
            "channelUrl": item["channelUrl"],
            "category": rule["category"],
            "minAge": rule["minAge"],
            "caution": caution,
            "reason": reason,
            "cover": normalize_cover(item.get("pic", "")),
            "duration": item["duration"],
        })
    return result


def build_stages(grade1_path: dict, orig_path: dict) -> list:
    g1_stages = [json.loads(json.dumps(st)) for st in grade1_path["stages"]]
    if len(g1_stages) != 6:
        raise ValueError(f"一年级版应有 6 关，实际为 {len(g1_stages)} 关")
    g1_stages[3]["items"].extend(STAGE4_EXTRA_ITEMS)

    orig_stages = orig_path["stages"]
    if len(orig_stages) != 9:
        raise ValueError(f"原版应有 9 关，实际为 {len(orig_stages)} 关")

    def merge_stage_items(stage_slice):
        items = []
        seen = set()
        for st in stage_slice:
            for it in st.get("items", []):
                if it["id"] not in seen:
                    seen.add(it["id"])
                    items.append({"id": it["id"], "note": it.get("note", "")})
        return items

    stage8 = {
        "icon": "🤖",
        "name": "长大再看：AI 和科学",
        "age": "三年级以后",
        "goal": "先看看 AI 能做什么、怎么学习，再像科学家一样做实验、学数学和动手编程。",
        "mission": {
            "text": "提一个你也不知道答案的科学小问题，先猜一猜，再和爸爸一起动手试几次验证。"
        },
        "later": True,
        "items": merge_stage_items(orig_stages[0:5]),
    }

    stage9 = {
        "icon": "🎓",
        "name": "长大再看：深度学习",
        "age": "小学毕业以后",
        "goal": "弄明白计算机怎么工作，一步步看懂神经网络和 GPT，以后还能亲手写出来。",
        "mission": {
            "text": "学完一节后试着用自己的话讲给爸爸听，讲不清的地方再回头看一遍。"
        },
        "later": True,
        "items": merge_stage_items(orig_stages[5:9]),
    }

    return g1_stages + [STAGE7, stage8, stage9]


def merge_channels(grade1_channels: list, orig_channels: list) -> list:
    merged = []
    seen = set()
    for ch in grade1_channels + orig_channels + NEW_CHANNELS:
        name = ch["name"]
        if name not in seen:
            seen.add(name)
            merged.append(dict(ch))
    return merged


def merge_tiers(grade1_tiers: list, orig_tiers: list) -> list:
    tier_order = []
    by_tier = {}
    for src in (grade1_tiers, orig_tiers):
        for t in src:
            code = t["tier"]
            if code not in by_tier:
                tier_order.append(code)
                by_tier[code] = {
                    "tier": code,
                    "label": t["label"],
                    "items": [],
                    "_seen": set(),
                }
            bucket = by_tier[code]
            for it in t.get("items", []):
                name = it["name"]
                if name not in bucket["_seen"]:
                    bucket["_seen"].add(name)
                    bucket["items"].append(dict(it))
    out = []
    for code in tier_order:
        b = by_tier[code]
        out.append({"tier": b["tier"], "label": b["label"], "items": b["items"]})
    return out


def validate(data: dict, expected_total: int) -> None:
    errors = []
    videos = data["videos"]
    if len(videos) != expected_total:
        errors.append(f"视频总数不符：期望 {expected_total}，实际 {len(videos)}")

    seen_ids = set()
    required = ("id", "title", "url", "channel", "channelUrl", "category", "minAge", "reason", "cover", "duration")
    for v in videos:
        vid = v.get("id")
        if not vid:
            errors.append("存在空 id 的视频")
            continue
        if vid in seen_ids:
            errors.append(f"视频 id 重复: {vid}")
        seen_ids.add(vid)
        for field in required:
            val = v.get(field)
            if field == "cover" and val == "":
                # 封面地址不合格时按约定留空：页面会显示空白卡片，不该让整包构建失败
                print(f"提示：视频 {vid} 没有可用封面，已留空", file=sys.stderr)
                continue
            if val is None or val == "" or (field == "duration" and val <= 0):
                errors.append(f"视频 {vid} 缺少或无效必填字段 {field}: {val!r}")
        if "caution" not in v or v["caution"] is None:
            errors.append(f"视频 {vid} 缺少 caution 字段")

    stages = data["path"]["stages"]
    if len(stages) != 9:
        errors.append(f"关卡数应为 9，实际为 {len(stages)}")
    else:
        s4_tail = [it["id"] for it in stages[3]["items"][-3:]]
        want_tail = ["BV1yD421p71i", "BV1Js421M7rK", "BV1CLniz6EAR"]
        if s4_tail != want_tail:
            errors.append(f"第 4 关末尾 3 条不符：期望 {want_tail}，实际 {s4_tail}")
        if len(stages[6]["items"]) != 8:
            errors.append(f"第 7 关应有 8 条视频，实际为 {len(stages[6]['items'])}")

    for idx, st in enumerate(stages, 1):
        icon = st.get("icon", "")
        if icon not in EMOJI_WHITELIST:
            errors.append(f"第 {idx} 关 icon 不在白名单内: {icon!r}")
        for it in st.get("items", []):
            if it["id"] not in seen_ids:
                errors.append(f"第 {idx} 关引用了不存在的视频 id: {it['id']}")

    raw_json = json.dumps(data, ensure_ascii=False)
    for bad in ("🤩", "🧠"):
        if bad in raw_json:
            errors.append(f"输出数据包含不允许的表情: {bad}")

    if errors:
        for e in errors:
            print("ERROR:", e, file=sys.stderr)
        sys.exit(1)


def main() -> None:
    orig = load_data_js(ORIG_DATA)
    grade1 = load_data_js(GRADE1_DATA)
    picks = json.loads(NEW_PICKS.read_text(encoding="utf-8"))

    upstream_videos = merge_upstream_videos(grade1["videos"], orig["videos"])
    new_videos = convert_new_picks(picks)

    # 合并并按 id 防重
    all_raw = []
    seen = set()
    for v in upstream_videos + new_videos:
        if v["id"] in seen:
            raise ValueError(f"新增视频与上游重复: {v['id']}")
        seen.add(v["id"])
        all_raw.append(v)

    # 按分类顺序组织，同一分类内按 minAge 升序（稳定排序保留原顺序）
    by_cat = {}
    for v in all_raw:
        by_cat.setdefault(v["category"], []).append(v)

    categories = [c for c in CATEGORY_ORDER if by_cat.get(c)]
    for c in by_cat:
        if c not in categories:
            categories.append(c)

    sorted_videos = []
    for c in categories:
        cat_list = sorted(by_cat[c], key=lambda x: x.get("minAge", 0))
        sorted_videos.extend(cat_list)

    stages = build_stages(grade1["path"], orig["path"])
    built_str = date.today().isoformat()

    tips = [
        "每次看 1～2 条就停。一条看完，比一口气滑很多条更好。",
        "请坐在孩子旁边。标了「请爸爸陪看」的，是稍长或有实拍、实验画面的片子。",
        "动手任务都在家里做：折纸、找地图、数一数、用水盆试一试。爸爸要在场，不要模仿刀、锯和火。",
        "前 7 关一年级起就能看，第 8、9 关留给长大以后慢慢看。",
        "看完进度保存在这台电视本地，覆盖安装新版本不会丢失。",
    ]

    tier_gaps = []
    for g in grade1.get("tierGaps", []) + orig.get("tierGaps", []):
        if g not in tier_gaps:
            tier_gaps.append(g)

    data = {
        "site": {
            "curator": "爸爸",
            "curatorHandle": "",
            "curatorUrl": "",
            "audience": "一年级起",
            "timezone": "Asia/Shanghai",
        },
        "videos": sorted_videos,
        "channels": merge_channels(grade1.get("channels", []), orig.get("channels", [])),
        "categories": categories,
        "built": built_str,
        "path": {
            "title": "从好奇到看世界",
            "intro": "给一年级起排的 9 关成长路线：前 7 关现在就能和爸爸一起看，后 2 关留给长大以后。",
            "tips": tips,
            "stages": stages,
        },
        "tiers": merge_tiers(grade1.get("tiers", []), orig.get("tiers", [])),
        "originals": orig.get("originals", []),
        "tierGaps": tier_gaps,
        "tierSource": {
            "title": "改编自 limin112/bilipicks 与 ysmo/bilipicks-grade1，并补充人文地理与生活科普",
            "url": "https://github.com/limin112/bilipicks",
            "checked": built_str,
        },
    }

    expected_total = len(upstream_videos) + len(new_videos)
    validate(data, expected_total)

    OUT_DATA.parent.mkdir(parents=True, exist_ok=True)
    line = "const DATA = " + json.dumps(data, ensure_ascii=False, separators=(",", ":")) + ";\n"
    OUT_DATA.write_text(line, encoding="utf-8")
    print(f"已生成 {OUT_DATA}：{len(sorted_videos)} 条视频，{len(stages)} 关，{len(categories)} 个分类。")


if __name__ == "__main__":
    main()
