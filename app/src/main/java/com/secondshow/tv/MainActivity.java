package com.secondshow.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Second Show player proof of concept.
 *
 * This build tests the official BingeAPI embed in Android WebView only.
 * It intentionally does not load or scrape BingeBang's catalogue pages.
 */
public final class MainActivity extends Activity {
    private static final long LONG_BACK_MS = 750L;
    private static final String PLAYER_BASE_URL = "https://secondshow.app/";

    private FrameLayout root;
    private WebView webView;
    private LinearLayout loadingPanel;
    private TextView loadingSubtitle;
    private ProgressBar loadingProgress;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private long backDownAt = 0L;
    private boolean finishing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveMode();
        buildLayout();
        configureWebView();
        loadPlayerPage();
    }

    private void buildLayout() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(5, 6, 9));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(webView);

        loadingPanel = new LinearLayout(this);
        loadingPanel.setOrientation(LinearLayout.VERTICAL);
        loadingPanel.setGravity(Gravity.CENTER);
        loadingPanel.setBackgroundColor(Color.rgb(5, 6, 9));
        loadingPanel.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView brand = new TextView(this);
        brand.setText("SECOND SHOW");
        brand.setTextColor(Color.rgb(230, 184, 92));
        brand.setTextSize(30);
        brand.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        brand.setLetterSpacing(0.12f);
        brand.setGravity(Gravity.CENTER);
        loadingPanel.addView(brand);

        loadingSubtitle = new TextView(this);
        loadingSubtitle.setText("Opening the BingeAPI player test");
        loadingSubtitle.setTextColor(Color.rgb(190, 192, 202));
        loadingSubtitle.setTextSize(16);
        loadingSubtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(12);
        loadingPanel.addView(loadingSubtitle, subtitleParams);

        loadingProgress = new ProgressBar(this);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        progressParams.topMargin = dp(24);
        loadingPanel.addView(loadingProgress, progressParams);

        root.addView(loadingPanel);
        setContentView(root);
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setTextZoom(100);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setDefaultTextEncodingName("UTF-8");
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);

        // The player iframe needs third-party cookies/storage support in WebView.
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // The app only permits secure web navigation.
                return !"https".equalsIgnoreCase(request.getUrl().getScheme());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loadingPanel.setVisibility(View.GONE);
                webView.setVisibility(View.VISIBLE);
                webView.requestFocus();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    loadingSubtitle.setText("The player page could not be opened. Check the TV's internet connection.");
                    loadingProgress.setVisibility(View.GONE);
                    loadingPanel.setVisibility(View.VISIBLE);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customVideoView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customVideoView = view;
                customViewCallback = callback;
                customVideoView.setFocusable(true);
                customVideoView.setFocusableInTouchMode(true);
                webView.setVisibility(View.GONE);
                loadingPanel.setVisibility(View.GONE);
                root.addView(customVideoView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                customVideoView.requestFocus();
                applyImmersiveMode();
            }

            @Override
            public void onHideCustomView() {
                leaveFullscreenVideo(false);
            }
        });
    }

    private void loadPlayerPage() {
        try (InputStream input = getAssets().open("player.html");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            String html = new String(output.toByteArray(), StandardCharsets.UTF_8);
            webView.loadDataWithBaseURL(PLAYER_BASE_URL, html, "text/html", "UTF-8", null);
        } catch (IOException error) {
            loadingSubtitle.setText("The built-in player page is missing. Reinstall Second Show.");
            loadingProgress.setVisibility(View.GONE);
        }
    }

    private void leaveFullscreenVideo(boolean notifyPage) {
        if (customVideoView == null) return;
        try {
            root.removeView(customVideoView);
        } catch (Exception ignored) { }
        customVideoView = null;
        webView.setVisibility(View.VISIBLE);
        WebChromeClient.CustomViewCallback callback = customViewCallback;
        customViewCallback = null;
        if (notifyPage && callback != null) {
            try {
                callback.onCustomViewHidden();
            } catch (Exception ignored) { }
        }
        applyImmersiveMode();
        webView.requestFocus();
    }

    private void applyImmersiveMode() {
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    backDownAt = SystemClock.uptimeMillis();
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                long held = backDownAt == 0L
                        ? 0L : SystemClock.uptimeMillis() - backDownAt;
                backDownAt = 0L;
                if (held >= LONG_BACK_MS) {
                    exitApp();
                } else {
                    handleShortBack();
                }
                return true;
            }
        }
        // D-pad, OK and media keys are passed to the BingeAPI player in WebView.
        return super.dispatchKeyEvent(event);
    }

    private void handleShortBack() {
        if (customVideoView != null) {
            leaveFullscreenVideo(true);
        } else {
            Toast.makeText(this, "Hold BACK to exit Second Show", Toast.LENGTH_SHORT).show();
        }
    }

    private void exitApp() {
        finishing = true;
        if (customVideoView != null) {
            leaveFullscreenVideo(true);
        }
        if (webView != null) {
            webView.stopLoading();
            CookieManager.getInstance().flush();
            webView.onPause();
            webView.destroy();
            webView = null;
        }
        finishAndRemoveTask();
    }

    @Override
    public void onBackPressed() {
        // Back handling is implemented in dispatchKeyEvent for long-press support.
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveMode();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (!finishing && webView != null) {
            CookieManager.getInstance().flush();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
