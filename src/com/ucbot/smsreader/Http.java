package com.ucbot.smsreader;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Minimal HTTP JSON POST helper (no third-party deps). */
public final class Http {
    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    private Http() {}

    public interface Callback {
        void onResult(boolean ok, int status, String body);
    }

    /** POST a JSON body, off the main thread. */
    public static void postJson(String urlStr, String json, Callback cb) {
        EXEC.execute(() -> {
            try {
                URL url = new URL(urlStr);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] out = json.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(out.length);
                try (OutputStream os = c.getOutputStream()) { os.write(out); }
                int status = c.getResponseCode();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(
                        status < 400 ? c.getInputStream() : c.getErrorStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (br != null && (line = br.readLine()) != null) sb.append(line);
                }
                String body = sb.toString();
                boolean ok = status >= 200 && status < 300 && body.contains("\"ok\":true");
                android.util.Log.d("UCBOT", "POST " + urlStr + " → " + status + " " + body);
                if (cb != null) cb.onResult(ok, status, body);
            } catch (Exception e) {
                android.util.Log.e("UCBOT", "POST failed: " + e);
                if (cb != null) cb.onResult(false, -1, String.valueOf(e));
            }
        });
    }
}
