package com.amin.audiograbpro;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class Engine {
    public static class Item {
        public String label;
        public String url;
        public String ext;
        public String mime;
        public String kind;
        Item(String label, String url, String ext, String mime, String kind) {
            this.label = label; this.url = url; this.ext = ext; this.mime = mime; this.kind = kind;
        }
    }

    private static Context appCtx;
    private static final List<Item> items = new ArrayList<>();
    private static boolean inited;
    private static String lastTitle = "download";

    public static synchronized void init(Context ctx) {
        if (inited) return;
        appCtx = ctx.getApplicationContext();
        if (android.os.Build.VERSION.SDK_INT < 26) {
            throw new IllegalStateException("التطبيق محتاج أندرويد 8 أو أحدث (API 26)");
        }
        NewPipe.init(new NPDownloader());
        try {
            YoutubeStreamExtractor.setPoTokenProvider(new Pot(ctx.getApplicationContext()));
        } catch (Throwable ignored) { }
        inited = true;
    }

    public static synchronized JSONObject analyze(Context ctx, String rawUrl) throws Exception {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (url.length() == 0) throw new Exception("لينك فاضي");
        if (!url.startsWith("http")) url = "https://" + url;
        items.clear();
        AGLog.add(ctx, "analyze", AGLog.head(url, 120));
        String lower = url.toLowerCase();
        if (lower.contains("youtube.com") || lower.contains("youtu.be")) return youtube(url);
        if (lower.contains("tiktok.com")) return tiktok(url);
        return direct(url);
    }

    private static JSONObject wrap(String service, String title, long duration, String thumb, String note) throws Exception {
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("service", service);
        o.put("title", title == null ? "" : title);
        o.put("duration", duration);
        o.put("thumb", thumb == null ? "" : thumb);
        o.put("note", note == null ? "" : note);
        JSONArray arr = new JSONArray();
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            JSONObject s = new JSONObject();
            s.put("i", i);
            s.put("label", it.label);
            s.put("kind", it.kind);
            s.put("ext", it.ext);
            arr.put(s);
        }
        o.put("streams", arr);
        return o;
    }

    private static JSONObject youtube(String url) throws Exception {
        AGLog.add(appCtx, "youtube", "getStreamInfo start");
        StreamingService svc = NewPipe.getServiceByUrl(url);
        StreamInfo info;
        try {
            info = StreamInfo.getInfo(svc, url);
        } catch (Exception e) {
            String why = Pot.lastError;
            throw new Exception(e.getMessage() + (why == null ? " | poToken: مفيش تفاصيل" : " | poToken: " + why));
        }
        String title = info.getName();
        lastTitle = title;
        String thumb = "";
        try {
            if (!info.getThumbnails().isEmpty()) thumb = info.getThumbnails().get(0).getUrl();
        } catch (Throwable ignored) { }

        for (VideoStream v : info.getVideoStreams()) {
            String ext = v.getFormat() == null ? "mp4" : v.getFormat().getSuffix();
            items.add(new Item("فيديو " + v.getResolution() + " — صوت وصورة (" + ext + ")",
                    v.getUrl(), ext, ext.equals("webm") ? "video/webm" : "video/mp4", "video"));
        }
        int only = 0;
        for (VideoStream v : info.getVideoOnlyStreams()) {
            if (only++ >= 3) break;
            String ext = v.getFormat() == null ? "mp4" : v.getFormat().getSuffix();
            items.add(new Item("فيديو بدون صوت " + v.getResolution() + " (" + ext + ")",
                    v.getUrl(), ext, ext.equals("webm") ? "video/webm" : "video/mp4", "video-only"));
        }
        int a = 0;
        for (AudioStream s : info.getAudioStreams()) {
            if (a++ >= 3) break;
            String ext = s.getFormat() == null ? "m4a" : s.getFormat().getSuffix();
            String mime = ext.equals("webm") ? "audio/webm" : (ext.equals("mp3") ? "audio/mpeg" : "audio/mp4");
            items.add(new Item("صوت " + s.getQuality() + " (" + ext + ")", s.getUrl(), ext, mime, "audio"));
        }
        AGLog.add(appCtx, "youtube", "streams: muxed/audio=" + items.size());
        if (items.isEmpty()) {
            throw new Exception("يوتيوب رجّع مفيش ستريمات متاحة. غالبًا محتاج poToken والتوليد فشل على الجهاز ده.");
        }
        String note = "";
        boolean hasMuxed = false;
        for (Item it : items) if ("video".equals(it.kind)) hasMuxed = true;
        if (!hasMuxed) note = "مفيش فيديو بصوت في الستريمات المتاحة؛ نزّل فيديو + صوت لوحدهم.";
        return wrap("youtube", title, info.getDuration(), thumb, note);
    }

    private static JSONObject tiktok(String url) throws Exception {
        TikTok.Result r = TikTok.extract(url, appCtx);
        lastTitle = r.title;
        items.add(new Item("فيديو (mp4)", r.videoUrl, "mp4", "video/mp4", "video"));
        if (r.audioUrl != null && r.audioUrl.length() > 0) {
            items.add(new Item("صوت فقط (m4a)", r.audioUrl, "m4a", "audio/mp4", "audio"));
        }
        return wrap("tiktok", r.title, r.duration, r.cover, "");
    }

    private static JSONObject direct(String url) throws Exception {
        AGLog.add(appCtx, "direct", "HEAD " + AGLog.head(url, 100));
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("HEAD");
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0");
        int code = c.getResponseCode();
        AGLog.add(appCtx, "direct", "HTTP " + code + " type=" + c.getContentType() + " len=" + c.getContentLength());
        if (code >= 400) throw new Exception("اللينك رجّع HTTP " + code);
        String type = c.getContentType() == null ? "" : c.getContentType();
        long len = c.getContentLength();
        String ext = "bin";
        if (type.contains("mpeg") && type.contains("audio")) ext = "mp3";
        else if (type.contains("audio")) ext = "m4a";
        else if (type.contains("mp4") || type.contains("video")) ext = "mp4";
        else if (type.contains("webm")) ext = "webm";
        else {
            String path = new URL(url).getPath();
            int dot = path.lastIndexOf('.');
            if (dot > 0 && dot < path.length() - 1) ext = path.substring(dot + 1).toLowerCase();
        }
        String name = url.substring(url.lastIndexOf('/') + 1);
        if (name.length() == 0) name = "file." + ext;
        lastTitle = name;
        String mime = type.length() > 0 ? type.split(";")[0] : "application/octet-stream";
        items.add(new Item("الملف المباشر (" + ext + (len > 0 ? " — " + human(len) : "") + ")", url, ext, mime, "direct"));
        return wrap("direct", name, 0, "", "");
    }

    public static synchronized Item item(int i) {
        if (i < 0 || i >= items.size()) return null;
        return items.get(i);
    }

    public static synchronized String title() { return lastTitle; }

    public static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format("%.0f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format("%.1f MB", b / 1048576.0);
        return String.format("%.2f GB", b / 1073741824.0);
    }

    public static String download(Context ctx, int index, Saver.Progress p, Cancel c) throws Exception {
        Item it = item(index);
        if (it == null) throw new Exception("اختار صيغة الأول");
        AGLog.add(ctx, "download", it.kind + " " + AGLog.head(it.url, 90));
        HttpURLConnection conn = (HttpURLConnection) new URL(it.url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3");
        int code = conn.getResponseCode();
        AGLog.add(ctx, "download", "HTTP " + code + " len=" + conn.getContentLengthLong());
        if (code >= 400) throw new Exception("السيرفر رفض التنزيل (HTTP " + code + ")");
        long total = conn.getContentLengthLong();
        InputStream in = conn.getInputStream();
        String name = safe(lastTitle) + " [" + it.kind + "]." + it.ext;
        return Saver.save(ctx, name, it.mime, new CancelStream(in, c), total, p);
    }

    public interface Cancel { boolean isCancelled(); }

    static String safe(String s) {
        if (s == null) return "download";
        String t = s.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", " ").trim();
        return t.length() > 70 ? t.substring(0, 70) : t;
    }

    /** Wraps the stream so a cancel request aborts the copy. */
    static class CancelStream extends java.io.FilterInputStream {
        private final Cancel c;
        CancelStream(InputStream in, Cancel c) { super(in); this.c = c; }
        @Override public int read() throws java.io.IOException {
            if (c != null && c.isCancelled()) throw new java.io.IOException("cancelled");
            return super.read();
        }
        @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
            if (c != null && c.isCancelled()) throw new java.io.IOException("cancelled");
            return super.read(b, off, len);
        }
    }
}
