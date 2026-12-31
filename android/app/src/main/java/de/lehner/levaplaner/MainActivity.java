package de.lehner.levaplaner;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import android.util.Base64;
import java.io.File;
import java.io.FileOutputStream;
import androidx.core.content.FileProvider;

public class MainActivity extends Activity {
    static final String HOME = "https://lehnerde1986-collab.github.io/leva-planer/";
    static final String HOST = "lehnerde1986-collab.github.io";
    static final int REQ_FILE = 11;

    WebView web;
    ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#2a2a2a"));
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setUserAgentString(s.getUserAgentString() + " LeVaPlanerApp/" + version());
        web.addJavascriptInterface(new Bridge(), "LVApp");
        // Seiten mit Service Worker: Anfragen laufen über den ServiceWorkerClient – auch dort die eigenen Mediendateien ausliefern
        try {
            android.webkit.ServiceWorkerController.getInstance().setServiceWorkerClient(new android.webkit.ServiceWorkerClient() {
                @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebResourceRequest r) { return MediaHub.serve(MainActivity.this, r); }
            });
        } catch (Throwable ignored) {}
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme()) && HOST.equals(u.getHost())) return false;
                openExternal(u.toString());
                return true;
            }
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                android.webkit.WebResourceResponse m = MediaHub.serve(MainActivity.this, r);
                return m != null ? m : super.shouldInterceptRequest(v, r);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                try { startActivityForResult(Intent.createChooser(i, "Screenshot wählen"), REQ_FILE); }
                catch (ActivityNotFoundException e) { fileCb = null; return false; }
                return true;
            }
        });
        if (b != null) web.restoreState(b); else web.loadUrl(wgHash(getIntent()) != null ? HOME + wgHash(getIntent()) : "belegung".equals(getIntent().getStringExtra("view")) ? HOME + "#belegung" : HOME);
    }

    String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "1"; }
    }

    void openExternal(String url) {
        try {
            Intent i = url.startsWith("intent:") ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "Konnte den Link nicht öffnen", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String wh = wgHash(i);
        if (wh != null && web != null) { web.evaluateJavascript("try{lvWgOpen(" + org.json.JSONObject.quote(i.getStringExtra("bid")) + "," + org.json.JSONObject.quote(i.getStringExtra("bk")) + ")}catch(e){location.hash=" + org.json.JSONObject.quote(wh) + "}", null); return; }
        if (i != null && "belegung".equals(i.getStringExtra("view")) && web != null)
            web.evaluateJavascript("try{show('belegung')}catch(e){location.hash='belegung'}", null);
    }

    static String wgHash(Intent i) {
        if (i == null) return null;
        String b = i.getStringExtra("bid"), k = i.getStringExtra("bk");
        if (b == null || b.isEmpty() || k == null || !k.matches("[ads]")) return null;
        try { return "#wgb=" + java.net.URLEncoder.encode(b, "UTF-8") + ":" + k; } catch (Exception e) { return null; }
    }

    @Override protected void onResume() { super.onResume(); web.onResume(); WgSync.appVisible = true; WgSync.plan(this); }
    @Override protected void onPause() { web.onPause(); WgSync.appVisible = false; WgSync.plan(this); super.onPause(); }
    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.lvBack&&window.lvBack())?1:0", r -> {
            if ("1".equals(r)) return;
            if (web.canGoBack()) web.goBack(); else moveTaskToBack(true);
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == MediaHub.REQ) { MediaHub.result(this, web, res, data); return; }
        if (req == REQ_FILE && fileCb != null) {
            Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
            fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
            fileCb = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    class Bridge {
        @JavascriptInterface public String version() { return MainActivity.this.version(); }
        @JavascriptInterface public void openUrl(String url) { runOnUiThread(() -> openExternal(url)); }
        @JavascriptInterface public boolean copy(String text) {
            try {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("LeVa", text));
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean hasPlanWidget() {
            try { return AppWidgetManagerHolder.count(MainActivity.this) > 0; } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean setPlan(String day, String b64) {
            try {
                if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}") || b64 == null) return false;
                int k = b64.indexOf(',');
                byte[] data = Base64.decode(k >= 0 ? b64.substring(k + 1) : b64, Base64.DEFAULT);
                File f = PlanWidget.planFile(MainActivity.this, day);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                File[] old = getFilesDir().listFiles();
                String t = PlanWidget.today();
                if (old != null) for (File x : old) {
                    String n = x.getName();
                    if (n.startsWith("plan-") && n.endsWith(".png") && n.substring(5, n.length() - 4).compareTo(t) < 0) x.delete();
                }
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean copyImage(String b64) {
            try {
                int k = b64.indexOf(',');
                byte[] data = Base64.decode(k >= 0 ? b64.substring(k + 1) : b64, Base64.DEFAULT);
                File dir = new File(getCacheDir(), "share");
                dir.mkdirs();
                File f = new File(dir, "Raumplan.jpg");
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                Uri u = FileProvider.getUriForFile(MainActivity.this, "de.lehner.levaplaner.files", f);
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newUri(getContentResolver(), "Raumplan", u));
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean setPlanR(String day, int j, String b64) {
            try {
                if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}") || b64 == null || j < 0 || j > 20) return false;
                int k = b64.indexOf(',');
                byte[] data = Base64.decode(k >= 0 ? b64.substring(k + 1) : b64, Base64.DEFAULT);
                File f = new File(getFilesDir(), "plan-" + day + "-r" + j + ".png");
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                File[] old = getFilesDir().listFiles();
                String t = PlanWidget.today();
                if (old != null) for (File x : old) {
                    String n = x.getName();
                    if (n.startsWith("plan-") && n.length() >= 15 && n.substring(5, 15).compareTo(t) < 0) x.delete();
                }
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean setHits(String day, int j, String json) {
            try {
                if (day == null || !day.matches("\\d{4}-\\d{2}-\\d{2}") || json == null || j < 0 || j > 20) return false;
                File f = new File(getFilesDir(), "hits-" + day + "-r" + j + ".json");
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(json.getBytes("UTF-8")); }
                File[] old = getFilesDir().listFiles();
                String t = PlanWidget.today();
                if (old != null) for (File x : old) {
                    String n = x.getName();
                    if (n.startsWith("hits-") && n.length() >= 15 && n.substring(5, 15).compareTo(t) < 0) x.delete();
                }
                return true;
            } catch (Exception e) { return false; }
        }
        @JavascriptInterface public boolean pickMedia() { runOnUiThread(() -> { try { MediaHub.pick(MainActivity.this); } catch (Exception e) { MediaHub.js(MainActivity.this, web, "window.lvMediaStart&&lvMediaStart(-1)"); } }); return true; }
        @JavascriptInterface public boolean mediaShare(String files, String phone, String text, String pkg) { final boolean[] ok = {true}; runOnUiThread(() -> ok[0] = MediaHub.share(MainActivity.this, files, phone, text, pkg)); return true; }
        @JavascriptInterface public String mediaFrames(String file, int max) { try { return MediaHub.frames(MainActivity.this, file, max); } catch (Throwable e) { return "{}"; } }
        @JavascriptInterface public String mediaTrim(String file, double t0, double t1) { try { return MediaHub.trim(MainActivity.this, file, t0, t1); } catch (Throwable e) { return ""; } }
        @JavascriptInterface public boolean mediaFetch(String file, String url) { MediaHub.fetch(MainActivity.this, web, file, url); return true; }
        @JavascriptInterface public boolean mediaUpload(String file, String bucket, String path, String token) { MediaHub.upload(MainActivity.this, web, file, bucket, path, token); return true; }
        @JavascriptInterface public void mediaClear(String files) { try { MediaHub.clear(MainActivity.this, files); } catch (Exception ignored) {} }
        @JavascriptInterface public boolean mediaHas(String file) { try { return file != null && !file.contains("/") && new File(MediaHub.dir(MainActivity.this), file).exists(); } catch (Exception e) { return false; } }
        @JavascriptInterface public void planDone() {
            try { PlanWidget.refreshAll(MainActivity.this); } catch (Exception ignored) {}
        }
        @JavascriptInterface public void setBar(String hex) {
            runOnUiThread(() -> {
                try {
                    int c = Color.parseColor(hex);
                    getWindow().setStatusBarColor(c);
                    getWindow().setNavigationBarColor(c);
                    View d = getWindow().getDecorView();
                    d.setSystemUiVisibility(d.getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR));
                } catch (Exception ignored) {}
            });
        }
    }

    static class AppWidgetManagerHolder {
        static int count(android.content.Context c) {
            android.appwidget.AppWidgetManager m = android.appwidget.AppWidgetManager.getInstance(c);
            return m.getAppWidgetIds(new android.content.ComponentName(c, PlanWidget.class)).length;
        }
    }
}
