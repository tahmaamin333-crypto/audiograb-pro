package com.amin.audiograbpro;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts a TikTok video's direct stream URLs from the public video page. */
public class TikTok {
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3";

    public static class Result {
        public String title = "";
        public String videoUrl;
        public String audioUrl;
        public String cover;
        public long duration;
    }

    public static Result extract(String pageUrl, android.content.Context ctx) throws Exception {
        String html = get(pageUrl);
        AGLog.add(ctx, "tiktok", "page bytes=" + html.length());
        Result r = new Result();
        JSONObject item = null;
        Matcher m = Pattern.compile("<script id=\"__UNIVERSAL_DATA_FOR_REHYDRATION__\" type=\"application/json\">(.*?)</script>", Pattern.DOTALL).matcher(html);
        if (m.find()) {
            JSONObject root = new JSONObject(m.group(1));
            JSONObject scope = root.optJSONObject("__DEFAULT_SCOPE__");
            if (scope != null) {
                JSONObject detail = scope.optJSONObject("webapp.video-detail");
                if (detail != null) {
                    JSONObject info = detail.optJSONObject("itemInfo");
                    if (info != null) item = info.optJSONObject("itemStruct");
                }
            }
        }
        if (item == null) {
            Matcher s = Pattern.compile("<script id=\"SIGI_STATE\" type=\"application/json\">(.*?)</script>", Pattern.DOTALL).matcher(html);
            if (s.find()) {
                JSONObject root = new JSONObject(s.group(1));
                JSONObject mod = root.optJSONObject("ItemModule");
                if (mod != null) {
                    java.util.Iterator<String> it = mod.keys();
                    if (it.hasNext()) item = mod.optJSONObject(it.next());
                }
            }
        }
        AGLog.add(ctx, "tiktok", "itemStruct " + (item != null ? "found" : "missing"));
        if (item == null) throw new Exception("TikTok page did not contain video data (video may be private or region-locked)");

        r.title = item.optString("desc", "").trim();
        JSONObject video = item.optJSONObject("video");
        if (video != null) {
            r.videoUrl = video.optString("playAddr", null);
            if (r.videoUrl == null || r.videoUrl.length() == 0) {
                String d = video.optString("downloadAddr", null);
                if (d != null && d.length() > 0) r.videoUrl = d;
            }
            r.duration = video.optLong("duration", 0);
            r.cover = video.optString("cover", video.optString("originCover", ""));
        }
        JSONObject music = item.optJSONObject("music");
        if (music != null) r.audioUrl = music.optString("playUrl", null);
        AGLog.add(ctx, "tiktok", "playAddr " + (r.videoUrl != null && r.videoUrl.length() > 0 ? "ok" : "missing") + " dur=" + r.duration);
        if (r.videoUrl == null || r.videoUrl.length() == 0) throw new Exception("no playable stream found on the TikTok page");
        if (r.title.length() == 0) r.title = "tiktok_" + item.optString("id", String.valueOf(System.currentTimeMillis()));
        return r;
    }

    static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
        int code = c.getResponseCode();
        if (code >= 400) throw new Exception("TikTok returned HTTP " + code);
        InputStream is = c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), "UTF-8");
    }
}
