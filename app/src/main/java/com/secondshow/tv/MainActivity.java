package com.secondshow.tv;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONTokener;

import java.net.URI;
import java.util.Locale;

/**
 * Second Show: a simple Android TV shell for BingeBang's own TV interface.
 * The website and its native player remain responsible for catalogue and playback UI.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "second_show_settings";
    private static final String PREF_LAST_DOMAIN = "last_working_domain";
    private static final String GATEWAY_URL = "https://bingebang.club/";
    private static final String FALLBACK_DOMAIN = "https://bingebang.sx";
    private static final String TV_PATH = "/tv-mode";
    private static final long LONG_BACK_MS = 750L;

    private FrameLayout root;
    private WebView webView;
    private LinearLayout loadingPanel;
    private TextView loadingSubtitle;
    private ProgressBar loadingProgress;
    private TextView diagnosticsPanel;
    private String lastConsoleError = "No JavaScript console errors captured";
    private int lastPageProgress = 0;
    private boolean layoutOverrideEnabled = false;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private boolean gatewayLookupInProgress = false;
    private boolean initialSiteLoaded = false;
    private boolean clearGatewayHistoryAfterInitialLoad = false;
    private boolean loadingError = false;
    private boolean finishing = false;
    private long backDownAt = 0L;
    private long centerDownAt = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveMode();
        buildLayout();
        configureWebView();
        resolveDomainAndOpenTvMode();
    }

    private void buildLayout() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(8, 9, 13));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.rgb(8, 9, 13));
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
        loadingPanel.setBackgroundColor(Color.rgb(8, 9, 13));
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

        TextView subtitle = new TextView(this);
        subtitle.setText("Opening your TV experience");
        loadingSubtitle = subtitle;
        subtitle.setTextColor(Color.rgb(190, 192, 202));
        subtitle.setTextSize(16);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(12);
        loadingPanel.addView(subtitle, subtitleParams);

        ProgressBar progress = new ProgressBar(this);
        loadingProgress = progress;
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        progressParams.topMargin = dp(24);
        loadingPanel.addView(progress, progressParams);

        root.addView(loadingPanel);

        diagnosticsPanel = new TextView(this);
        diagnosticsPanel.setTextColor(Color.WHITE);
        diagnosticsPanel.setTextSize(12);
        diagnosticsPanel.setPadding(dp(12), dp(8), dp(12), dp(8));
        diagnosticsPanel.setBackgroundColor(Color.argb(220, 12, 14, 20));
        diagnosticsPanel.setVisibility(View.GONE);
        FrameLayout.LayoutParams diagnosticsParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        root.addView(diagnosticsPanel, diagnosticsParams);
        setContentView(root);
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        WebView.setWebContentsDebuggingEnabled(true);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setTextZoom(100);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setDefaultTextEncodingName("UTF-8");
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        // Use a normal browser-style UA; some sites behave differently when they detect an embedded WebView.
        String userAgent = settings.getUserAgentString();
        if (userAgent != null) settings.setUserAgentString(userAgent.replace("; wv", ""));
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // Keep normal site navigation and embedded-player flows inside this app.
                String scheme = request.getUrl().getScheme();
                return !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)
                        || "about".equalsIgnoreCase(scheme));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (!initialSiteLoaded && !isGatewayUrl(url)) {
                    loadingError = false;
                    loadingSubtitle.setText("Opening your TV experience");
                    loadingProgress.setVisibility(View.VISIBLE);
                    loadingPanel.setVisibility(View.VISIBLE);
                    webView.setVisibility(View.VISIBLE);
                }
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                super.onPageCommitVisible(view, url);
                if (!isGatewayUrl(url)) finishInitialSiteLoad();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (gatewayLookupInProgress && isGatewayUrl(url)) {
                    extractCurrentDomainFromGateway();
                    return;
                }
                if (!isGatewayUrl(url)) {
                    finishInitialSiteLoad();
                    injectScrollbarStyling();
                    captureDomDiagnostics();
                    CookieManager.getInstance().flush();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (!request.isForMainFrame()) return;
                if (gatewayLookupInProgress) openFallbackDomain();
                else showLoadError("Web error " + error.getErrorCode() + ": " + error.getDescription());
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, android.webkit.WebResourceResponse response) {
                super.onReceivedHttpError(view, request, response);
                if (request.isForMainFrame() && response.getStatusCode() >= 400) {
                    showLoadError("HTTP " + response.getStatusCode() + " " + response.getReasonPhrase());
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                handler.cancel();
                showLoadError("Secure connection error");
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

            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                if (consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR
                        || consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.WARNING) {
                    lastConsoleError = consoleMessage.messageLevel() + ": "
                            + consoleMessage.message() + " (" + consoleMessage.sourceId()
                            + ":" + consoleMessage.lineNumber() + ")";
                    if (initialSiteLoaded) updateDiagnostics("JavaScript console message");
                }
                return super.onConsoleMessage(consoleMessage);
            }

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                lastPageProgress = newProgress;
                super.onProgressChanged(view, newProgress);
                if (newProgress == 100 && initialSiteLoaded) {
                    CookieManager.getInstance().flush();
                }
            }
        });
    }

    private void resolveDomainAndOpenTvMode() {
        gatewayLookupInProgress = true;
        loadingError = false;
        loadingSubtitle.setText("Checking the current BingeBang address");
        loadingProgress.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);
        loadingPanel.setVisibility(View.VISIBLE);
        webView.loadUrl(GATEWAY_URL);
    }

    private void finishInitialSiteLoad() {
        if (initialSiteLoaded) return;
        initialSiteLoaded = true;
        loadingError = false;
        loadingPanel.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        webView.requestFocus();
        webView.postDelayed(() -> {
            if (!finishing && initialSiteLoaded && diagnosticsPanel != null
                    && diagnosticsPanel.getVisibility() != View.VISIBLE) {
                updateDiagnostics("Page loaded; checking rendered content");
            }
        }, 3500L);
        if (clearGatewayHistoryAfterInitialLoad) {
            webView.clearHistory();
            clearGatewayHistoryAfterInitialLoad = false;
        }
    }

    private void captureDomDiagnostics() {
        if (webView == null) return;
        String js = "(function(){"
                + "function box(e){if(!e)return null;var r=e.getBoundingClientRect(),c=getComputedStyle(e);"
                + "return [e.tagName,e.id||'',(typeof e.className==='string'?e.className:''),e.getAttribute('style')||'',"
                + "Math.round(r.x),Math.round(r.y),Math.round(r.width),Math.round(r.height),"
                + "c.display,c.position,c.width,c.height,c.overflow,c.visibility,c.opacity]}"
                + "var tv=document.getElementById('tvm'),anc=[],n=tv;"
                + "while(n&&anc.length<4){anc.push(box(n));n=n.parentElement}"
                + "var kids=tv?Array.from(tv.children).slice(0,4).map(box):[];"
                + "var rules=[];function scan(rs,ctx){for(var i=0;i<rs.length;i++){var q=rs[i];"
                + "if(q.selectorText&&/(^html$|^body$|html\\.|body\\.|#tvm|tvm-body)/i.test(q.selectorText))rules.push([ctx,q.cssText.slice(0,180)]);"
                + "if(q.cssRules)try{scan(q.cssRules,q.conditionText||ctx)}catch(e){}}}"
                + "var sheets=Array.from(document.styleSheets).slice(0,10).map(function(x){"
                + "var name=x.href?x.href.split('/').pop():'inline';try{scan(x.cssRules,name);return [name,x.cssRules.length]}"
                + "catch(e){return [name,'blocked']}});"
                + "var links=Array.from(document.querySelectorAll('link[rel=stylesheet]')).slice(0,6)"
                + ".map(function(x){return [x.href.split('/').pop(),!!x.sheet]});"
                + "return JSON.stringify({url:location.href,ready:document.readyState,vp:[innerWidth,innerHeight],"
                + "screen:[screen.width,screen.height],dpr:devicePixelRatio,"
                + "mq:[matchMedia('(min-width:1024px)').matches,matchMedia('(min-width:1280px)').matches,"
                + "matchMedia('(min-width:1920px)').matches],html:box(document.documentElement),"
                + "body:box(document.body),tvm:box(tv),anc:anc,kids:kids,styleSheets:sheets.length,"
                + "links:links,rules:rules.slice(0,6),text:(tv?tv.innerText:'NO TV ROOT').slice(0,60)});})()";
        webView.evaluateJavascript(js, value -> {
            String details = value == null ? "DOM inspection returned no value" : value;
            try {
                Object parsed = new JSONTokener(details).nextValue();
                if (parsed instanceof String) details = (String) parsed;
            } catch (Exception ignored) { }
            updateDiagnostics("DOM/layout snapshot: " + details);
        });
    }

    private void updateDiagnostics(String event) {
        if (diagnosticsPanel == null) return;
        String url = webView == null ? "(WebView unavailable)" : String.valueOf(webView.getUrl());
        String title = webView == null ? "" : String.valueOf(webView.getTitle());
        String message = "SECOND SHOW LAYOUT DIAGNOSTICS\n" + event
                + "\nURL: " + url + "\nTitle: " + title
                + "\nProgress: " + lastPageProgress + "%  Layout override: " + (layoutOverrideEnabled ? "ON" : "OFF")
                + "\nHold OK/CENTER for 1s to toggle layout test"
                + "\nJS: " + lastConsoleError;
        if (message.length() > 1200) message = message.substring(0, 1200);
        diagnosticsPanel.setText(message);
        diagnosticsPanel.setVisibility(View.VISIBLE);
    }

    private void showLoadError(String detail) {
        if (initialSiteLoaded) return;
        loadingError = true;
        updateDiagnostics("Load failure: " + detail);
        loadingProgress.setVisibility(View.GONE);
        loadingSubtitle.setText("Unable to open BingeBang (" + detail + "). Press OK to retry.");
        loadingPanel.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);
    }

    private void extractCurrentDomainFromGateway() {
        String script = "(function(){"
                + "var as=Array.from(document.querySelectorAll('a[href]'));"
                + "var a=as.find(function(x){return /Main domain\\s*-\\s*in use now/i.test((x.innerText||x.textContent||'').trim());});"
                + "if(!a){a=as.find(function(x){return /Enter BingeBang/i.test((x.innerText||x.textContent||'').trim());});}"
                + "return a ? a.href : '';"
                + "})();";
        webView.evaluateJavascript(script, value -> {
            String candidate = null;
            try {
                Object parsed = new JSONTokener(value == null ? "null" : value).nextValue();
                if (parsed instanceof String) candidate = (String) parsed;
            } catch (Exception ignored) {
                // The gateway may have changed its markup; use the last known working domain.
            }
            String domain = validateGatewayDomain(candidate);
            if (domain != null) {
                saveDomain(domain);
                openTvMode(domain);
            } else {
                openFallbackDomain();
            }
        });
    }

    private String validateGatewayDomain(String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) return null;
        try {
            URI uri = URI.create(candidate.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme())) return null;
            String host = uri.getHost();
            if (host == null || host.equalsIgnoreCase("bingebang.club")
                    || host.equalsIgnoreCase("discord.gg")
                    || host.equalsIgnoreCase("bingeapi.com")) return null;
            return "https://" + host.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return null;
        }
    }

    private void openFallbackDomain() {
        gatewayLookupInProgress = false;
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(PREF_LAST_DOMAIN, FALLBACK_DOMAIN);
        String safe = validateGatewayDomain(saved);
        openTvMode(safe == null ? FALLBACK_DOMAIN : safe);
    }

    private void openTvMode(String domain) {
        gatewayLookupInProgress = false;
        clearGatewayHistoryAfterInitialLoad = !initialSiteLoaded;
        loadingError = false;
        loadingSubtitle.setText("Opening your TV experience");
        loadingProgress.setVisibility(View.VISIBLE);
        loadingPanel.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);
        String normalized = domain.endsWith("/") ? domain.substring(0, domain.length() - 1) : domain;
        // Remove the gateway entry only after the TV page is visibly loaded.
        webView.loadUrl(normalized + TV_PATH);
    }

    private void saveDomain(String domain) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(PREF_LAST_DOMAIN, domain)
                .apply();
    }

    private boolean isGatewayUrl(String url) {
        return url != null && Uri.parse(url).getHost() != null
                && "bingebang.club".equalsIgnoreCase(Uri.parse(url).getHost());
    }

    private void injectScrollbarStyling() {
        String script = "(function(){"
                + "if(!document.documentElement)return;"
                + "var id='second-show-scrollbar-style';"
                + "if(document.getElementById(id))return;"
                + "var s=document.createElement('style');s.id=id;"
                + "s.textContent='html,body,*::-webkit-scrollbar{width:0!important;height:0!important;display:none!important}html,body{scrollbar-width:none!important;-ms-overflow-style:none!important}';"
                + "document.documentElement.appendChild(s);"
                + "})();";
        webView.evaluateJavascript(script, null);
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
            try { callback.onCustomViewHidden(); } catch (Exception ignored) { }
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

    private void toggleLayoutOverrideForDiagnosis() {
        layoutOverrideEnabled = !layoutOverrideEnabled;
        String script;
        if (layoutOverrideEnabled) {
            script = "(function(){"
                    + "var h=document.documentElement,b=document.body,t=document.getElementById('tvm');"
                    + "function set(e,k,v){if(e)e.style.setProperty(k,v,'important');}"
                    + "var roots=[h,b];"
                    + "for(var i=0;i<roots.length;i++){var e=roots[i];if(!e)continue;"
                    + "set(e,'display','block');set(e,'visibility','visible');set(e,'opacity','1');"
                    + "set(e,'position','relative');set(e,'width','100%');set(e,'height','100%');"
                    + "set(e,'min-width','100%');set(e,'min-height','100%');"
                    + "set(e,'margin','0');set(e,'padding','0');}"
                    + "if(t){set(t,'display','block');set(t,'visibility','visible');set(t,'opacity','1');"
                    + "set(t,'position','fixed');set(t,'top','0');set(t,'left','0');set(t,'right','auto');"
                    + "set(t,'bottom','auto');set(t,'width','100vw');set(t,'height','100vh');"
                    + "set(t,'min-width','100vw');set(t,'min-height','100vh');set(t,'max-width','none');"
                    + "set(t,'max-height','none');set(t,'transform','none');set(t,'overflow','auto');}"
                    + "function info(e){if(!e)return null;var r=e.getBoundingClientRect(),c=getComputedStyle(e);"
                    + "return {tag:e.tagName,cls:e.className,display:c.display,visibility:c.visibility,"
                    + "width:Math.round(r.width),height:Math.round(r.height),inline:e.getAttribute('style')}}"
                    + "return JSON.stringify({html:info(h),body:info(b),tvm:info(t)});})()";
        } else {
            script = "(function(){"
                    + "var h=document.documentElement,b=document.body,t=document.getElementById('tvm');"
                    + "function reset(e){if(e)e.removeAttribute('style');}"
                    + "reset(h);reset(b);reset(t);"
                    + "return 'Original inline styles restored; reload page to fully reset site state';})()";
        }
        webView.evaluateJavascript(script, value -> {
            updateDiagnostics("Layout test " + (layoutOverrideEnabled ? "ON" : "OFF")
                    + " — JavaScript result: " + String.valueOf(value));
            webView.postDelayed(this::captureDomDiagnostics, 900L);
        });
        Toast.makeText(this, layoutOverrideEnabled
                ? "Layout test ON — check whether the catalogue appears"
                : "Layout test OFF — original inline styles restored", Toast.LENGTH_LONG).show();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // While diagnostics are visible, hold OK/CENTER for one second to toggle the #tvm layout test.
        if (diagnosticsPanel != null && diagnosticsPanel.getVisibility() == View.VISIBLE
                && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) centerDownAt = SystemClock.uptimeMillis();
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                long held = centerDownAt == 0L ? 0L : SystemClock.uptimeMillis() - centerDownAt;
                centerDownAt = 0L;
                if (held >= 1000L) toggleLayoutOverrideForDiagnosis();
                else Toast.makeText(this, "Hold OK for 1 second to toggle layout test", Toast.LENGTH_SHORT).show();
                return true;
            }
        }
        if (loadingError && event.getAction() == KeyEvent.ACTION_UP
                && (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_CENTER
                || event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
            resolveDomainAndOpenTvMode();
            return true;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) backDownAt = SystemClock.uptimeMillis();
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                long held = backDownAt == 0L ? 0L : SystemClock.uptimeMillis() - backDownAt;
                backDownAt = 0L;
                if (held >= LONG_BACK_MS) exitApp();
                else handleShortBack();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void handleShortBack() {
        if (customVideoView != null) {
            leaveFullscreenVideo(true);
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            Toast.makeText(this, "Hold BACK to exit Second Show", Toast.LENGTH_SHORT).show();
        }
    }

    private void exitApp() {
        finishing = true;
        if (customVideoView != null) leaveFullscreenVideo(true);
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
        // Back handling is implemented in dispatchKeyEvent to distinguish a long press.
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
