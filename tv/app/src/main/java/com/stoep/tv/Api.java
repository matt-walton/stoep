package com.stoep.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Talks to the Stoep helper on the home network. The key lives only in this app's private storage. */
final class Api {
    private static final String PREFS = "stoep";
    private final SharedPreferences prefs;

    Api(Context c) {
        prefs = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    boolean isPaired() {
        return isDemo() || (prefs.getString("key", null) != null && prefs.getString("base", null) != null);
    }

    /** Sample cameras with bundled photos, for trying the app without a helper. */
    boolean isDemo() {
        return prefs.getBoolean("demo", false);
    }

    void startDemo() {
        prefs.edit().putBoolean("demo", true).apply();
    }

    String base() {
        return prefs.getString("base", "");
    }

    String key() {
        return prefs.getString("key", "");
    }

    String lastAddress() {
        return prefs.getString("address", "");
    }

    static String toBase(String address) {
        String a = address.trim();
        if (!a.startsWith("http://") && !a.startsWith("https://")) a = "http://" + a;
        if (a.endsWith("/")) a = a.substring(0, a.length() - 1);
        // No port given: the helper's default
        String hostPart = a.substring(a.indexOf("//") + 2);
        if (!hostPart.contains(":")) a = a + ":8787";
        return a;
    }

    /** Pairs with the helper; returns null on success or a message to show. */
    String pair(String address, String code) {
        String base = toBase(address);
        try {
            JSONObject body = new JSONObject();
            body.put("code", code);
            body.put("name", android.os.Build.MODEL);
            HttpURLConnection c = open(base + "/api/pair", false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = c.getResponseCode();
            JSONObject res = new JSONObject(new String(read(c), StandardCharsets.UTF_8));
            if (status != 200) return res.optString("error", "The helper said no (" + status + ").");
            prefs.edit().putString("base", base).putString("key", res.getString("key"))
                    .putString("address", address.trim()).putBoolean("demo", false).apply();
            return null;
        } catch (IOException e) {
            return "Could not reach the helper at " + base + ". Is it running?";
        } catch (Exception e) {
            return "Unexpected answer from " + base + ".";
        }
    }

    static final class Response {
        final int status;
        final byte[] body;
        final int snapshotAge;

        Response(int status, byte[] body, int snapshotAge) {
            this.status = status;
            this.body = body;
            this.snapshotAge = snapshotAge;
        }

        String text() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    Response get(String path) throws IOException {
        HttpURLConnection c = open(base() + path, true);
        int status = c.getResponseCode();
        int age = c.getHeaderFieldInt("X-Snapshot-Age", 0);
        return new Response(status, read(c), age);
    }

    private HttpURLConnection open(String url, boolean auth) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(30000);
        if (auth) c.setRequestProperty("Authorization", "Bearer " + key());
        return c;
    }

    private static byte[] read(HttpURLConnection c) throws IOException {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in == null) return out.toByteArray();
        try (InputStream s = in) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = s.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            c.disconnect();
        }
        return out.toByteArray();
    }
}
