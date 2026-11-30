package com.nutzdev.zekasorulari;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {

    private WebView web;
    private FrameLayout root;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#17183F"));
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#17183F"));
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        // Android 15 (targetSdk 35) draws apps edge-to-edge: keep content clear of the status and navigation bars.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets b = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(true);

        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) { callback.onCustomViewHidden(); return; }
                customView = view; customCallback = callback;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.GONE);
            }
            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                root.removeView(customView);
                customView = null;
                web.setVisibility(View.VISIBLE);
                if (customCallback != null) customCallback.onCustomViewHidden();
                customCallback = null;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        web.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    public void onBackPressed() {
        if (customView != null) { web.getWebChromeClient().onHideCustomView(); return; }
        super.onBackPressed();
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    private void copyToClipboard(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Zeka Soruları", text));
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    /** Copies an asset (e.g. www/videolar/zeka_sorusu_5.mp4) into cache/share and returns its content Uri. */
    private Uri cacheForShare(String assetPath) throws Exception {
        File dir = new File(getCacheDir(), "share");
        if (!dir.exists()) dir.mkdirs();
        String name = assetPath.substring(assetPath.lastIndexOf('/') + 1);
        File out = new File(dir, name);
        if (!out.exists() || out.length() == 0) {
            try (InputStream in = getAssets().open(assetPath); OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[1 << 16]; int r;
                while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            }
        }
        return Uri.parse("content://" + ShareProvider.AUTHORITY + "/" + name);
    }

    private String packageFor(String platform) {
        switch (platform) {
            case "ig": return installed("com.instagram.android") ? "com.instagram.android" : null;
            case "tk":
                if (installed("com.zhiliaoapp.musically")) return "com.zhiliaoapp.musically";
                if (installed("com.ss.android.ugc.trill")) return "com.ss.android.ugc.trill";
                return null;
            case "yt": return installed("com.google.android.youtube") ? "com.google.android.youtube" : null;
            default: return null;
        }
    }

    private void doShare(String platform, String asset, String text, String subject) {
        new Thread(() -> {
            try {
                Uri uri = cacheForShare(asset);
                runOnUiThread(() -> {
                    copyToClipboard(text);
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("video/mp4");
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.putExtra(Intent.EXTRA_TEXT, text);
                    if (subject != null && !subject.isEmpty()) {
                        send.putExtra(Intent.EXTRA_SUBJECT, subject);
                        send.putExtra(Intent.EXTRA_TITLE, subject);
                    }
                    send.setClipData(ClipData.newRawUri("", uri));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    String pkg = packageFor(platform);
                    try {
                        if (pkg != null) { send.setPackage(pkg); startActivity(send); }
                        else startActivity(Intent.createChooser(send, "Videoyu paylaş"));
                    } catch (ActivityNotFoundException e) {
                        send.setPackage(null);
                        startActivity(Intent.createChooser(send, "Videoyu paylaş"));
                    }
                    Toast.makeText(this, "Açıklama ve etiketler kopyalandı.\nAçıklama kutusuna basılı tutup Yapıştır de.", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                toast("Video hazırlanamadı: " + e.getMessage());
            }
        }).start();
    }

    private void doSave(String asset, String fileName, String mime) {
        new Thread(() -> {
            boolean video = mime.startsWith("video");
            ContentResolver cr = getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/Zeka Sorulari");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri coll = video ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                             : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri item = null;
            try {
                item = cr.insert(coll, v);
                if (item == null) throw new Exception("kayıt oluşturulamadı");
                try (InputStream in = getAssets().open(asset); OutputStream os = cr.openOutputStream(item)) {
                    byte[] buf = new byte[1 << 16]; int r;
                    while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(item, done, null, null);
                toast((video ? "Video" : "Küçük resim") + " galeriye kaydedildi");
            } catch (Exception e) {
                if (item != null) cr.delete(item, null, null);
                toast("Kaydedilemedi: " + e.getMessage());
            }
        }).start();
    }

    /** Methods called from the page as Android.xxx(...) */
    public class Bridge {
        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> {
                copyToClipboard(text);
                Toast.makeText(MainActivity.this, "Kopyalandı", Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void share(String platform, String asset, String text, String subject) {
            doShare(platform, asset, text, subject);
        }

        @JavascriptInterface
        public void save(String asset, String fileName, String mime) {
            doSave(asset, fileName, mime);
        }
    }
}
