package com.novelreader.webview;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.util.Base64;
import java.io.OutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;

public class MainActivity extends Activity {

    private WebView webView;
    private ValueCallback<Uri[]> uploadMessage;
    private static final int REQUEST_FILE_OPEN = 100;

    private static final String PREFS = "reader_prefs";
    private static final String KEY_URI = "last_file_uri";
    private static final String KEY_NAME = "last_file_name";

    private Uri currentFileUri = null;
    private String currentFileName = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setDomStorageEnabled(true);

        webView.addJavascriptInterface(new JSBridge(), "Android");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams params) {
                uploadMessage = filePathCallback;
                // 打开文件选择器，定位到下载目录
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/plain");
                // 关键：指定初始目录为下载文件夹，这样直接看到文件列表
                Uri downloadsUri = Uri.parse("content://com.android.externalstorage.documents/document/primary:Download");
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloadsUri);
                startActivityForResult(intent, REQUEST_FILE_OPEN);
                return true;
            }
        });

        webView.loadUrl("file:///android_asset/reader.html");

        // 启动时尝试恢复上次打开的文件
        restoreLastFile();
    }

    /** 恢复上次打开的文件 */
    private void restoreLastFile() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String uriStr = sp.getString(KEY_URI, null);
        String name = sp.getString(KEY_NAME, "未知文件");
        if (uriStr == null) return;

        Uri uri = Uri.parse(uriStr);
        currentFileUri = uri;
        currentFileName = name;

        // 尝试读取（持久权限下可以读到）
        readUriAndSendToJs(uri, name);
    }

    /** 读取 Uri 内容并传给 JS */
    private void readUriAndSendToJs(Uri uri, String displayName) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            byte[] bytes = new byte[is.available()];
            is.read(bytes);
            is.close();
            String text = new String(bytes, Charset.forName("UTF-8"));
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
            String b64 = Base64.encodeToString(text.getBytes("UTF-8"), Base64.NO_WRAP);
            String finalName = displayName;
            String finalB64 = b64;
            webView.post(() -> webView.evaluateJavascript(
                "Native_onFileLoaded('" + escapeJs(finalName) + "','" + finalB64 + "')", null));
        } catch (Exception e) {
            // 权限失效等情况下静默失败，不影响使用
            webView.post(() -> webView.evaluateJavascript(
                "console.log('自动恢复失败: " + escapeJs(e.getMessage()) + "')", null));
        }
    }

    public class JSBridge {
        @JavascriptInterface
        public void saveFile(String b64Text) {
            if (currentFileUri == null) {
                webView.post(() -> webView.evaluateJavascript("Android.onSaveResult(false,'请先打开一个文件')", null));
                return;
            }
            try {
                OutputStream os = getContentResolver().openOutputStream(currentFileUri);
                byte[] bytes = Base64.decode(b64Text, Base64.DEFAULT);
                os.write(bytes);
                os.close();
                webView.post(() -> webView.evaluateJavascript("Android.onSaveResult(true)", null));
            } catch (Exception e) {
                webView.post(() -> webView.evaluateJavascript("Android.onSaveResult(false,'" + escapeJs(e.getMessage()) + "')", null));
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_FILE_OPEN) {
            if (uploadMessage == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri uri = data.getData();
                currentFileUri = uri;
                results = new Uri[]{uri};

                // ★ 关键：把临时权限转成持久权限，APP重启后还能用
                try {
                    getContentResolver().takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Exception e) {
                    // 有些文档提供者不支持持久化，不影响本次使用
                }

                // 保存 Uri 和文件名到 SharedPreferences
                String name = getFileName(uri);
                currentFileName = name;
                SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
                sp.edit().putString(KEY_URI, uri.toString()).putString(KEY_NAME, name).apply();

                // 读文件传给 JS
                readUriAndSendToJs(uri, name);
            }
            uploadMessage.onReceiveValue(results);
            uploadMessage = null;
        }
    }

    private String getFileName(Uri uri) {
        String result = "unknown.txt";
        if (uri.getScheme().equals("content")) {
            try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0) result = cursor.getString(idx);
                }
            }
        } else if (uri.getScheme().equals("file")) {
            result = uri.getLastPathSegment();
        }
        return result;
    }

    private String escapeJs(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n").replace("\r", "");
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
