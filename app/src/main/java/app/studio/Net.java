package app.studio;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

final class Net {
    private Net() {}

    static final class HttpError extends IOException {
        final int code;
        HttpError(int code, String msg) { super(msg); this.code = code; }
    }

    static boolean busy(Exception e) {
        if (e instanceof HttpError) {
            int c = ((HttpError) e).code;
            return c == 429 || c == 500 || c == 502 || c == 503 || c == 504;
        }
        return e instanceof java.net.SocketTimeoutException;
    }

    /** Retries automatically when the server is busy (503 / 429 / 5xx / timeout): waits 2, 5, then 10 seconds. */
    static byte[] post(String url, Map<String, String> headers, byte[] body) throws IOException {
        long[] waits = {2000, 5000, 10000};
        for (int attempt = 0; ; attempt++) {
            try {
                return postOnce(url, headers, body);
            } catch (IOException e) {
                if (!busy(e) || attempt >= waits.length) throw e;
                try { Thread.sleep(waits[attempt]); } catch (InterruptedException ie) { throw e; }
            }
        }
    }

    private static byte[] postOnce(String url, Map<String, String> headers, byte[] body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(30000);
        c.setReadTimeout(240000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
        try (OutputStream o = c.getOutputStream()) { o.write(body); }
        int code = c.getResponseCode();
        InputStream in = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
        byte[] data = in == null ? new byte[0] : readAll(in);
        c.disconnect();
        if (code < 200 || code >= 300) {
            String msg = new String(data, StandardCharsets.UTF_8);
            try {
                JSONObject j = new JSONObject(msg);
                Object err = j.opt("error");
                if (err instanceof JSONObject) msg = ((JSONObject) err).optString("message", msg);
            } catch (Exception ignored) { }
            if (msg.length() > 400) msg = msg.substring(0, 400);
            if (msg.trim().isEmpty()) msg = "(no details)";
            throw new HttpError(code, "HTTP " + code + ": " + msg);
        }
        return data;
    }

    /** Plain GET (images and public APIs). Follows redirects, also from http to https. */
    static byte[] get(String url, int maxBytes) throws IOException { return get(url, null, maxBytes); }

    static byte[] get(String url, Map<String, String> headers, int maxBytes) throws IOException {
        String u = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "Studio/1.0 (Android; github.com/MiDoTheEng)");
            c.setRequestProperty("Accept", "*/*");
            if (headers != null && hop == 0) for (Map.Entry<String, String> e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new HttpError(code, "Redirect without a location");
                u = new URL(new URL(u), loc).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                c.disconnect();
                throw new HttpError(code, "HTTP " + code);
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[32768];
                int k;
                while ((k = in.read(buf)) > 0) {
                    b.write(buf, 0, k);
                    if (b.size() > maxBytes) throw new IOException("The file is too large.");
                }
            } finally {
                c.disconnect();
            }
            return b.toByteArray();
        }
        throw new IOException("Too many redirects.");
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }
}
