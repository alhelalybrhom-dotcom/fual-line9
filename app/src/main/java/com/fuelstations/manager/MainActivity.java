package com.fuelstations.manager;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.text.InputType;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
    private static final int REQ_SAVE = 1;
    private static final int REQ_PICK = 2;

    private WebView web;
    private ValueCallback<Uri[]> picker;
    private LinearLayout setup;
    private EditText addr;
    private TextView msg;
    private String base = "";
    private SharedPreferences prefs;
    private File camFile;
    private Uri camUri;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B6B4D);
        root.addView(web);
        setContentView(root);

        // Android 15 draws edge to edge: keep content clear of system bars and keyboard
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((View v, WindowInsets in) -> {
                android.graphics.Insets b = in.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime()
                                | WindowInsets.Type.displayCutout());
                v.setPadding(b.left, b.top, b.right, b.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setTextZoom(100);

        prefs = getSharedPreferences("srv", MODE_PRIVATE);
        String fixedUrl = getString(R.string.default_server_url).trim();
        while (fixedUrl.endsWith("/")) fixedUrl = fixedUrl.substring(0, fixedUrl.length() - 1);
        base = fixedUrl.isEmpty() ? prefs.getString("url", "") : fixedUrl;
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // stay on the configured server; anything else opens outside the app
                if (r.getUrl().toString().startsWith(base)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception e) { }
                return true;
            }
            @Override
            public void onPageStarted(WebView v, String url, Bitmap f) {
                // the file bridge exists only for pages of the configured server
                if (!url.startsWith(base)) v.stopLoading();
            }
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) showSetup("تعذّر الاتصال بالخادم. تأكد من العنوان ومن اتصال الجوال بالشبكة.");
            }
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return staticResponse(r);
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                CookieManager.getInstance().flush();
            }
        });
        // WebChromeClient enables alert/confirm and the file picker used by restore
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                String[] acc = p.getAcceptTypes();
                java.util.ArrayList<String> types = new java.util.ArrayList<>();
                if (acc != null) {
                    for (String a : acc) {
                        if (a == null) continue;
                        a = a.trim();
                        if (a.contains("/") && !a.startsWith(".")) types.add(a);
                        else if (a.equals(".pdf")) types.add("application/pdf");
                        else if (a.equals(".xlsx")) types.add("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                        else if (a.equals(".csv")) { types.add("text/csv"); types.add("text/comma-separated-values"); types.add("application/vnd.ms-excel"); }
                    }
                }
                if (types.size() == 1) i.setType(types.get(0));
                else if (types.size() > 1) {
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_MIME_TYPES, types.toArray(new String[0]));
                } else i.setType("*/*");
                Intent send = i;
                boolean wantsImage = types.isEmpty();
                for (String t : types) if (t.startsWith("image/")) wantsImage = true;
                if (wantsImage) {
                    try {
                        File dir = new File(getCacheDir(), "cam");
                        dir.mkdirs();
                        camFile = new File(dir, "IMG_" + System.currentTimeMillis() + ".jpg");
                        camUri = androidx.core.content.FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fp", camFile);
                        Intent cam = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
                        cam.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, camUri);
                        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        send = Intent.createChooser(i, "اختر مصدر الملف");
                        send.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cam});
                    } catch (Exception e) {
                        camFile = null;
                        camUri = null;
                        send = i;
                    }
                } else {
                    camFile = null;
                    camUri = null;
                }
                try {
                    startActivityForResult(send, REQ_PICK);
                } catch (ActivityNotFoundException e) {
                    picker = null;
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 77);
        }
        fetchPushToken();
        buildSetup(root);
        if (base.isEmpty()) showSetup(""); else web.loadUrl(base);
    }

    // Static pages are served network-first and cached, so the app still opens when the server is off.
    private static String staticName(String path) {
        switch (path) {
            case "": case "/": case "/index.html": return "index.html";
            case "/app.js": return "app.js";
            case "/shim.js": return "shim.js";
            case "/i18n.js": return "i18n.js";
            case "/app.css": return "app.css";
            case "/favicon.svg": return "favicon.svg";
            case "/pwa.js": return "pwa.js";
            case "/manifest.webmanifest": return "manifest.webmanifest";
            case "/icon-192.png": return "icon-192.png";
            case "/icon-512.png": return "icon-512.png";
            default: return null;
        }
    }

    private static String mimeOfName(String n) {
        if (n.endsWith(".html")) return "text/html";
        if (n.endsWith(".js")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".webmanifest")) return "application/manifest+json";
        return "image/svg+xml";
    }

    private final java.util.Set<String> refreshed = new java.util.HashSet<>();

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    private byte[] download(String name) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(base + ("index.html".equals(name) ? "/" : "/" + name)).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(10000);
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) { return readAll(in); }
        } catch (Exception e) {
            return null;
        }
    }

    private void refreshInBackground(String name, File f) {
        synchronized (refreshed) {
            if (!refreshed.add(base + name)) return;
        }
        new Thread(() -> {
            byte[] d = download(name);
            if (d != null && d.length > 0) {
                try (OutputStream out = new FileOutputStream(f)) { out.write(d); } catch (Exception e) { }
            }
        }).start();
    }

    // Cache first: the app opens instantly; fresh copies are fetched in the background for the next launch.
    private WebResourceResponse staticResponse(WebResourceRequest r) {
        try {
            if (base.isEmpty() || !"GET".equals(r.getMethod())) return null;
            String u = r.getUrl().toString();
            if (!u.startsWith(base)) return null;
            String path = r.getUrl().getPath();
            String name = staticName(path == null ? "" : path);
            if (name == null) return null;
            File dir = new File(getFilesDir(), "webcache");
            dir.mkdirs();
            File f = new File(dir, name);
            byte[] data = null;
            if (f.exists()) {
                try (InputStream in = new FileInputStream(f)) { data = readAll(in); }
                refreshInBackground(name, f);
            } else {
                data = download(name);
                if (data != null) {
                    try (OutputStream out = new FileOutputStream(f)) { out.write(data); } catch (Exception e) { }
                }
            }
            if (data == null || data.length == 0) return null;
            return new WebResourceResponse(mimeOfName(name), "utf-8", new ByteArrayInputStream(data));
        } catch (Exception e) {
            return null;
        }
    }

    private void buildSetup(FrameLayout root) {
        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        setup.setGravity(Gravity.CENTER);
        setup.setBackgroundColor(0xFFF4F7F5);
        setup.setPadding(48, 48, 48, 48);
        TextView t = new TextView(this);
        t.setText("عنوان خادم فولت لاين");
        t.setTextSize(22);
        t.setGravity(Gravity.CENTER);
        TextView h = new TextView(this);
        h.setText("مثال: http://192.168.1.20:8080 (شبكة محلية) أو https://example.com (إنترنت)");
        h.setGravity(Gravity.CENTER);
        h.setPadding(0, 16, 0, 16);
        addr = new EditText(this);
        addr.setSingleLine(true);
        addr.setHint("http://");
        addr.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        addr.setTextDirection(View.TEXT_DIRECTION_LTR);
        Button go = new Button(this);
        go.setText("اتصال");
        go.setOnClickListener(v -> connect());
        msg = new TextView(this);
        msg.setTextColor(0xFFB3261E);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, 16, 0, 0);
        setup.addView(t);
        setup.addView(h);
        setup.addView(addr);
        setup.addView(go);
        setup.addView(msg);
        setup.setVisibility(View.GONE);
        root.addView(setup);
    }

    private void showSetup(String m) {
        runOnUiThread(() -> {
            addr.setText(base);
            msg.setText(m);
            setup.setVisibility(View.VISIBLE);
            setup.bringToFront();
        });
    }

    private void connect() {
        String u = addr.getText().toString().trim();
        if (u.isEmpty()) { msg.setText("اكتب عنوان الخادم"); return; }
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        String fx = getString(R.string.default_server_url).trim();
        while (fx.endsWith("/")) fx = fx.substring(0, fx.length() - 1);
        if (!fx.isEmpty()) u = fx;
        base = u;
        prefs.edit().putString("url", base).apply();
        setup.setVisibility(View.GONE);
        web.loadUrl(base);
    }


    static void showAlert(Context c, String title, String text, int id) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel("alerts", "تنبيهات فولت لاين", NotificationManager.IMPORTANCE_HIGH));
            }
            Intent open = new Intent(c, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "alerts") : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle(title).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(pi);
            nm.notify(id, b.build());
        } catch (Exception e) { }
    }

    private void fetchPushToken() {
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken().addOnCompleteListener(t -> {
                try {
                    if (t.isSuccessful() && t.getResult() != null) prefs.edit().putString("fcm", t.getResult()).apply();
                } catch (Throwable e) { }
            });
        } catch (Throwable e) { }
    }

    private File pending() {
        return new File(getCacheDir(), "pending-export");
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show();
    }

    private class Bridge {
        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            try (OutputStream out = new FileOutputStream(pending())) {
                out.write(Base64.decode(base64, Base64.DEFAULT));
            } catch (Exception e) {
                runOnUiThread(() -> toast("تعذّر تجهيز الملف"));
                return;
            }
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType(mime);
                i.putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, REQ_SAVE);
                } catch (ActivityNotFoundException e) {
                    toast("لا يوجد تطبيق ملفات على الجهاز");
                }
            });
        }

        @JavascriptInterface
        public void pushAlert(String title, String text, int id) {
            showAlert(MainActivity.this, title, text, id);
        }

        @JavascriptInterface
        public String getPushToken() {
            return prefs.getString("fcm", "");
        }

        @JavascriptInterface
        public void changeServer() {
            showSetup("");
        }

        @JavascriptInterface
        public void copyText(String text) {
            runOnUiThread(() -> {
                ClipboardManager c = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                c.setPrimaryClip(ClipData.newPlainText("report", text));
            });
        }
    }

    @Override
    protected void onActivityResult(int req, int result, Intent data) {
        Uri uri = (result == RESULT_OK && data != null) ? data.getData() : null;
        if (req == REQ_PICK && result == RESULT_OK && uri == null && camFile != null && camFile.length() > 0) uri = camUri;
        if (req == REQ_PICK && picker != null) {
            picker.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picker = null;
        } else if (req == REQ_SAVE && uri != null) {
            try (InputStream in = new FileInputStream(pending());
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                toast("تم حفظ الملف");
            } catch (Exception e) {
                toast("تعذّر حفظ الملف");
            }
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.appBack?window.appBack():false", handled -> {
            if (!"true".equals(handled)) finish();
        });
    }
}
