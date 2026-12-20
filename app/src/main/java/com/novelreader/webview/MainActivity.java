package com.novelreader.webview;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.util.Base64;
import android.widget.Toast;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;

public class MainActivity extends Activity {

    private WebView webView;
    private ValueCallback<Uri[]> uploadMessage;
    private static final int REQUEST_FILE_OPEN = 100;
    private static final int REQUEST_FILE_SAVE = 101;
    private String pendingSaveText = "";
    private String pendingSaveName = "novel.txt";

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

        // 注入 JS 桥，JS 里用 window.Android.xxx() 调用
        webView.addJavascriptInterface(new JSBridge(), "Android");

        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams params) {
                uploadMessage = filePathCallback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/plain");
                startActivityForResult(intent, REQUEST_FILE_OPEN);
                return true;
            }
        });

        webView.loadUrl("file:///android_asset/reader.html");
    }

    // JS 桥
    public class JSBridge {
        @JavascriptInterface
        public void saveFile(String b64Text, String fileName) {
            pendingSaveText = b64Text;
            pendingSaveName = fileName;
            // 用 SAF 创建保存对话框
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("text/plain");
            intent.putExtra(Intent.EXTRA_TITLE, fileName);
            runOnUiThread(() -> startActivityForResult(intent, REQUEST_FILE_SAVE));
        }

        @JavascriptInterface
        public void showToast(String msg) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show());
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_FILE_OPEN) {
            if (uploadMessage == null) return;
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                results = new Uri[]{data.getData()};
                // 读文件内容传给 JS
                try {
                    Uri uri = data.getData();
                    java.io.InputStream is = getContentResolver().openInputStream(uri);
                    byte[] bytes = new byte[is.available()];
                    is.read(bytes);
                    is.close();
                    String text = new String(bytes, Charset.forName("UTF-8"));
                    // 去掉 BOM
                    if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
                    String name = fileNameFromUri(uri);
                    String path = uri.toString();
                    // Base64 编码传给 JS
                    String b64 = Base64.encodeToString(text.getBytes("UTF-8"), Base64.NO_WRAP);
                    webView.post(() -> webView.evaluateJavascript(
                        "Native_onFileLoaded('" + escapeJs(name) + "','" + b64 + "','" + escapeJs(path) + "')", null));
                } catch (Exception e) {
                    webView.post(() -> webView.evaluateJavascript("alert('读取失败: " + escapeJs(e.getMessage()) + "')", null));
                }
            }
            uploadMessage.onReceiveValue(results);
            uploadMessage = null;

        } else if (requestCode == REQUEST_FILE_SAVE) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                try {
                    Uri uri = data.getData();
                    OutputStream os = getContentResolver().openOutputStream(uri);
                    // pendingSaveText 是 Base64 编码的
                    byte[] bytes = Base64.decode(pendingSaveText, Base64.DEFAULT);
                    os.write(bytes);
                    os.close();
                    webView.post(() -> webView.evaluateJavascript("Android.onSaveResult(true)", null));
                } catch (Exception e) {
                    webView.post(() -> webView.evaluateJavascript("Android.onSaveResult(false,'" + escapeJs(e.getMessage()) + "')", null));
                }
            }
        }
    }

    private String fileNameFromUri(Uri uri) {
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
        return s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n");
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) webView.goBack();
        else super.onBackPressed();
    }
}
