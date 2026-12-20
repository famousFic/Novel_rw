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
import java.io.InputStream;
import java.nio.charset.Charset;

public class MainActivity extends Activity {

    private WebView webView;
    private ValueCallback<Uri[]> uploadMessage;
    private static final int REQUEST_FILE_OPEN = 100;

    // 记住当前打开的文件 Uri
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
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("text/plain");
                startActivityForResult(intent, REQUEST_FILE_OPEN);
                return true;
            }
        });

        webView.loadUrl("file:///android_asset/reader.html");
    }

    public class JSBridge {
        // JS 调用：保存（直接写回原文件）
        @JavascriptInterface
        public void saveFile(String b64Text) {
            if (currentFileUri == null) {
                // 没有打开过文件，提示用户先打开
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

        // JS 调用：获取当前文件名
        @JavascriptInterface
        public String getFileName() {
            return currentFileName;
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
                currentFileUri = uri; // ← 记住 Uri，保存时直接用
                results = new Uri[]{uri};

                // 读文件内容传给 JS
                try {
                    InputStream is = getContentResolver().openInputStream(uri);
                    byte[] bytes = new byte[is.available()];
                    is.read(bytes);
                    is.close();
                    String text = new String(bytes, Charset.forName("UTF-8"));
                    if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
                    currentFileName = getFileName(uri);
                    String b64 = Base64.encodeToString(text.getBytes("UTF-8"), Base64.NO_WRAP);
                    String finalName = currentFileName;
                    webView.post(() -> webView.evaluateJavascript(
                        "Native_onFileLoaded('" + escapeJs(finalName) + "','" + b64 + "')", null));
                } catch (Exception e) {
                    webView.post(() -> webView.evaluateJavascript("alert('读取失败: " + escapeJs(e.getMessage()) + "')", null));
                }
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
