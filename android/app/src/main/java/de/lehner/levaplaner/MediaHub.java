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

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

import androidx.core.content.FileProvider;

/** Fotos/Videos des Tages: auswählen, in den App-Speicher kopieren, Vorschaubild an die Web-App geben, gesammelt an WhatsApp schicken. */
class MediaHub {
    static final int REQ = 21;

    static File dir(Activity a) { File d = new File(a.getCacheDir(), "share/media"); d.mkdirs(); return d; }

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
        try (InputStream in = cr.openInputStream(u); OutputStream out = new FileOutputStream(f)) {
            if (in == null) return null;
            byte[] buf = new byte[65536]; int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        }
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
        if (U.isEmpty()) return false;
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

    static void clear(Activity a, String files) {
        File d = dir(a);
        if (files == null || files.isEmpty() || "*".equals(files)) { File[] all = d.listFiles(); if (all != null) for (File f : all) f.delete(); return; }
        for (String n : files.split(",")) { n = n.trim(); if (n.isEmpty() || n.contains("/")) continue; new File(d, n).delete(); }
    }

    static void js(Activity a, WebView web, String code) { a.runOnUiThread(() -> { try { web.evaluateJavascript(code, null); } catch (Exception ignored) {} }); }
}
