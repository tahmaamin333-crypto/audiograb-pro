package com.amin.audiograbpro;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** On-device run log: kept in memory, mirrored to a file so it survives app restarts. */
public class AGLog {
    private static final int MAX = 400;
    private static final List<String> lines = new ArrayList<>();
    private static File file;

    private static synchronized void init(Context c) {
        if (file == null && c != null) file = new File(c.getFilesDir(), "agpro.log");
    }

    public static synchronized void add(Context c, String tag, String msg) {
        init(c);
        String line = new SimpleDateFormat("HH:mm:ss").format(new Date()) + " [" + tag + "] " + msg;
        lines.add(line);
        if (lines.size() > MAX) lines.remove(0);
        try {
            if (file != null) {
                FileWriter w = new FileWriter(file, true);
                w.write(line + "\n");
                w.close();
            }
        } catch (Throwable ignored) { }
    }

    public static synchronized String dump(Context c) {
        init(c);
        List<String> all = new ArrayList<>();
        try {
            if (file != null && file.exists()) {
                BufferedReader r = new BufferedReader(new FileReader(file));
                String l;
                while ((l = r.readLine()) != null) all.add(l);
                r.close();
            }
        } catch (Throwable t) {
            all.add("log read error: " + t);
        }
        if (all.isEmpty()) all.addAll(lines);
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, all.size() - MAX);
        for (int i = from; i < all.size(); i++) sb.append(all.get(i)).append("\n");
        if (sb.length() == 0) sb.append("(السجل فاضي)\n");
        return sb.toString();
    }

    public static synchronized void clear(Context c) {
        init(c);
        lines.clear();
        try { if (file != null && file.exists()) file.delete(); } catch (Throwable ignored) { }
    }

    static String head(String s, int n) {
        if (s == null) return "null";
        s = s.replace("\n", " ");
        return s.length() > n ? s.substring(0, n) + "…" : s;
    }
}
