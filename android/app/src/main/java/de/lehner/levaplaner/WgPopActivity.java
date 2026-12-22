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

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); load(i); }

    @Override public void onBackPressed() { finish(); }

    @Override protected void onDestroy() { if (web != null) { web.destroy(); web = null; } super.onDestroy(); }
}
