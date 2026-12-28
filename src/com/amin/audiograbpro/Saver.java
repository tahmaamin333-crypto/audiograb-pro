package com.amin.audiograbpro;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Writes a download into the phone's public Downloads folder. */
public class Saver {
    public interface Progress { void onProgress(long done, long total); }

    public static String save(Context ctx, String name, String mime, java.io.InputStream in, long total, Progress p) throws Exception {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_").trim();
        if (clean.length() > 90) clean = clean.substring(0, 90);
        if (clean.length() == 0) clean = "audiograb_" + System.currentTimeMillis();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, clean);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AudioGrabPro");
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("could not create file in Downloads");
            OutputStream os = ctx.getContentResolver().openOutputStream(uri);
            if (os == null) throw new Exception("could not open output stream");
            try {
                copy(in, os, total, p);
            } catch (Exception e) {
                try { ctx.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) {}
                throw e;
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            ctx.getContentResolver().update(uri, done, null, null);
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) + "/AudioGrabPro/" + clean;
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AudioGrabPro");
            if (!dir.exists() && !dir.mkdirs()) throw new Exception("could not create folder");
            File out = new File(dir, clean);
            FileOutputStream fos = new FileOutputStream(out);
            try {
                copy(in, fos, total, p);
            } catch (Exception e) {
                try { fos.close(); } catch (Throwable ignored) {}
                out.delete();
                throw e;
            }
            fos.close();
            return out.getAbsolutePath();
        }
    }

    private static void copy(java.io.InputStream in, OutputStream os, long total, Progress p) throws Exception {
        byte[] buf = new byte[65536];
        long done = 0;
        long last = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            os.write(buf, 0, n);
            done += n;
            long now = System.currentTimeMillis();
            if (p != null && (now - last > 250 || done == total)) {
                last = now;
                p.onProgress(done, total);
            }
        }
        os.flush();
        os.close();
        if (p != null) p.onProgress(done, total);
    }
}
