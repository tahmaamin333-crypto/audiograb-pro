package com.amin.audiograbpro;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NPDownloader extends Downloader {
    @Override
    public Response execute(Request request) throws IOException, ReCaptchaException {
        HttpURLConnection conn = (HttpURLConnection) new URL(request.url()).openConnection();
        conn.setRequestMethod(request.httpMethod());
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        Map<String, List<String>> hdrs = request.headers();
        if (hdrs != null) {
            for (Map.Entry<String, List<String>> e : hdrs.entrySet()) {
                if (e.getKey() == null) continue;
                for (String v : e.getValue()) conn.addRequestProperty(e.getKey(), v);
            }
        }
        byte[] data = request.dataToSend();
        if (data != null && data.length > 0) {
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            os.write(data);
            os.close();
        }
        int code = conn.getResponseCode();
        if (code == 429) throw new ReCaptchaException("reCaptcha challenge requested", request.url());
        InputStream is = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String body = is == null ? "" : readAll(is);
        Map<String, List<String>> respHeaders = new HashMap<>();
        for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
            if (e.getKey() != null) respHeaders.put(e.getKey(), e.getValue());
        }
        return new Response(code, conn.getResponseMessage(), respHeaders, body, conn.getURL().toString());
    }

    static String readAll(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        is.close();
        return new String(bos.toByteArray(), "UTF-8");
    }
}
