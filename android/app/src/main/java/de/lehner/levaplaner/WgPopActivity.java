package de.lehner.levaplaner;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Kleines Fenster direkt über dem Startbildschirm: Infos zu einem Namen aus dem Widget. Schließen = zurück zum Startbildschirm. */
public class WgPopActivity extends Activity {
    WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(Color.TRANSPARENT);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " LeVaPlanerApp/pop");
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public void close() { runOnUiThread(() -> finish()); }
            @JavascriptInterface public boolean setPlan(String day, String b64) { return save("plan-" + day + ".png", day, b64, true); }
            @JavascriptInterface public boolean setPlanR(String day, int j, String b64) { return j >= 0 && j <= 20 && save("plan-" + day + "-r" + j + ".png", day, b64, true); }
            @JavascriptInterface public boolean setHits(String day, int j, String json) { return j >= 0 && j <= 20 && save("hits-" + day + "-r" + j + ".json", day, json, false); }
            @JavascriptInterface public void planDone() { try { PlanWidget.refreshAll(WgPopActivity.this); } catch (Exception ignored) {} }
            @JavascriptInterface public void openApp() {
                runOnUiThread(() -> {
                    Intent i = new Intent(WgPopActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    finish();
                });
            }
        }, "LVPop");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                return !("https".equals(u.getScheme()) && MainActivity.HOST.equals(u.getHost()));
            }
        });
        load(getIntent());
    }

    void load(Intent i) {
        String h = MainActivity.wgHash(i);
        if (h == null) { finish(); return; }
        web.loadUrl(MainActivity.HOME + h.replace("#wgb=", "#wgpop="));
    }

    boolean save(String name, String day, String data, boolean b64) {
        try {
            if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}") || data == null) return false;
            byte[] out;
            if (b64) { int k = data.indexOf(','); out = android.util.Base64.decode(k >= 0 ? data.substring(k + 1) : data, android.util.Base64.DEFAULT); }
            else out = data.getBytes("UTF-8");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(getFilesDir(), name))) { o.write(out); }
            return true;
        } catch (Exception e) { return false; }
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); load(i); }

    @Override public void onBackPressed() { finish(); }

    @Override protected void onDestroy() { if (web != null) { web.destroy(); web = null; } super.onDestroy(); }
}
