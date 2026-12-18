package com.novelreader.webview;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public class MainActivity extends AppCompatActivity {

    private WebView web;
    private static final int REQ_PERM = 1001;
    private static final int REQ_PICK = 1002;
    private String currentPath = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestPerms();

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setDomStorageEnabled(true);
        s.setDefaultTextEncodingName("UTF-8");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        web.setWebViewClient(new WebViewClient());
        web.addJavascriptInterface(new Bridge(), "Native");
        web.loadUrl("file:///android_asset/reader.html");

        FrameLayout fl = new FrameLayout(this);
        fl.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(fl);
    }

    /* ============ JS 调用接口 ============ */
    public class Bridge {
        /** 打开系统文件选择器 */
        @JavascriptInterface
        public void pickFile() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("text/plain");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                try { startActivityForResult(Intent.createChooser(i, "选择TXT小说"), REQ_PICK); }
                catch (Exception e) { toast("没有可用的文件选择器"); }
            });
        }

        /** 按路径读取文件，返回 Base64(UTF-8) 或 "ERR:..." */
        @JavascriptInterface
        public String readFile(String path) {
            try {
                File f = new File(path);
                if (!f.exists() || !f.canRead()) return "ERR:文件不存在或无权限";
                byte[] b = readAll(f);
                return Base64.encodeToString(b, Base64.NO_WRAP);
            } catch (Exception e) { return "ERR:" + e.getMessage(); }
        }

        /** 保存到当前文件；path 为空则触发另存为 */
        @JavascriptInterface
        public String saveFile(String path, String b64) {
            try {
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                String target = (path == null || path.isEmpty()) ? currentPath : path;
                if (target == null || target.isEmpty()) return "ERR:没有目标路径";
                File f = new File(target);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !f.canWrite()) {
                    return "ERR:Android 11+ 不允许直接写入该目录，请保存到应用目录";
                }
                FileOutputStream fos = new FileOutputStream(f, false);
                fos.write(data); fos.flush(); fos.close();
                return "OK:" + f.getAbsolutePath();
            } catch (Exception e) { return "ERR:" + e.getMessage(); }
        }

        /** 列出某目录下的 txt 文件（JSON 数组字符串） */
        @JavascriptInterface
        public String listTxt(String dir) {
            try {
                File d = new File(dir);
                if (!d.exists() || !d.isDirectory()) return "[]";
                StringBuilder sb = new StringBuilder("[");
                File[] fs = d.listFiles((dir1, name) -> name.toLowerCase().endsWith(".txt"));
                if (fs != null) {
                    for (int i = 0; i < fs.length; i++) {
                        if (i > 0) sb.append(",");
                        sb.append("{\"name\":\"").append(esc(fs[i].getName()))
                          .append("\",\"path\":\"").append(esc(fs[i].getAbsolutePath()))
                          .append("\",\"size\":").append(fs[i].length()).append("}");
                    }
                }
                sb.append("]");
                return sb.toString();
            } catch (Exception e) { return "[]"; }
        }

        /** 应用专属目录（可写，无权限问题） */
        @JavascriptInterface
        public String getAppDir() {
            File f = getExternalFilesDir(null);
            return f == null ? "" : f.getAbsolutePath();
        }

        @JavascriptInterface
        public String getDownloadsDir() {
            return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();
        }

        @JavascriptInterface
        public void toastMsg(String m) { toast(m); }

        @JavascriptInterface
        public void openStorageSettings() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                } catch (Exception ignored) {}
            }
        }
    }

    /* ============ 文件选择回调 ============ */
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri == null) return;
            String path = uri.getPath();
            try {
                byte[] b = readAll(openInputStream(uri));
                String b64 = Base64.encodeToString(b, Base64.NO_WRAP);
                String name = path == null ? "untitled.txt" : new File(path).getName();
                currentPath = (path != null && path.contains("/")) ? path : "";
                web.evaluateJavascript("Native_onFileLoaded(" + jsStr(name) + "," + jsStr(b64) + "," + jsStr(currentPath) + ")", null);
            } catch (Exception e) {
                toast("读取失败：" + e.getMessage());
            }
        }
    }

    /* ============ 工具 ============ */
    private void requestPerms() {
        String[] p;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            p = new String[]{Manifest.permission.READ_MEDIA_TEXT};
        } else {
            p = new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE};
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
            }
        }
        ActivityCompat.requestPermissions(this, p, REQ_PERM);
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream fis = new FileInputStream(f);
        try { return readAll(fis); } finally { fis.close(); }
    }
    private static byte[] readAll(java.io.InputStream is) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private static String esc(String s) { return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\""); }
    private static String jsStr(String s) { return "\"" + esc(s) + "\""; }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
