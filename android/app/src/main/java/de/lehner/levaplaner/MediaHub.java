package de.lehner.levaplaner;

import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaCodec;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

import androidx.core.content.FileProvider;

/** Fotos/Videos des Tages: auswählen, in den App-Speicher kopieren, Vorschaubild an die Web-App geben, gesammelt an WhatsApp schicken. */
class MediaHub {
    static final int REQ = 21;

    static File dir(android.content.Context a) { File d = new File(a.getCacheDir(), "share/media"); d.mkdirs(); return d; }
    static volatile String lastErr = "";

    static void pick(Activity a) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        a.startActivityForResult(Intent.createChooser(i, "Fotos und Videos wählen"), REQ);
    }

    static void result(Activity a, WebView web, int res, Intent data) {
        final ArrayList<Uri> L = new ArrayList<>();
        if (res == Activity.RESULT_OK && data != null) {
            ClipData cd = data.getClipData();
            if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) { Uri u = cd.getItemAt(i).getUri(); if (u != null) L.add(u); }
            else if (data.getData() != null) L.add(data.getData());
        }
        js(a, web, "window.lvMediaStart&&lvMediaStart(" + L.size() + ")");
        if (L.isEmpty()) return;
        new Thread(() -> {
            int n = 0;
            for (Uri u : L) {
                try {
                    JSONObject o = one(a, u);
                    if (o != null) { n++; js(a, web, "window.lvMediaIn&&lvMediaIn(" + o.toString() + ")"); }
                } catch (Throwable ignored) {}
            }
            js(a, web, "window.lvMediaDone&&lvMediaDone(" + n + ")");
        }).start();
    }

    static JSONObject one(Activity a, Uri u) throws Exception {
        ContentResolver cr = a.getContentResolver();
        String mime = cr.getType(u);
        if (mime == null) mime = "";
        boolean vid = mime.startsWith("video/");
        String name = "";
        try (Cursor c = cr.query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {}
        String ext = vid ? ".mp4" : ".jpg";
        int dot = name.lastIndexOf('.');
        if (dot > 0 && name.length() - dot <= 5) ext = name.substring(dot).toLowerCase();
        String id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 46656), 36);
        File f = new File(dir(a), id + ext);
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-1");
        try (InputStream in = cr.openInputStream(u); OutputStream out = new FileOutputStream(f)) {
            if (in == null) return null;
            byte[] buf = new byte[65536]; int r;
            while ((r = in.read(buf)) > 0) { out.write(buf, 0, r); md.update(buf, 0, r); }
        }
        StringBuilder hx = new StringBuilder(); for (byte x : md.digest()) hx.append(String.format("%02x", x));
        Bitmap bm = null;
        if (vid) {
            MediaMetadataRetriever mr = new MediaMetadataRetriever();
            try {
                mr.setDataSource(f.getAbsolutePath());
                bm = mr.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (bm == null) bm = mr.getFrameAtTime();
            } finally { try { mr.release(); } catch (Exception ignored) {} }
        } else {
            BitmapFactory.Options op = new BitmapFactory.Options();
            op.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), op);
            int s = 1; while (Math.max(op.outWidth, op.outHeight) / (s * 2) >= 640) s *= 2;
            op = new BitmapFactory.Options(); op.inSampleSize = s;
            bm = BitmapFactory.decodeFile(f.getAbsolutePath(), op);
            try {
                int or = new ExifInterface(f.getAbsolutePath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
                int deg = or == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : or == ExifInterface.ORIENTATION_ROTATE_180 ? 180 : or == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                if (deg != 0 && bm != null) { Matrix m = new Matrix(); m.postRotate(deg); bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true); }
            } catch (Exception ignored) {}
        }
        String thumb = "";
        if (bm != null) {
            float k = 640f / Math.max(bm.getWidth(), bm.getHeight());
            if (k < 1) bm = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(bm.getWidth() * k)), Math.max(1, Math.round(bm.getHeight() * k)), true);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bm.compress(Bitmap.CompressFormat.JPEG, 72, bo);
            thumb = "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
        }
        JSONObject o = new JSONObject();
        if (vid) { try { MediaMetadataRetriever r2 = new MediaMetadataRetriever(); r2.setDataSource(f.getAbsolutePath()); String d = r2.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION); r2.release(); if (d != null) o.put("dur", Long.parseLong(d) / 1000.0); } catch (Exception ignored) {} }
        o.put("h", hx.toString());
        o.put("id", f.getName()); o.put("kind", vid ? "v" : "p"); o.put("thumb", thumb); o.put("name", name); o.put("ts", System.currentTimeMillis());
        return o;
    }

    static String waPkg(Activity a, String want) {
        PackageManager pm = a.getPackageManager();
        String[] order = "w4b".equals(want) ? new String[]{"com.whatsapp.w4b", "com.whatsapp"} : new String[]{"com.whatsapp", "com.whatsapp.w4b"};
        for (String p : order) { try { pm.getPackageInfo(p, 0); return p; } catch (Exception ignored) {} }
        return null;
    }

    /** files: Komma-getrennte Dateinamen; phone: nur Ziffern mit Ländervorwahl (z. B. 49171…) oder leer. */
    static boolean share(Activity a, String files, String phone, String text, String want) {
        ArrayList<Uri> U = new ArrayList<>();
        boolean vid = false, pic = false;
        for (String n : files.split(",")) {
            n = n.trim();
            if (n.isEmpty() || n.contains("/") || n.contains("..")) continue;
            File f = new File(dir(a), n);
            if (!f.exists()) continue;
            U.add(FileProvider.getUriForFile(a, "de.lehner.levaplaner.files", f));
            String l = n.toLowerCase();
            if (l.endsWith(".mp4") || l.endsWith(".mov") || l.endsWith(".3gp") || l.endsWith(".mkv") || l.endsWith(".webm")) vid = true; else pic = true;
        }
        if (U.isEmpty()) {
            if (text == null || text.isEmpty() || !(files == null || files.trim().isEmpty())) return false;
            // nur Text: Chat mit dem Kunden öffnen, Text steht im Eingabefeld
            Intent t = new Intent(Intent.ACTION_SEND);
            t.setType("text/plain");
            t.putExtra(Intent.EXTRA_TEXT, text);
            String pk = waPkg(a, want), p2 = phone == null ? "" : phone.replaceAll("[^0-9]", "");
            try {
                if (pk != null) { t.setPackage(pk); if (p2.length() >= 8) t.putExtra("jid", p2 + "@s.whatsapp.net"); a.startActivity(t); }
                else a.startActivity(Intent.createChooser(t, "Senden an"));
                return true;
            } catch (Exception e) {
                try { t.setPackage(null); t.removeExtra("jid"); a.startActivity(Intent.createChooser(t, "Senden an")); return true; } catch (Exception e2) { return false; }
            }
        }
        Intent i = new Intent(U.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        i.setType(vid && pic ? "*/*" : vid ? "video/*" : "image/*");
        if (U.size() == 1) i.putExtra(Intent.EXTRA_STREAM, U.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, U);
        ClipData cd = ClipData.newRawUri("", U.get(0));
        for (int k = 1; k < U.size(); k++) cd.addItem(new ClipData.Item(U.get(k)));
        i.setClipData(cd);
        if (text != null && !text.isEmpty()) i.putExtra(Intent.EXTRA_TEXT, text);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String pkg = waPkg(a, want);
        String ph = phone == null ? "" : phone.replaceAll("[^0-9]", "");
        try {
            if (pkg != null) {
                i.setPackage(pkg);
                if (ph.length() >= 8) i.putExtra("jid", ph + "@s.whatsapp.net");
                a.startActivity(i);
            } else a.startActivity(Intent.createChooser(i, "Senden an"));
            return true;
        } catch (Exception e) {
            try { i.setPackage(null); i.removeExtra("jid"); a.startActivity(Intent.createChooser(i, "Senden an")); return true; } catch (Exception e2) { return false; }
        }
    }

    /** Lädt ein Original vom Online-Speicher in den App-Speicher (für Aufnahmen, die das andere Handy hochgeladen hat). */
    static void fetch(Activity a, WebView web, String n, String url) {
        new Thread(() -> {
            String err = fetchFile(a, n, url);
            js(a, web, "window.lvMediaGot&&lvMediaGot(" + JSONObject.quote(n == null ? "" : n) + "," + (err == null) + "," + JSONObject.quote(err == null ? "" : err) + ")");
        }).start();
    }

    /** Datei laden; null = geklappt, sonst kurzer Grund. Jeder Download bekommt eine eigene Zwischendatei. */
    static String fetchFile(android.content.Context a, String n, String url) {
        try {
            if (n == null || n.isEmpty() || n.contains("/") || n.contains("..") || url == null || !url.startsWith("https://")) return "ungültig";
            File f = new File(dir(a), n);
            if (f.exists() && f.length() > 0) return null;
            File tmp = new File(a.getCacheDir(), "dl_" + n + "_" + System.nanoTime());
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(15000); c.setReadTimeout(30000);
            try {
                int code = c.getResponseCode();
                if (code != 200) { tmp.delete(); return "Server " + code; }
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[65536]; int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                }
            } finally { c.disconnect(); }
            if (f.exists() && f.length() > 0) { tmp.delete(); return null; }
            if (tmp.length() > 0 && tmp.renameTo(f)) return null;
            tmp.delete();
            return f.exists() && f.length() > 0 ? null : "Speichern fehlgeschlagen";
        } catch (java.net.SocketTimeoutException e) { return "Zeitüberschreitung";
        } catch (java.net.UnknownHostException e) { return "kein Internet";
        } catch (Throwable e) { String s = e.getClass().getSimpleName(); lastErr = s; return s; }
    }

    /** Lädt eine Datei direkt (ohne WebView) in den Firebase-Speicher; Fotos werden vorher auf 2000 px verkleinert. */
    static void upload(Activity a, WebView web, String n, String bucket, String path, String token) {
        new Thread(() -> {
            String res = "{\"ok\":false,\"err\":\"unbekannt\"}";
            try {
                if (n == null || n.isEmpty() || n.contains("/") || n.contains("..")) throw new Exception("name");
                File f = new File(dir(a), n);
                if (!f.exists() || f.length() == 0) { res = "{\"ok\":false,\"err\":\"missing\"}"; throw new java.io.IOException("missing"); }
                String lo = n.toLowerCase(java.util.Locale.ROOT);
                String type = lo.endsWith(".mp4") ? "video/mp4" : lo.endsWith(".mov") ? "video/quicktime" : lo.endsWith(".webm") ? "video/webm" : lo.endsWith(".png") ? "image/png" : lo.endsWith(".webp") ? "image/webp" : lo.endsWith(".heic") ? "image/heic" : (lo.endsWith(".jpg") || lo.endsWith(".jpeg")) ? "image/jpeg" : "application/octet-stream";
                byte[] small = null;
                if (type.equals("image/jpeg")) small = shrink(f, 2000);
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL("https://firebasestorage.googleapis.com/v0/b/" + bucket + "/o?name=" + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20")).openConnection();
                c.setConnectTimeout(20000); c.setReadTimeout(120000); c.setDoOutput(true); c.setRequestMethod("POST");
                c.setRequestProperty("Authorization", "Firebase " + token);
                c.setRequestProperty("Content-Type", type);
                if (small != null) c.setFixedLengthStreamingMode(small.length); else c.setFixedLengthStreamingMode(f.length());
                try (OutputStream out = c.getOutputStream()) {
                    if (small != null) out.write(small);
                    else try (InputStream in = new FileInputStream(f)) { byte[] buf = new byte[65536]; int r; while ((r = in.read(buf)) > 0) out.write(buf, 0, r); }
                }
                int code = c.getResponseCode();
                InputStream is = code < 400 ? c.getInputStream() : c.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"))) { String l; while ((l = br.readLine()) != null) sb.append(l); }
                c.disconnect();
                if (code >= 400) { res = new JSONObject().put("ok", false).put("err", "HTTP " + code).toString(); }
                else {
                    JSONObject o = new JSONObject(sb.toString());
                    String tk = o.optString("downloadTokens", "").split(",")[0];
                    String url = "https://firebasestorage.googleapis.com/v0/b/" + bucket + "/o/" + java.net.URLEncoder.encode(path, "UTF-8").replace("+", "%20") + "?alt=media" + (tk.isEmpty() ? "" : "&token=" + tk);
                    res = new JSONObject().put("ok", true).put("url", url).put("type", small != null ? "image/jpeg" : type).toString();
                }
            } catch (Throwable e) {
                if (!res.contains("missing")) try { res = new JSONObject().put("ok", false).put("err", String.valueOf(e.getMessage())).toString(); } catch (Throwable ignored) {}
            }
            js(a, web, "window.lvMediaUp&&lvMediaUp(" + JSONObject.quote(n == null ? "" : n) + "," + res + ")");
        }).start();
    }

    static byte[] shrink(File f, int max) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int w = o.outWidth, h = o.outHeight;
            if (w <= 0 || h <= 0) return null;
            if (Math.max(w, h) <= max && f.length() < 1500000) return null;
            int s = 1; while (Math.max(w, h) / (s * 2) >= max) s *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = s;
            android.graphics.Bitmap b = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (b == null) return null;
            float k = Math.min(1f, (float) max / Math.max(b.getWidth(), b.getHeight()));
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postScale(k, k);
            int rot = 0;
            try {
                int or = new android.media.ExifInterface(f.getAbsolutePath()).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                rot = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            } catch (Throwable ignored) {}
            if (rot != 0) m.postRotate(rot);
            android.graphics.Bitmap r = android.graphics.Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            r.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, bo);
            byte[] out = bo.toByteArray();
            if (r != b) r.recycle(); b.recycle();
            return out.length < f.length() ? out : null;
        } catch (Throwable e) { return null; }
    }

    static void clear(Activity a, String files) {
        File d = dir(a);
        if (files == null || files.isEmpty() || "*".equals(files)) { File[] all = d.listFiles(); if (all != null) for (File f : all) f.delete(); return; }
        for (String n : files.split(",")) { n = n.trim(); if (n.isEmpty() || n.contains("/")) continue; new File(d, n).delete(); }
    }


    static String mimeOf(String n) {
        String l = n.toLowerCase();
        if (l.endsWith(".mp4") || l.endsWith(".m4v")) return "video/mp4";
        if (l.endsWith(".mov")) return "video/quicktime";
        if (l.endsWith(".webm")) return "video/webm";
        if (l.endsWith(".3gp")) return "video/3gpp";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".webp")) return "image/webp";
        if (l.endsWith(".heic") || l.endsWith(".heif")) return "image/heif";
        return "image/jpeg";
    }

    /** Liefert Originaldateien an die Web-App aus: …/__media/<datei> */
    static android.webkit.WebResourceResponse serve(Activity a, android.webkit.WebResourceRequest r) {
        try {
            String path = r.getUrl().getPath();
            if (path == null) return null;
            int i = path.indexOf("/__media/");
            if (i < 0) return null;
            String n = Uri.decode(path.substring(i + 9));
            if (n.isEmpty() || n.contains("/") || n.contains("..")) return null;
            File f = new File(dir(a), n);
            if (!f.exists()) return new android.webkit.WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(), new java.io.ByteArrayInputStream(new byte[0]));
            long len = f.length();
            Map<String, String> h = new HashMap<>();
            h.put("Accept-Ranges", "bytes");
            h.put("Cache-Control", "no-store");
            String range = r.getRequestHeaders() != null ? r.getRequestHeaders().get("Range") : null;
            if (range != null && range.startsWith("bytes=")) {
                String[] p = range.substring(6).split("-", 2);
                long st = p[0].isEmpty() ? 0 : Long.parseLong(p[0].trim());
                long en = p.length > 1 && !p[1].trim().isEmpty() ? Long.parseLong(p[1].trim()) : len - 1;
                if (en >= len) en = len - 1;
                if (st > en) st = 0;
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                long sk = st; while (sk > 0) { long k = in.skip(sk); if (k <= 0) break; sk -= k; }
                final long left0 = en - st + 1;
                java.io.InputStream lim = new java.io.FilterInputStream(in) {
                    long left = left0;
                    @Override public int read() throws java.io.IOException { if (left <= 0) return -1; int b = super.read(); if (b >= 0) left--; return b; }
                    @Override public int read(byte[] b, int o, int l) throws java.io.IOException { if (left <= 0) return -1; int n2 = super.read(b, o, (int) Math.min(l, left)); if (n2 > 0) left -= n2; return n2; }
                };
                h.put("Content-Range", "bytes " + st + "-" + en + "/" + len);
                h.put("Content-Length", String.valueOf(left0));
                return new android.webkit.WebResourceResponse(mimeOf(n), null, 206, "Partial Content", h, lim);
            }
            h.put("Content-Length", String.valueOf(len));
            return new android.webkit.WebResourceResponse(mimeOf(n), null, 200, "OK", h, new java.io.FileInputStream(f));
        } catch (Exception e) { return null; }
    }

    /** Standbilder aus einem Video, etwa jede Sekunde (höchstens max). */
    static String frames(Activity a, String n, int max) throws Exception {
        if (n == null || n.contains("/")) return "{}";
        File f = new File(dir(a), n);
        MediaMetadataRetriever mr = new MediaMetadataRetriever();
        JSONObject o = new JSONObject();
        JSONArray A = new JSONArray();
        try {
            mr.setDataSource(f.getAbsolutePath());
            String d = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            double dur = d == null ? 0 : Long.parseLong(d) / 1000.0;
            o.put("dur", dur);
            if (max < 1) max = 40;
            double step = Math.max(1.0, dur / max);
            for (double t = Math.min(0.5, dur / 2); t < dur; t += step) {
                Bitmap bm = mr.getFrameAtTime((long) (t * 1000000), MediaMetadataRetriever.OPTION_CLOSEST);
                if (bm == null) continue;
                float k = 384f / Math.max(bm.getWidth(), bm.getHeight());
                if (k < 1) bm = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(bm.getWidth() * k)), Math.max(1, Math.round(bm.getHeight() * k)), true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.JPEG, 65, bo);
                JSONObject fr = new JSONObject();
                fr.put("t", Math.round(t * 10) / 10.0);
                fr.put("u", "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
                A.put(fr);
            }
        } finally { try { mr.release(); } catch (Exception ignored) {} }
        o.put("frames", A);
        return o.toString();
    }

    /** Schneidet ein Stück aus dem Video (ohne Neukodierung, ab dem Schlüsselbild davor). */
    static String trim(Activity a, String n, double t0, double t1) throws Exception {
        if (n == null || n.contains("/")) return "";
        File src = new File(dir(a), n);
        String id = Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 46656), 36);
        File out = new File(dir(a), id + ".mp4");
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mx = null;
        try {
            ex.setDataSource(src.getAbsolutePath());
            mx = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int tc = ex.getTrackCount();
            int[] map = new int[tc];
            int vTrack = -1;
            for (int i = 0; i < tc; i++) {
                MediaFormat fm = ex.getTrackFormat(i);
                String mime = fm.getString(MediaFormat.KEY_MIME);
                if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) { map[i] = mx.addTrack(fm); ex.selectTrack(i); if (mime.startsWith("video/") && vTrack < 0) vTrack = i; }
                else map[i] = -1;
            }
            try {
                MediaMetadataRetriever mr = new MediaMetadataRetriever(); mr.setDataSource(src.getAbsolutePath());
                String rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION); mr.release();
                if (rot != null) mx.setOrientationHint(Integer.parseInt(rot));
            } catch (Exception ignored) {}
            mx.start();
            long us0 = (long) (t0 * 1000000), us1 = (long) (t1 * 1000000);
            ex.seekTo(us0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long base = -1;
            ByteBuffer buf = ByteBuffer.allocate(4 * 1024 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                int ti = ex.getSampleTrackIndex();
                if (ti < 0) break;
                long t = ex.getSampleTime();
                if (t > us1) break;
                if (map[ti] < 0) { ex.advance(); continue; }
                if (base < 0) base = t;
                bi.offset = 0; bi.size = ex.readSampleData(buf, 0);
                if (bi.size < 0) break;
                bi.presentationTimeUs = Math.max(0, t - base);
                int fl = ex.getSampleFlags();
                bi.flags = (fl & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                mx.writeSampleData(map[ti], buf, bi);
                ex.advance();
            }
            mx.stop();
        } catch (Exception e) {
            out.delete();
            return "";
        } finally {
            try { ex.release(); } catch (Exception ignored) {}
            try { if (mx != null) mx.release(); } catch (Exception ignored) {}
        }
        return out.exists() && out.length() > 0 ? out.getName() : "";
    }

    static void js(Activity a, WebView web, String code) { a.runOnUiThread(() -> { try { web.evaluateJavascript(code, null); } catch (Exception ignored) {} }); }
}
