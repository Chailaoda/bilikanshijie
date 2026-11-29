package com.home.kanshijie;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * BILIBILI看世界 安卓电视外壳：全屏 WebView 打开内置在 APK assets 里的 tv.html 与 data.js。
 *
 * 通过 shouldInterceptRequest 把 https://kanshijie.app/ 映射到 assets，
 * 页面拥有稳定的 https 源（localStorage 不会丢，B 站嵌入播放器也能拿到正常的 Referer）。
 *
 * 遥控器按键转成 tvKey('left' / 'ok' / 'back' …) 调页面里的函数：
 * 焦点不会掉进 B 站播放器的 iframe 里，孩子也点不到播放器里的推荐视频。
 */
public class MainActivity extends Activity {
    static final String HOME = "https://kanshijie.app/tv.html";
    static final String SITE_HOST = "kanshijie.app";
    // 用安卓 UA 时 B 站嵌入播放器会退回 mp4 直链，CDN 返回 403；用电脑 UA 它会走 DASH，能正常播。
    // 末尾的 BiliPicksTV/版本号（versionCode）让页面知道自己在应用里。
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/66.0.3359.158 Safari/537.36 BiliPicksTV/";

    WebView web;
    FrameLayout root;
    HdPlayback hd;
    String hdRequest;
    final AtomicBoolean hdSyncPosted = new AtomicBoolean();
    final AtomicBoolean hdSyncDirty = new AtomicBoolean();
    String startUrl = HOME;
    boolean offline;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // 留着远程调试：电脑上 adb forward 之后能用 Chrome DevTools 看页面
        WebView.setWebContentsDebuggingEnabled(true);

        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B1220);
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.requestFocus(); // 按键在 dispatchKeyEvent 里就截下转给页面了；WebView 要有焦点，补的空格才进得去

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);           // 看完进度存在 localStorage
        s.setMediaPlaybackRequiresUserGesture(false); // 打开就播，不用先点一下
        s.setUserAgentString(UA + versionCode());
        s.setUseWideViewPort(true);             // 按页面的 <meta viewport> 排版，不自动缩小去塞超宽的内容
        s.setLoadWithOverviewMode(false);
        s.setTextZoom(100);                     // 不跟系统字体大小走，电视版自己按屏幕宽度定字号

        loadListIds();
        web.setWebViewClient(new Client(this));
        web.setWebChromeClient(new Chrome());
        web.addJavascriptInterface(new AppBridge(this), "BiliPicksApp");
        hd = new HdPlayback(this, root, new HdEvents(this));

        // 发布版只打开内置页面，不接受外部传入的地址（调试局域网页面请用原版 BiliPicks 应用）
        web.loadUrl(startUrl);
    }

    /** 只放行本地虚拟域名 kanshijie.app 和调试时的局域网 http 地址 */
    static final Pattern LAN_IP = Pattern.compile("^(192\\.168\\.\\d{1,3}\\.\\d{1,3}|10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3})$");

    static boolean allowed(Uri u) {
        if (u == null) return false;
        String host = u.getHost();
        if (host == null) return false;
        if (SITE_HOST.equals(host)) return "https".equals(u.getScheme());
        // 只认字面量的局域网 IPv4 地址（调试用），像 10.example.com 这样的域名不放行
        return "http".equals(u.getScheme()) && LAN_IP.matcher(host).matches();
    }

    // ---------- 只许播清单里的视频 ----------
    // 启动时从内置的 data.js 里读出所有 BV 号。播放器框架里换成别的视频（推荐、连播）一律拦下。
    static final Set<String> LIST_PARTS = new HashSet<String>();
    static final Pattern BVID = Pattern.compile("BV[0-9A-Za-z]{10}");

    void loadListIds() {
        Set<String> parts = new HashSet<String>();
        try (InputStream is = getAssets().open("data.js")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
            String data = new String(bo.toByteArray(), "UTF-8");
            int start = data.indexOf('{'), end = data.lastIndexOf('}');
            if (start < 0 || end < start) throw new JSONException("缺少节目单");
            JSONArray videos = new JSONObject(data.substring(start, end + 1)).getJSONArray("videos");
            for (int i = 0; i < videos.length(); i++) {
                JSONObject video = videos.getJSONObject(i);
                String bvid = video.getString("id");
                int page = video.optInt("page", 1);
                if (BVID.matcher(bvid).matches() && page > 0) parts.add(bvid + ":" + page);
            }
        } catch (IOException | JSONException e) { parts.clear(); }
        synchronized (LIST_PARTS) { LIST_PARTS.clear(); LIST_PARTS.addAll(parts); }
    }

    static boolean listed(String bvid, int page) {
        if (bvid == null || !BVID.matcher(bvid).matches() || page < 1) return false;
        synchronized (LIST_PARTS) { return LIST_PARTS.contains(bvid + ":" + page); }
    }

    static WebResourceResponse blocked(int code, String reason) {
        return new WebResourceResponse("text/html", "utf-8", code, reason, null,
                new ByteArrayInputStream(new byte[0]));
    }

    // ---------- 遥控器 ----------
    static String keyName(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return "left";
            case KeyEvent.KEYCODE_DPAD_RIGHT: return "right";
            case KeyEvent.KEYCODE_DPAD_UP: return "up";
            case KeyEvent.KEYCODE_DPAD_DOWN: return "down";
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: return "ok";
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE: return "back";
            case KeyEvent.KEYCODE_MENU: return "menu";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return "playpause";
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "next";
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "prev";
            default: return null;
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        // 自己补按给播放器的键，播放器没「吃掉」时老 WebView 会再交回 Activity，认出来丢掉
        if (e.getScanCode() == SYNTH_SCAN) return true;
        String name = keyName(e.getKeyCode());
        if (name == null) return super.dispatchKeyEvent(e); // 音量键等交给系统
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        // 确认键、返回键长按不重复触发；方向键按住可以连续移动
        if (e.getRepeatCount() > 0 && (name.equals("ok") || name.equals("back") || name.equals("menu"))) return true;
        if (offline) {
            if (name.equals("ok")) { offline = false; web.loadUrl(startUrl); }
            else if (name.equals("back")) finish();
            return true;
        }
        web.evaluateJavascript("window.tvKey ? tvKey('" + name + "') : 'none'", (ValueCallback<String>) new KeyResult(this, name, e));
        return true;
    }

    // 注意：这里故意用不带泛型的 ValueCallback，也不用匿名类 / 非静态内部类。
    // JDK 21 的 javac 会给泛型桥接方法、内部类构造器写出没有名字的 MethodParameters，build-tools 34 的 d8 读到就崩。
    @SuppressWarnings({"rawtypes", "unchecked"})
    static class KeyResult implements ValueCallback {
        final MainActivity a; final String key; final KeyEvent ev;
        KeyResult(MainActivity a, String key, KeyEvent ev) { this.a = a; this.key = key; this.ev = ev; }
        @Override public void onReceiveValue(Object o) {
            String r = String.valueOf(o);
            boolean noTv = "\"none\"".equals(r) || "null".equals(r);
            if ("\"exit\"".equals(r)) {
                a.finish();
            } else if ("\"hd-pause\"".equals(r) || "\"hd-resume\"".equals(r)) {
                a.hd.setPaused("\"hd-pause\"".equals(r));
            } else if ("\"hd-seek+\"".equals(r) || "\"hd-seek-\"".equals(r)) {
                a.hd.seekBy("\"hd-seek+\"".equals(r) ? 5000 : -5000);
            } else if ("\"space\"".equals(r)) {
                a.pressKey(KeyEvent.KEYCODE_SPACE);
            } else if ("\"seek+\"".equals(r)) {
                a.pressKey(KeyEvent.KEYCODE_DPAD_RIGHT);
            } else if ("\"seek-\"".equals(r)) {
                a.pressKey(KeyEvent.KEYCODE_DPAD_LEFT);
            } else if (noTv && "back".equals(key)) {
                if (a.web.canGoBack()) a.web.goBack(); else a.finish();
            } else if (noTv) {
                a.web.dispatchKeyEvent(ev);
                a.web.dispatchKeyEvent(KeyEvent.changeAction(ev, KeyEvent.ACTION_UP));
            }
        }
    }

    /**
     * 页面已经把焦点放到播放器 iframe 上，这里往 WebView 里补按一个键：
     * 空格 = 暂停 / 继续，→ / ← = 快进 / 快退 5 秒。
     */
    static final int SYNTH_SCAN = 0xB1B1;

    void pressKey(int code) {
        long t = SystemClock.uptimeMillis();
        web.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, SYNTH_SCAN));
        web.dispatchKeyEvent(new KeyEvent(t, t + 30, KeyEvent.ACTION_UP, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, SYNTH_SCAN));
    }

    int versionCode() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }

    String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    static class AppBridge {
        final MainActivity a;
        AppBridge(MainActivity a) { this.a = a; }
        @JavascriptInterface public int versionCode() { return a.versionCode(); }
        @JavascriptInterface public String versionName() { return a.versionName(); }
        // 外链 iframe 也能发信号，播放参数只由应用从内置首页读取。
        @JavascriptInterface public void playbackChanged() { a.syncHd(); }
    }

    void syncHd() {
        hdSyncDirty.set(true);
        if (hdSyncPosted.compareAndSet(false, true)) runOnUiThread(new HdSync(this));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static final class HdSync implements Runnable, ValueCallback {
        final MainActivity a;
        HdSync(MainActivity a) { this.a = a; }
        @Override public void run() {
            a.hdSyncDirty.set(false);
            if (!a.onHomePage()) { finish(); return; }
            a.web.evaluateJavascript("window.hdRequest ? hdRequest() : null", this);
        }
        @Override public void onReceiveValue(Object result) {
            String value = String.valueOf(result);
            try {
                if (!a.onHomePage() || a.hdSyncDirty.get()) return;
                if ("null".equals(value)) {
                    a.hdRequest = null;
                    a.hd.stop();
                    return;
                }
                JSONObject request = new JSONObject(value);
                String id = request.getString("id");
                String bvid = request.getString("bvid");
                int page = request.getInt("page");
                if (!id.matches("[1-9][0-9]{0,15}") || id.equals(a.hdRequest)) return;
                a.hdRequest = id;
                if (listed(bvid, page)) a.hd.start(id, bvid, page, request.getBoolean("paused"));
                else {
                    a.hd.stop();
                    new HdEvents(a).onFallback(id);
                }
            } catch (JSONException e) { a.hdRequest = null; a.hd.stop(); }
            finally { finish(); }
        }
        void finish() {
            a.hdSyncPosted.set(false);
            if (a.hdSyncDirty.get()) a.syncHd();
        }
    }

    boolean onHomePage() { return web != null && HOME.equals(web.getUrl()); }

    static final class HdEvents implements HdPlayback.Listener {
        final MainActivity a;
        HdEvents(MainActivity a) { this.a = a; }
        void send(String request, String function, String args) {
            if (request.equals(a.hdRequest) && a.onHomePage()) {
                a.web.evaluateJavascript(function + "(" + JSONObject.quote(request) + args + ")", null);
            }
        }
        @Override public void onReady(String request, int width, int height) { send(request, "hdReady", "," + width + "," + height); }
        @Override public void onProgress(String request, long positionMs, long durationMs, boolean ended) {
            send(request, "hdProgress", "," + positionMs + "," + durationMs + "," + ended);
        }
        @Override public void onFallback(String request) { send(request, "hdFallback", ""); }
    }

    // ---------- 网页与本地 assets 映射 ----------
    static class Client extends WebViewClient {
        final MainActivity a;
        Client(MainActivity a) { this.a = a; }

        private WebResourceResponse interceptUri(Uri u) {
            if (u == null) return null;
            String host = u.getHost();
            if (host == null) return null;
            // 播放器：只放行清单里的 BV 号（推荐、连播、aid 形式的链接都拦下）
            if ("player.bilibili.com".equals(host)) {
                String p = u.getPath();
                if (p != null && p.indexOf("player.html") >= 0) {
                    // 页面只会用 bvid 打开播放器；带了 aid / cid / episodeId / seasonId 这类参数时 B 站会优先播它们，一律拦下
                    for (String k : u.getQueryParameterNames()) {
                        String lk = k.toLowerCase(Locale.ROOT);
                        if (lk.equals("aid") || lk.equals("cid") || lk.equals("page") || lk.startsWith("episode") || lk.startsWith("season")
                                || lk.equals("ep_id") || lk.equals("season_id")) return blocked(403, "Forbidden");
                    }
                    List<String> ids = u.getQueryParameters("bvid"), parts = u.getQueryParameters("p");
                    if (ids.size() != 1 || parts.size() > 1) return blocked(403, "Forbidden");
                    try {
                        if (!listed(ids.get(0), parts.isEmpty() ? 1 : Integer.parseInt(parts.get(0)))) return blocked(403, "Forbidden");
                    } catch (NumberFormatException e) { return blocked(403, "Forbidden"); }
                }
                return null;
            }
            // B 站的视频页、个人空间、搜索、短链：在任何框架里都不许打开
            if ("b23.tv".equals(host) || "space.bilibili.com".equals(host) || "search.bilibili.com".equals(host)) return blocked(403, "Forbidden");
            if (("www.bilibili.com".equals(host) || "m.bilibili.com".equals(host)) && u.getPath() != null
                    && (u.getPath().startsWith("/video/") || u.getPath().startsWith("/bangumi/"))) return blocked(403, "Forbidden");
            if (!SITE_HOST.equals(host)) return null;
            String path = u.getPath();
            if (path == null || path.length() == 0 || "/".equals(path)) path = "/tv.html";
            while (path.startsWith("/")) path = path.substring(1);
            if (path.indexOf("..") >= 0) return blocked(404, "Not Found");
            String mime = "application/octet-stream";
            if (path.endsWith(".html") || path.endsWith(".htm")) mime = "text/html";
            else if (path.endsWith(".js")) mime = "application/javascript";
            else if (path.endsWith(".css")) mime = "text/css";
            else if (path.endsWith(".json")) mime = "application/json";
            try {
                InputStream is = a.getAssets().open(path);
                return new WebResourceResponse(mime, "utf-8", is);
            } catch (IOException e) {
                // 虚拟域名下找不到的路径一律本地 404，绝不回落到真实网络
                return blocked(404, "Not Found");
            }
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
            WebResourceResponse res = interceptUri(req.getUrl());
            if (res != null) return res;
            return super.shouldInterceptRequest(v, req);
        }

        @SuppressWarnings("deprecation")
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, String url) {
            WebResourceResponse res = interceptUri(url == null ? null : Uri.parse(url));
            if (res != null) return res;
            return super.shouldInterceptRequest(v, url);
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
            // 播放器里的「去 B 站看」「相关推荐」之类都拦下，不离开应用
            return req.isForMainFrame() && !allowed(req.getUrl());
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
            if (!req.isForMainFrame()) return;
            a.offline = true;
            String html = "<html><body style='margin:0;background:#0b1220;color:#c3cede;font:28px sans-serif;"
                    + "display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh'>"
                    + "<b style='font-size:40px;color:#fff;margin-bottom:20px'>连不上网</b>"
                    + "连不上网，检查一下电视的网络，然后按 OK 重试</body></html>";
            v.loadDataWithBaseURL(null, html, "text/html", "utf-8", null);
        }
    }

    static class Chrome extends WebChromeClient {
        // 老 WebView 在设置了 WebChromeClient 之后，默认视频封面是 null，页面里一出现 <video> 就崩
        @Override public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
    }

    @Override protected void onPause() { super.onPause(); hd.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); hd.onResume(); }
    @Override protected void onDestroy() {
        hd.close();
        root.removeView(web);
        web.destroy();
        web = null;
        super.onDestroy();
    }
}
