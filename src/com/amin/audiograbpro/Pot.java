package com.amin.audiograbpro;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.services.youtube.InnertubeClientRequestInfo;
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider;
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Generates YouTube poTokens with BotGuard running inside a WebView on the device.
 * Ported from NewPipe's PoTokenWebView / PoTokenProviderImpl (GPLv3).
 */
public class Pot implements PoTokenProvider {
    private static final String GOOGLE_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw";
    private static final String REQUEST_KEY = "O43z0dpjhgX20SCx4KAo";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.3";

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CountDownLatch initLatch = new CountDownLatch(1);
    private volatile Exception initError;
    private volatile boolean started;
    private WebView wv;
    private volatile String integrityToken;
    private volatile long expiresAt;
    private volatile CountDownLatch tokenLatch;
    private volatile String tokenResult;
    private volatile Exception tokenError;
    private String visitorData;
    private String streamingPot;

    public static volatile String lastError = null;

    public Pot(Context c) { this.ctx = c; }

    // ---------- initialization ----------
    private void ensureInit() throws Exception {
        if (!started) {
            synchronized (this) {
                if (!started) {
                    started = true;
                    ui.post(new Runnable() { public void run() { boot(); } });
                }
            }
        }
        if (!initLatch.await(70, TimeUnit.SECONDS)) throw new Exception("poToken init timeout");
        if (initError != null) throw initError;
        if (integrityToken == null) throw new Exception("poToken init failed");
        if (System.currentTimeMillis() > expiresAt) throw new Exception("poToken expired");
    }

    private void log(String m) { AGLog.add(ctx, "poToken", m); }

    private void boot() {
        try {
            wv = new WebView(ctx);
            WebSettings s = wv.getSettings();
            s.setJavaScriptEnabled(true);
            s.setBlockNetworkLoads(true);
            s.setUserAgentString(USER_AGENT);
            wv.addJavascriptInterface(new Js(), "PoTokenWebView");
            wv.setWebChromeClient(new WebChromeClient() {
                @Override public boolean onConsoleMessage(ConsoleMessage m) {
                    if (m.message() != null && m.message().contains("Uncaught")) {
                        fail(new Exception("webview js error: " + m.message()));
                    }
                    return true;
                }
            });
            String html = readAsset("po_token.html");
            html = html.replaceFirst("</script>", "\nPoTokenWebView.downloadAndRunBotguard()</script>");
            wv.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "utf-8", null);
        } catch (Throwable t) {
            fail(t instanceof Exception ? (Exception) t : new Exception(t));
        }
    }

    private String readAsset(String name) throws Exception {
        InputStream is = ctx.getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private void fail(Exception e) {
        lastError = "init: " + e.getMessage();
        log("FAIL " + AGLog.head(e.getMessage(), 120));
        if (initError == null) initError = e;
        initLatch.countDown();
        CountDownLatch l = tokenLatch;
        if (l != null) { tokenError = e; l.countDown(); }
    }

    private void eval(final String js) {
        ui.post(new Runnable() { public void run() { try { wv.evaluateJavascript(js, null); } catch (Throwable ignored) {} } });
    }

    // ---------- JS bridge ----------
    public class Js {
        @JavascriptInterface
        public void downloadAndRunBotguard() {
            new Thread(new Runnable() { public void run() {
                try {
                    String resp = postBotguard("https://www.youtube.com/api/jnn/v1/Create", "[ \"" + REQUEST_KEY + "\" ]");
                    log("Create HTTP 200, bytes=" + resp.length());
                    final String parsed = parseChallengeData(resp);
                    log("challenge parsed ok");
                    eval("try{data=" + parsed + ";runBotGuard(data).then(function(result){this.webPoSignalOutput=result.webPoSignalOutput;PoTokenWebView.onRunBotguardResult(result.botguardResponse)},function(error){PoTokenWebView.onJsInitializationError(error+'\\n'+error.stack)})}catch(error){PoTokenWebView.onJsInitializationError(error+'\\n'+error.stack)}");
                } catch (Exception e) { fail(e); }
            }}).start();
        }

        @JavascriptInterface
        public void onJsInitializationError(String err) { fail(new Exception(err)); }

        @JavascriptInterface
        public void onRunBotguardResult(final String botguardResponse) {
            log("BotGuard response bytes=" + (botguardResponse == null ? 0 : botguardResponse.length()));
            new Thread(new Runnable() { public void run() {
                try {
                    String resp = postBotguard("https://www.youtube.com/api/jnn/v1/GenerateIT",
                            "[ \"" + REQUEST_KEY + "\", \"" + botguardResponse + "\" ]");
                    log("GenerateIT HTTP 200, bytes=" + resp.length());
                    JSONArray arr = new JSONArray(resp);
                    String tokenB64 = null;
                    long ttl = 0;
                    for (int i = 0; i < arr.length(); i++) {
                        Object v = arr.opt(i);
                        if (v instanceof String && tokenB64 == null && ((String) v).length() > 20) tokenB64 = (String) v;
                        if (v instanceof Number && ttl == 0) ttl = ((Number) v).longValue();
                    }
                    if (tokenB64 == null) throw new Exception("no integrity token in GenerateIT response");
                    log("integrity token ok, ttl=" + ttl + "s");
                    final String token = base64ToU8(tokenB64);
                    expiresAt = System.currentTimeMillis() + Math.max(60, ttl - 600) * 1000L;
                    ui.post(new Runnable() { public void run() {
                        try {
                            wv.evaluateJavascript("this.integrityToken = " + token, null);
                            integrityToken = token;
                            initLatch.countDown();
                        } catch (Throwable t) { fail(new Exception(t)); }
                    }});
                } catch (Exception e) { fail(e); }
            }}).start();
        }

        @JavascriptInterface
        public void onObtainPoTokenResult(String identifier, String u8) {
            try { tokenResult = u8ToBase64(u8); log("poToken ok for " + AGLog.head(identifier, 14)); }
            catch (Throwable t) { tokenError = new Exception(t); log("poToken decode FAIL " + AGLog.head(String.valueOf(t), 80)); }
            CountDownLatch l = tokenLatch;
            if (l != null) l.countDown();
        }

        @JavascriptInterface
        public void onObtainPoTokenError(String identifier, String err) {
            tokenError = new Exception(err);
            log("obtainPoToken FAIL " + AGLog.head(err, 80));
            CountDownLatch l = tokenLatch;
            if (l != null) l.countDown();
        }
    }

    private String postBotguard(String url, String body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setDoOutput(true);
        c.setRequestProperty("User-Agent", USER_AGENT);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Content-Type", "application/json+protobuf");
        c.setRequestProperty("x-goog-api-key", GOOGLE_API_KEY);
        c.setRequestProperty("x-user-agent", "grpc-web-javascript/0.1");
        OutputStream os = c.getOutputStream();
        os.write(body.getBytes("UTF-8"));
        os.close();
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
        }
        if (code != 200) throw new Exception("botguard http " + code);
        return new String(bos.toByteArray(), "UTF-8");
    }

    // ---------- token generation ----------
    private String generate(String identifier) throws Exception {
        ensureInit();
        CountDownLatch l = new CountDownLatch(1);
        tokenLatch = l;
        tokenResult = null;
        tokenError = null;
        String u8 = stringToU8(identifier);
        String js = "try{identifier=" + JSONObject.quote(identifier) + ";u8Identifier=" + u8
                + ";poTokenU8=obtainPoToken(webPoSignalOutput, integrityToken, u8Identifier);poTokenU8String='';"
                + "for(i=0;i<poTokenU8.length;i++){if(i!=0)poTokenU8String+=',';poTokenU8String+=poTokenU8[i]}"
                + "PoTokenWebView.onObtainPoTokenResult(identifier,poTokenU8String)}"
                + "catch(error){PoTokenWebView.onObtainPoTokenError(identifier,error+'\\n'+error.stack)}";
        eval(js);
        if (!l.await(30, TimeUnit.SECONDS)) throw new Exception("poToken generation timeout");
        if (tokenError != null) throw tokenError;
        if (tokenResult == null) throw new Exception("empty poToken");
        return tokenResult;
    }

    @Override
    public PoTokenResult getWebClientPoToken(String videoId) {
        try {
            ensureInit();
            InnertubeClientRequestInfo ci = InnertubeClientRequestInfo.ofWebClient();
            ci.clientInfo.clientVersion = YoutubeParsingHelper.getClientVersion();
            String vd = YoutubeParsingHelper.getVisitorDataFromInnertube(ci,
                    NewPipe.getPreferredLocalization(), NewPipe.getPreferredContentCountry(),
                    YoutubeParsingHelper.getYouTubeHeaders(), YoutubeParsingHelper.YOUTUBEI_V1_URL, null, false);
            synchronized (this) {
                if (vd != null && !vd.equals(visitorData)) {
                    streamingPot = generate(vd);
                    visitorData = vd;
                }
                if (streamingPot == null) {
                    streamingPot = generate(vd);
                    visitorData = vd;
                }
                String playerPot = generate(videoId);
                return new PoTokenResult(visitorData, playerPot, streamingPot);
            }
        } catch (Throwable t) {
            lastError = "token: " + t.getMessage();
            log("provider FAIL " + AGLog.head(String.valueOf(t.getMessage()), 120));
            return null;
        }
    }

    // ---------- helpers ----------
    static String parseChallengeData(String raw) throws Exception {
        JSONArray scrambled = new JSONArray(raw);
        JSONArray challenge;
        if (scrambled.length() > 1 && scrambled.get(1) instanceof String) {
            challenge = new JSONArray(descramble(scrambled.getString(1)));
        } else {
            challenge = scrambled.getJSONArray(0);
        }
        String messageId = challenge.getString(0);
        String interpreterHash = challenge.getString(3);
        String program = challenge.getString(4);
        String globalName = challenge.getString(5);
        String clientExperimentsStateBlob = challenge.getString(7);
        String safeScript = findString(challenge.optJSONArray(1));
        String trustedUrl = findString(challenge.optJSONArray(2));
        JSONObject interpreter = new JSONObject();
        interpreter.put("privateDoNotAccessOrElseSafeScriptWrappedValue", safeScript);
        interpreter.put("privateDoNotAccessOrElseTrustedResourceUrlWrappedValue", trustedUrl);
        JSONObject o = new JSONObject();
        o.put("messageId", messageId);
        o.put("interpreterJavascript", interpreter);
        o.put("interpreterHash", interpreterHash);
        o.put("program", program);
        o.put("globalName", globalName);
        o.put("clientExperimentsStateBlob", clientExperimentsStateBlob);
        return o.toString();
    }

    private static String findString(JSONArray a) {
        if (a == null) return null;
        for (int i = 0; i < a.length(); i++) {
            Object v = a.opt(i);
            if (v instanceof String) return (String) v;
        }
        return null;
    }

    static String descramble(String s) throws Exception {
        byte[] b = base64Decode(s);
        for (int i = 0; i < b.length; i++) b[i] = (byte) (b[i] + 97);
        return new String(b, "UTF-8");
    }

    static byte[] base64Decode(String s) {
        String m = s.replace('-', '+').replace('_', '/').replace('.', '=');
        return Base64.decode(m, Base64.DEFAULT);
    }

    static String base64ToU8(String b64) {
        byte[] b = base64Decode(b64);
        StringBuilder sb = new StringBuilder("new Uint8Array([");
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(b[i] & 0xFF);
        }
        return sb.append("])").toString();
    }

    static String stringToU8(String s) throws Exception {
        byte[] b = s.getBytes("UTF-8");
        StringBuilder sb = new StringBuilder("new Uint8Array([");
        for (int i = 0; i < b.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(b[i] & 0xFF);
        }
        return sb.append("])").toString();
    }

    static String u8ToBase64(String csv) {
        String[] parts = csv.split(",");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            int v = Integer.parseInt(parts[i].trim());
            out[i] = (byte) v;
        }
        String b = Base64.encodeToString(out, Base64.NO_WRAP);
        return b.replace('+', '-').replace('/', '_');
    }
}
