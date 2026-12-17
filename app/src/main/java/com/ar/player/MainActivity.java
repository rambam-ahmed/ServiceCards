package com.ar.player;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    /** Never resolved on the network: every request to it is answered from inside the app. */
    private static final String HOST = "ar-player.invalid";
    static volatile String userAgent = "";
    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true);
        userAgent = prefs(this).getString("ua", "");
        web = new WebView(this);
        web.setBackgroundColor(0xFF0F1417);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                try {
                    if ("/proxy".equals(u.getPath())) return proxy(u.getQueryParameter("u"));
                    if ("/index.html".equals(u.getPath()))
                        return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
                } catch (Exception e) { /* falls through to 404 */ }
                return reply(404, "Not Found", "");
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !HOST.equals(r.getUrl().getHost());
            }
        });
        setContentView(web);
        web.loadUrl("http://" + HOST + "/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.appResumed&&appResumed()", null);
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack?goBack():false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("player", MODE_PRIVATE); }

    static String ua() { return userAgent == null || userAgent.isEmpty() ? "ARPlayer/1.0 (Android)" : userAgent; }

    private static WebResourceResponse reply(int code, String reason, String body) {
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse("application/json", "utf-8", code, reason, h,
                new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
    }

    /** Fetches a server list natively, so plain http servers and redirects between http and https work. */
    private static WebResourceResponse proxy(String url) {
        try {
            URL target = new URL(url);
            for (int hop = 0; hop < 6; hop++) {
                String proto = target.getProtocol();
                if (!proto.equals("http") && !proto.equals("https")) return reply(400, "Bad Request", "");
                HttpURLConnection c = (HttpURLConnection) target.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestProperty("User-Agent", ua());
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    target = new URL(target, c.getHeaderField("Location"));
                    c.disconnect();
                    continue;
                }
                if (code < 200 || (code >= 300 && code < 400) || code > 599) return reply(502, "Bad Gateway", "");
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in == null) in = new ByteArrayInputStream(new byte[0]);
                Map<String, String> h = new HashMap<>();
                h.put("Cache-Control", "no-store");
                return new WebResourceResponse("application/json", "utf-8", code, code < 400 ? "OK" : "Error", h, in);
            }
            return reply(508, "Loop", "");
        } catch (java.net.UnknownHostException e) {
            return reply(597, "Unknown host", "");
        } catch (java.net.SocketTimeoutException e) {
            return reply(598, "Timeout", "");
        } catch (Exception e) {
            return reply(599, "Connection failed", "");
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("accounts")) return (SecretKey) ks.getKey("accounts", null);
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder("accounts", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }

    class Bridge {
        /** Accounts hold passwords, so they are kept encrypted with a key that never leaves the phone. */
        @JavascriptInterface
        public boolean saveAccounts(String json) {
            try {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, key());
                byte[] enc = c.doFinal(json.getBytes(StandardCharsets.UTF_8));
                return prefs(MainActivity.this).edit()
                        .putString("acc", Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP))
                        .commit();
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public String loadAccounts() {
            try {
                String[] p = prefs(MainActivity.this).getString("acc", "").split(":");
                if (p.length != 2) return "";
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
                return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public void setUserAgent(String ua) {
            userAgent = ua.replaceAll("[^\\x20-\\x7E]", "").trim();
            prefs(MainActivity.this).edit().putString("ua", userAgent).apply();
        }

        /** Saved watch positions: {"key":[position ms, duration ms]} */
        @JavascriptInterface
        public String positions() {
            return getSharedPreferences("pos", MODE_PRIVATE).getString("all", "{}");
        }

        @JavascriptInterface
        public void play(String json) {
            runOnUiThread(() -> {
                try {
                    JSONObject o = new JSONObject(json);
                    JSONArray a = o.getJSONArray("items");
                    if (o.optBoolean("external")) {
                        openExternal(MainActivity.this, a.getJSONObject(o.optInt("index")).getString("url"));
                        return;
                    }
                    PlayerActivity.request = o;
                    startActivity(new Intent(MainActivity.this, PlayerActivity.class));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "تعذر فتح المشغل", Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    static void openExternal(Activity a, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*");
            a.startActivity(Intent.createChooser(i, "افتح بواسطة"));
        } catch (Exception e) {
            Toast.makeText(a, "لا يوجد مشغل فيديو آخر على الهاتف", Toast.LENGTH_LONG).show();
        }
    }
}
