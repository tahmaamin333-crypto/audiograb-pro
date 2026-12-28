package com.amin.audiograbpro;

import android.app.Activity;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONObject;

public class Bridge {
    private final Activity act;
    private final WebView web;
    private volatile boolean cancelled;
    private volatile Thread worker;

    Bridge(Activity a, WebView w) { this.act = a; this.web = w; }

    private void js(final String code) {
        act.runOnUiThread(new Runnable() {
            public void run() {
                try { web.evaluateJavascript(code, null); } catch (Throwable ignored) { }
            }
        });
    }

    private void run(final Runnable r) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try { r.run(); }
                catch (Throwable t) {
                    js("window.AG_onError(" + JSONObject.quote(friendly(t)) + ")");
                }
            }
        });
        worker = t;
        t.start();
    }

    static String friendly(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.length() == 0) m = t.getClass().getSimpleName();
        if (m.contains("Sign in to confirm")) return "يوتيوب طلب تسجيل دخول لهذا الفيديو (حماية من البوت). جرّب فيديو تاني أو حدّث التطبيق.";
        if (m.contains("cancelled")) return "اتوقف التنزيل";
        return m;
    }

    @JavascriptInterface
    public String version() { return "pro-1.0"; }

    @JavascriptInterface
    public void analyze(final String url) {
        run(new Runnable() {
            public void run() {
                try {
                    Engine.init(act);
                    JSONObject res = Engine.analyze(act, url);
                    js("window.AG_onResult(" + res.toString() + ")");
                } catch (Throwable t) {
                    js("window.AG_onError(" + JSONObject.quote(friendly(t)) + ")");
                }
            }
        });
    }

    @JavascriptInterface
    public void download(final int index) {
        cancelled = false;
        run(new Runnable() {
            public void run() {
                try {
                    Engine.init(act);
                    String path = Engine.download(act, index, new Saver.Progress() {
                        public void onProgress(long done, long total) {
                            int pct = total > 0 ? (int) (done * 100 / total) : -1;
                            js("window.AG_onProgress(" + pct + "," + done + "," + total + ")");
                        }
                    }, new Engine.Cancel() {
                        public boolean isCancelled() { return cancelled; }
                    });
                    js("window.AG_onDone(" + JSONObject.quote(path) + ")");
                } catch (Throwable t) {
                    js("window.AG_onError(" + JSONObject.quote(friendly(t)) + ")");
                }
            }
        });
    }

    @JavascriptInterface
    public void cancel() { cancelled = true; }

    @JavascriptInterface
    public String getLog() { return AGLog.dump(act); }

    @JavascriptInterface
    public void clearLog() { AGLog.clear(act); js("window.AG_onLogCleared()"); }

    @JavascriptInterface
    public void shareLog() {
        final String text = AGLog.dump(act);
        act.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(android.content.Intent.EXTRA_SUBJECT, "AudioGrab Pro log");
                    i.putExtra(android.content.Intent.EXTRA_TEXT, text);
                    act.startActivity(android.content.Intent.createChooser(i, "مشاركة السجل"));
                } catch (Throwable ignored) { }
            }
        });
    }

    @JavascriptInterface
    public void openFolder() { }

    void shutdown() {
        cancelled = true;
        Thread t = worker;
        if (t != null) t.interrupt();
    }
}
