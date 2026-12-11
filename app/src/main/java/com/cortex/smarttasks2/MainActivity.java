package com.cortex.smarttasks2;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

public class MainActivity extends Activity {
    private WebView webView;
    private ValueCallback<Uri[]> fileUploadCallback;
    private static final int FILE_CHOOSER_REQ = 1001;
    private static final String PREF_NAME = "cx_vault_store";
    private static final String PREF_KEY = "cx_license_token";
    private static final String TG_HANDLE = "CortX_Team";

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScreenGuard.apply(this);

        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
        );

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#0b1120"));
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setMediaPlaybackRequiresUserGesture(false);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("https://t.me/") || url.startsWith("tg://"))) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        return true;
                    } catch (Exception ignored) {}
                }
                return false;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (fileUploadCallback != null) fileUploadCallback.onReceiveValue(null);
                fileUploadCallback = filePathCallback;
                try {
                    startActivityForResult(fileChooserParams.createIntent(), FILE_CHOOSER_REQ);
                } catch (Exception e) {
                    Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                    fallback.addCategory(Intent.CATEGORY_OPENABLE);
                    fallback.setType("*/*");
                    startActivityForResult(Intent.createChooser(fallback, "اختر ملفاً"), FILE_CHOOSER_REQ);
                }
                return true;
            }
        });
        webView.addJavascriptInterface(new VaultBridge(), "VaultBridge");

        // Try offline auto-unlock from saved verified license
        SharedPreferences prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE);
        String savedToken = prefs.getString(PREF_KEY, null);
        if (savedToken != null) {
            try {
                String decryptedHtml = CryptoVault.verifyAndDecryptHtml(this, savedToken);
                webView.loadDataWithBaseURL("https://app.local/", decryptedHtml, "text/html", "UTF-8", null);
                return;
            } catch (Exception ignored) {}
        }

        // Otherwise load local lock screen (app.enc remains completely encrypted!)
        webView.loadUrl("file:///android_asset/lock.html");
    }

    private class VaultBridge {
        @JavascriptInterface
        public String getDeviceCode() {
            return CryptoVault.getDeviceCode(MainActivity.this);
        }

        @JavascriptInterface
        public void copyDeviceCode() {
            String code = CryptoVault.getDeviceCode(MainActivity.this);
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("DeviceCode", code));
            runOnUiThread(() -> Toast.makeText(MainActivity.this, "تم نسخ كود الجهاز: " + code, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface
        public String pasteClipboard() {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                return cs != null ? cs.toString() : "";
            }
            return "";
        }

        @JavascriptInterface
        public void openTelegram() {
            String code = CryptoVault.getDeviceCode(MainActivity.this);
            String msg = Uri.encode("مرحباً، أرغب بتفعيل تطبيق " + getString(R.string.app_name) + "\nكود جهازي: " + code);
            String url = "https://t.me/" + TG_HANDLE + "?text=" + msg;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "تواصل معنا على تلغرام: @" + TG_HANDLE, Toast.LENGTH_LONG).show();
                }
            });
        }

        @JavascriptInterface
        public String activate(String code) {
            try {
                String decryptedHtml = CryptoVault.verifyAndDecryptHtml(MainActivity.this, code);
                getSharedPreferences(PREF_NAME, MODE_PRIVATE).edit().putString(PREF_KEY, code.trim()).apply();
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "تم التفعيل بنجاح! مرحباً بك 🎉", Toast.LENGTH_SHORT).show();
                    webView.loadDataWithBaseURL("https://app.local/", decryptedHtml, "text/html", "UTF-8", null);
                });
                return "OK";
            } catch (Exception e) {
                return e.getMessage() != null ? e.getMessage() : "رمز التفعيل غير صالح.";
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ) {
            if (fileUploadCallback != null) {
                Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
                if (results == null && resultCode == RESULT_OK && data != null && data.getData() != null) {
                    results = new Uri[]{ data.getData() };
                }
                fileUploadCallback.onReceiveValue(results);
                fileUploadCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
