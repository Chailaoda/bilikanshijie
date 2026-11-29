package com.home.kanshijie;

import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;

/** 播放清单已核准的分 P。界面和播放器状态只在主线程更新。 */
final class HdPlayback {
    interface Listener {
        void onReady(String request, int width, int height);
        void onProgress(String request, long positionMs, long durationMs, boolean ended);
        void onFallback(String request);
    }

    private static final int QUALITY_720P = 64;
    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int READ_TIMEOUT_MS = 3500;
    private static final int READY_TIMEOUT_MS = 12000;
    private static final int PROGRESS_INTERVAL_MS = 1000;
    private static final int MAX_JSON_BYTES = 2 * 1024 * 1024;
    private static final String API = "https://api.bilibili.com";
    private static final String VIDEO_REFERER = "https://www.bilibili.com/video/";

    private final MainActivity activity;
    private final FrameLayout root;
    private final Listener listener;
    private final String userAgent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor resolver = new ThreadPoolExecutor(
            2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>());
    private Session current;
    private boolean foreground;
    private boolean closed;

    HdPlayback(MainActivity activity, FrameLayout root, Listener listener) {
        this.activity = activity;
        this.root = root;
        this.listener = listener;
        userAgent = MainActivity.UA + activity.versionCode();
        resolver.allowCoreThreadTimeOut(true);
    }

    void start(String request, String bvid, int page, boolean paused) {
        stop();
        if (closed) return;
        Session session = new Session(this, request, bvid, page, paused);
        current = session;
        root.addView(session.frame, 0, matchParent());
        handler.postAtTime(session.timeout, session, SystemClock.uptimeMillis() + READY_TIMEOUT_MS);
        resolver.execute(session.fetch);
    }

    void stop() {
        Session session = current;
        if (session == null) return;
        current = null;
        handler.removeCallbacksAndMessages(session);
        session.fetch.cancel(true);
        resolver.remove(session.fetch);
        if (session.player != null) {
            session.player.release();
            session.player = null;
        }
        root.removeView(session.frame);
        session.releaseSurface();
    }

    void setPaused(boolean paused) {
        Session session = current;
        if (session == null) return;
        session.paused = paused;
        session.syncPlayback();
    }

    void seekBy(int milliseconds) {
        Session session = current;
        if (session == null || !session.ready || session.ended) return;
        try {
            long base = session.pendingSeekMs >= 0
                    ? session.pendingSeekMs : session.player.getCurrentPosition();
            session.pendingSeekMs = (int) Math.max(0L,
                    Math.min(base + milliseconds, session.durationMs));
            if (session.inFlightSeekMs < 0) session.sendSeek();
        } catch (RuntimeException e) {
            fallback(session);
        }
    }

    void onPause() {
        foreground = false;
        if (current != null) current.syncPlayback();
    }

    void onResume() {
        foreground = true;
        if (current != null) current.syncPlayback();
    }

    void close() {
        closed = true;
        stop();
        resolver.shutdownNow();
    }

    private void fallback(Session session) {
        if (current != session) return;
        stop();
        listener.onFallback(session.request);
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private static final class Session implements TextureView.SurfaceTextureListener,
            MediaPlayer.OnPreparedListener, MediaPlayer.OnVideoSizeChangedListener,
            MediaPlayer.OnErrorListener, MediaPlayer.OnCompletionListener,
            MediaPlayer.OnSeekCompleteListener {

        final HdPlayback owner;
        final String request;
        final String bvid;
        final int page;
        final String referer;
        final long deadline = SystemClock.elapsedRealtime() + READY_TIMEOUT_MS;
        final FrameLayout frame;
        final TextureView texture;
        final FutureTask<Void> fetch;
        final Runnable timeout;
        final Runnable progress;
        Surface surface;
        MediaPlayer player;
        String sourceUrl;
        boolean paused;
        boolean prepared;
        boolean ready;
        boolean playing;
        boolean ended;
        int width;
        int height;
        int durationMs;
        int pendingSeekMs = -1;
        int inFlightSeekMs = -1;

        Session(HdPlayback owner, String request, String bvid, int page, boolean paused) {
            this.owner = owner;
            this.request = request;
            this.bvid = bvid;
            this.page = page;
            this.paused = paused;
            referer = VIDEO_REFERER + bvid + "/";
            frame = new FrameLayout(owner.activity);
            frame.setBackgroundColor(Color.BLACK);
            texture = new TextureView(owner.activity);
            texture.setOpaque(false);
            texture.setSurfaceTextureListener(this);
            frame.addView(texture, matchParent());
            fetch = new FutureTask<Void>(new Resolve(this), null);
            timeout = new Timeout(this);
            progress = new Progress(this);
        }

        boolean active(MediaPlayer candidate) {
            return owner.current == this && player == candidate;
        }

        void sourceResolved(String url) {
            if (owner.current != this) return;
            if (url == null || SystemClock.elapsedRealtime() >= deadline) {
                owner.fallback(this);
                return;
            }
            sourceUrl = url;
            prepareIfPossible();
        }

        void prepareIfPossible() {
            if (sourceUrl == null || surface == null || player != null) return;
            try {
                player = new MediaPlayer();
                player.setOnPreparedListener(this);
                player.setOnVideoSizeChangedListener(this);
                player.setOnErrorListener(this);
                player.setOnCompletionListener(this);
                player.setOnSeekCompleteListener(this);
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build());
                player.setSurface(surface);
                Map<String, String> headers = new HashMap<String, String>();
                headers.put("User-Agent", owner.userAgent);
                headers.put("Referer", referer);
                // Android 播放器自行请求字节范围，禁止媒体连接跳到另一个域名。
                headers.put("android-allow-cross-domain-redirect", "0");
                String url = sourceUrl;
                sourceUrl = null;
                player.setDataSource(owner.activity, Uri.parse(url), headers);
                player.prepareAsync();
            } catch (IOException | RuntimeException e) {
                owner.fallback(this);
            }
        }

        @Override public void onPrepared(MediaPlayer candidate) {
            if (!active(candidate)) return;
            try {
                durationMs = player.getDuration();
                if (durationMs <= 0) {
                    owner.fallback(this);
                    return;
                }
                prepared = true;
                int videoWidth = player.getVideoWidth();
                int videoHeight = player.getVideoHeight();
                if (videoWidth > 0 && videoHeight > 0) {
                    videoSize(videoWidth, videoHeight);
                } else {
                    readyIfPossible();
                }
            } catch (RuntimeException e) {
                owner.fallback(this);
            }
        }

        @Override public void onVideoSizeChanged(MediaPlayer candidate, int width, int height) {
            if (active(candidate) && width > 0 && height > 0) videoSize(width, height);
        }

        void videoSize(int width, int height) {
            this.width = width;
            this.height = height;
            fitTexture();
            readyIfPossible();
        }

        void readyIfPossible() {
            if (!prepared || surface == null || width <= 0 || height <= 0) return;
            // 竖屏同样按短边和长边核实片源的解码尺寸。
            if (Math.min(width, height) < 720 || Math.max(width, height) < 1280) {
                owner.fallback(this);
                return;
            }
            if (ready) return;
            if (SystemClock.elapsedRealtime() >= deadline) {
                owner.fallback(this);
                return;
            }
            ready = true;
            owner.handler.removeCallbacks(timeout);
            syncPlayback();
            if (owner.current != this) return;
            owner.listener.onReady(request, width, height);
            reportProgress();
        }

        void syncPlayback() {
            if (!ready || ended) return;
            boolean shouldPlay = owner.foreground && !paused && surface != null;
            if (playing == shouldPlay) return;
            try {
                if (shouldPlay) player.start();
                else player.pause();
                playing = shouldPlay;
            } catch (RuntimeException e) {
                owner.fallback(this);
            }
        }

        void reportProgress() {
            if (owner.current != this || ended) return;
            try {
                owner.listener.onProgress(request, player.getCurrentPosition(), durationMs, false);
            } catch (RuntimeException e) {
                owner.fallback(this);
                return;
            }
            if (owner.current == this && !ended) {
                owner.handler.postAtTime(progress, this,
                        SystemClock.uptimeMillis() + PROGRESS_INTERVAL_MS);
            }
        }

        @Override public boolean onError(MediaPlayer candidate, int what, int extra) {
            if (active(candidate)) owner.fallback(this);
            return true;
        }

        @Override public void onCompletion(MediaPlayer candidate) {
            if (!active(candidate)) return;
            if (!ready) {
                owner.fallback(this);
                return;
            }
            playing = false;
            ended = true;
            owner.handler.removeCallbacks(progress);
            owner.listener.onProgress(request, durationMs, durationMs, true);
        }

        void sendSeek() {
            inFlightSeekMs = pendingSeekMs;
            player.seekTo(inFlightSeekMs);
        }

        @Override public void onSeekComplete(MediaPlayer candidate) {
            if (!active(candidate) || ended || inFlightSeekMs < 0) return;
            try {
                if (pendingSeekMs != inFlightSeekMs) {
                    sendSeek();
                } else {
                    inFlightSeekMs = -1;
                    pendingSeekMs = -1;
                    owner.handler.removeCallbacks(progress);
                    reportProgress();
                }
            } catch (RuntimeException e) {
                owner.fallback(this);
            }
        }

        void fitTexture() {
            int viewWidth = texture.getWidth();
            int viewHeight = texture.getHeight();
            if (width <= 0 || height <= 0 || viewWidth <= 0 || viewHeight <= 0) return;
            float videoAspect = (float) width / height;
            float viewAspect = (float) viewWidth / viewHeight;
            Matrix transform = new Matrix();
            transform.setScale(Math.min(1f, videoAspect / viewAspect),
                    Math.min(1f, viewAspect / videoAspect), viewWidth / 2f, viewHeight / 2f);
            texture.setTransform(transform);
        }

        void releaseSurface() {
            if (surface == null) return;
            surface.release();
            surface = null;
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture available, int width, int height) {
            if (owner.current != this) return;
            surface = new Surface(available);
            fitTexture();
            if (player == null) {
                prepareIfPossible();
                return;
            }
            try {
                player.setSurface(surface);
                syncPlayback();
                if (owner.current == this) readyIfPossible();
            } catch (RuntimeException e) {
                owner.fallback(this);
            }
        }

        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture available, int width, int height) {
            fitTexture();
        }

        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture destroyed) {
            releaseSurface();
            if (owner.current != this || player == null) return true;
            try {
                syncPlayback();
                if (player != null) player.setSurface(null);
            } catch (RuntimeException e) {
                owner.fallback(this);
            }
            return true;
        }

        @Override public void onSurfaceTextureUpdated(SurfaceTexture updated) {}
    }

    private static final class Timeout implements Runnable {
        private final Session session;
        Timeout(Session session) { this.session = session; }
        @Override public void run() { session.owner.fallback(session); }
    }

    private static final class Progress implements Runnable {
        private final Session session;
        Progress(Session session) { this.session = session; }
        @Override public void run() { session.reportProgress(); }
    }

    private static final class Resolve implements Runnable {
        private final Session session;
        Resolve(Session session) { this.session = session; }

        @Override public void run() {
            String url = null;
            try {
                url = resolveSource(session);
            } catch (Exception e) {
                // 调用方统一回退，日志和界面都不输出片源地址。
            }
            if (!Thread.currentThread().isInterrupted()) {
                session.owner.handler.postAtTime(new Resolved(session, url), session,
                        SystemClock.uptimeMillis());
            }
        }
    }

    private static final class Resolved implements Runnable {
        private final Session session;
        private final String url;
        Resolved(Session session, String url) { this.session = session; this.url = url; }
        @Override public void run() { session.sourceResolved(url); }
    }

    private static String resolveSource(Session session) throws Exception {
        JSONObject video = fetchData(session, "/x/web-interface/view?bvid=" + session.bvid);
        JSONArray pages = video.getJSONArray("pages");
        long cid = 0;
        for (int i = 0; i < pages.length(); i++) {
            JSONObject page = pages.getJSONObject(i);
            if (page.optInt("page") == session.page) {
                cid = page.optLong("cid");
                break;
            }
        }
        if (cid <= 0) return null;
        JSONObject source = fetchData(session, "/x/player/playurl?bvid=" + session.bvid
                + "&cid=" + cid + "&qn=" + QUALITY_720P + "&fnval=1&fourk=0");
        if (source.optInt("quality") != QUALITY_720P || !"mp4720".equals(source.optString("format"))) {
            return null;
        }
        JSONArray files = source.getJSONArray("durl");
        if (files.length() != 1) return null;
        URI url = new URI(files.getJSONObject(0).getString("url"));
        if (url.getHost() == null) return null;
        String host = url.getHost().toLowerCase(Locale.ROOT);
        boolean bilibiliCdn = host.equals("bilivideo.com") || host.endsWith(".bilivideo.com");
        if (!"https".equals(url.getScheme()) || !bilibiliCdn || url.getRawUserInfo() != null
                || url.getRawFragment() != null || (url.getPort() != -1 && url.getPort() != 443)) {
            return null;
        }
        return url.toASCIIString();
    }

    private static JSONObject fetchData(Session session, String path) throws Exception {
        checkDeadline(session);
        HttpsURLConnection connection = (HttpsURLConnection) new URL(API + path).openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", session.owner.userAgent);
            connection.setRequestProperty("Referer", session.referer);
            if (connection.getResponseCode() != 200 || connection.getContentLength() > MAX_JSON_BYTES) {
                throw new IOException("B 站接口响应不可用");
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                while (true) {
                    checkDeadline(session);
                    int count = stream.read(buffer);
                    if (count == -1) break;
                    if (bytes.size() + count > MAX_JSON_BYTES) throw new IOException("B 站接口响应过大");
                    bytes.write(buffer, 0, count);
                }
            }
            JSONObject json = new JSONObject(bytes.toString("UTF-8"));
            if (json.optInt("code", -1) != 0) throw new IOException("B 站接口返回错误");
            return json.getJSONObject("data");
        } finally {
            connection.disconnect();
        }
    }

    private static void checkDeadline(Session session) throws IOException {
        if (Thread.currentThread().isInterrupted() || SystemClock.elapsedRealtime() >= session.deadline) {
            throw new IOException("高清片源查询超时或已取消");
        }
    }
}
