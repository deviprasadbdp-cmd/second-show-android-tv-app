package com.secondshow.tv;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONTokener;

import java.net.URI;
import java.util.Locale;

/**
 * Second Show: Android TV shell for BingeBang's own TV interface.
 * The website and its player remain responsible for catalogue and stream delivery.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "second_show_settings";
    private static final String PREF_LAST_DOMAIN = "last_working_domain";
    private static final String PREF_PREFER_1080P = "prefer_1080p_when_available";
    private static final boolean DEFAULT_PREFER_1080P = true;
    private static final String GATEWAY_URL = "https://bingebang.club/";
    private static final String FALLBACK_DOMAIN = "https://bingebang.sx";
    private static final long LONG_BACK_MS = 750L;

    private FrameLayout root;
    private WebView webView;
    private LinearLayout loadingPanel;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private boolean gatewayLookupInProgress = false;
    private boolean initialSiteLoaded = false;
    private boolean finishing = false;
    private long backDownAt = 0L;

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
        subtitle.setTextColor(Color.rgb(190, 192, 202));
        subtitle.setTextSize(16);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(12);
        loadingPanel.addView(subtitle, subtitleParams);

        ProgressBar progress = new ProgressBar(this);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        progressParams.topMargin = dp(24);
        loadingPanel.addView(progress, progressParams);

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
        settings.setLoadWithOverviewMode(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        // The wrapper does not proxy, transcode, resize, or re-encode BingeBang's media.
        // Keep Chromium's normal hardware-accelerated WebView media pipeline intact.
        String userAgent = settings.getUserAgentString();
        if (userAgent != null && !userAgent.contains("AndroidTV Leanback")) {
            settings.setUserAgentString(userAgent + " SecondShow/1.1.3 AndroidTV Leanback");
        }
        settings.setTextZoom(100);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setDefaultTextEncodingName("UTF-8");
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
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
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (gatewayLookupInProgress && isGatewayUrl(url)) {
                    extractCurrentDomainFromGateway();
                    return;
                }
                if (!isGatewayUrl(url)) {
                    injectScrollbarStyling();
                    injectPlayerCompatibility();
                    initialSiteLoaded = true;
                    loadingPanel.setVisibility(View.GONE);
                    webView.setVisibility(View.VISIBLE);
                    webView.requestFocus();
                    CookieManager.getInstance().flush();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame() && gatewayLookupInProgress) {
                    openFallbackDomain();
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

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                super.onProgressChanged(view, newProgress);
                if (newProgress == 100 && initialSiteLoaded) {
                    CookieManager.getInstance().flush();
                    injectPlayerCompatibility();
                }
            }
        });
    }

    private void resolveDomainAndOpenTvMode() {
        gatewayLookupInProgress = true;
        webView.setVisibility(View.INVISIBLE);
        loadingPanel.setVisibility(View.VISIBLE);
        webView.loadUrl(GATEWAY_URL);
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
                openSiteHome(domain);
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
        openSiteHome(safe == null ? FALLBACK_DOMAIN : safe);
    }

    private void openSiteHome(String domain) {
        gatewayLookupInProgress = false;
        String normalized = domain.endsWith("/") ? domain : domain + "/";
        // Let BingeBang detect the TV and present its own TV-mode choice.
        webView.clearHistory();
        webView.loadUrl(normalized);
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

    /**
     * Adds a conservative helper for same-origin HTML5 players. Cross-origin player
     * frames remain under BingeBang's control and are deliberately not bypassed.
     */
    private void injectPlayerCompatibility() {
        if (webView == null) return;
        webView.evaluateJavascript(buildPlayerHelperScript(), null);
    }

    private String buildPlayerHelperScript() {
        String script = """
                (function(){
                  var initialPreference = __PREFER_1080P__;
                  if (window.SecondShowPlayer && window.SecondShowPlayer.installed) {
                    window.SecondShowPlayer.setPrefer1080p(initialPreference);
                    return;
                  }
                  var prefer1080p = initialPreference;
                  function docs(){
                    var result=[], seen=[];
                    function visit(w){
                      try {
                        var d=w.document;
                        if(!d || seen.indexOf(d)!==-1) return;
                        seen.push(d); result.push(d);
                        Array.prototype.forEach.call(d.querySelectorAll('iframe,frame'),function(f){
                          try { if(f.contentWindow) visit(f.contentWindow); } catch(e) {}
                        });
                      } catch(e) {}
                    }
                    visit(window);
                    return result;
                  }
                  function visible(el){
                    try {
                      var s=el.ownerDocument.defaultView.getComputedStyle(el);
                      return !!(el.getClientRects().length && s.display!=='none' &&
                        s.visibility!=='hidden' && Number(s.opacity)!==0);
                    } catch(e){ return false; }
                  }
                  function label(el){
                    return [el.getAttribute('aria-label'),el.getAttribute('title'),
                      el.getAttribute('data-title'),el.innerText,el.textContent]
                      .filter(Boolean).join(' ').replace(/\\s+/g,' ').trim();
                  }
                  function clickable(el){
                    if(!el) return null;
                    try {
                      return el.closest('button,[role="button"],[role="menuitem"],[role="option"],a,[tabindex]') || el;
                    } catch(e){ return el; }
                  }
                  function contexts(){
                    var out=[];
                    docs().forEach(function(d){
                      Array.prototype.forEach.call(d.querySelectorAll('video'),function(v){
                        var area=v, candidate=null;
                        for(var i=0;i<9 && area.parentElement;i++){
                          area=area.parentElement;
                          var hint=(area.id||'')+' '+(typeof area.className==='string'?area.className:'');
                          if(/player|video|media|jw|vjs|plyr/i.test(hint)) { candidate=area; break; }
                        }
                        out.push({doc:d,video:v,area:candidate||area});
                      });
                    });
                    return out;
                  }
                  function nodes(area){
                    try {
                      return Array.prototype.slice.call(area.querySelectorAll(
                        'button,[role="button"],[role="menuitem"],[role="option"],a,[tabindex],select,option,li'));
                    } catch(e){ return []; }
                  }
                  function findOption(area, pattern){
                    var items=nodes(area);
                    for(var i=0;i<items.length;i++){
                      if(visible(items[i]) && pattern.test(label(items[i]))) return clickable(items[i]);
                    }
                    return null;
                  }
                  function findControl(area, pattern){
                    var items=nodes(area);
                    for(var i=0;i<items.length;i++){
                      var el=items[i], text=label(el);
                      if(visible(el) && pattern.test(text) &&
                        (el.matches('button,[role="button"],[tabindex],a') || el.getAttribute('aria-label') || el.title))
                        return clickable(el);
                    }
                    return null;
                  }
                  function click(el){
                    try { if(el){el.click(); return true;} } catch(e) {}
                    return false;
                  }
                  function select1080(ctx,retry){
                    retry=retry||0;
                    var option=findOption(ctx.area,/(^|\\D)1080p(\\D|$)|1920\\s*[x×]\\s*1080/i);
                    if(option) return click(option);
                    var q=findControl(ctx.area,/quality/i);
                    if(q && retry<2){
                      click(q);
                      setTimeout(function(){select1080(ctx,retry+1);},350);
                      return true;
                    }
                    if(retry===0){
                      var settings=findControl(ctx.area,/settings|player options/i);
                      if(settings){
                        click(settings);
                        setTimeout(function(){
                          var quality=findControl(ctx.area,/quality/i);
                          if(quality){
                            click(quality);
                            setTimeout(function(){select1080(ctx,1);},350);
                          }
                        },350);
                        return true;
                      }
                    }
                    return false;
                  }
                  function watch(){
                    contexts().forEach(function(ctx){
                      var v=ctx.video;
                      if(!v.__secondShowBound){
                        v.__secondShowBound=true;
                        ['loadedmetadata','playing','play'].forEach(function(name){
                          v.addEventListener(name,function(){
                            if(prefer1080p) {
                              var src=v.currentSrc||v.src||'';
                              if(src && v.__secondShowTried!==src){
                                v.__secondShowTried=src;
                                select1080(ctx);
                              }
                            }
                          },{passive:true});
                        });
                      }
                      var src=v.currentSrc||v.src||'';
                      if(prefer1080p && src && v.readyState>0 && v.__secondShowTried!==src){
                        v.__secondShowTried=src;
                        select1080(ctx);
                      }
                    });
                  }
                  window.SecondShowPlayer = {
                    installed:true,
                    setPrefer1080p:function(enabled){
                      prefer1080p=!!enabled;
                      if(prefer1080p) watch();
                      return prefer1080p;
                    },
                    openQuality:function(){
                      var list=contexts();
                      for(var i=0;i<list.length;i++){
                        var q=findControl(list[i].area,/quality/i);
                        if(q){click(q);return 'opened-quality';}
                        var s=findControl(list[i].area,/settings|player options/i);
                        if(s){
                          click(s);
                          setTimeout(function(){
                            var later=contexts();
                            for(var j=0;j<later.length;j++){
                              var q2=findControl(later[j].area,/quality/i);
                              if(q2){click(q2);break;}
                            }
                          },350);
                          return 'opened-settings';
                        }
                      }
                      return 'unavailable';
                    },
                    dispatchMedia:function(action){
                      var list=contexts();
                      if(!list.length) return false;
                      var v=list[0].video;
                      try {
                        if(action==='toggle'){ if(v.paused) v.play(); else v.pause(); }
                        else if(action==='play') v.play();
                        else if(action==='pause') v.pause();
                        else if(action==='forward') v.currentTime=Math.min(v.duration||Infinity,v.currentTime+10);
                        else if(action==='rewind') v.currentTime=Math.max(0,v.currentTime-10);
                        else return false;
                        return true;
                      } catch(e){ return false; }
                    }
                  };
                  watch();
                  window.setInterval(watch,1500);
                })();
                """;
        return script.replace("__PREFER_1080P__", isPrefer1080pEnabled() ? "true" : "false");
    }

    private boolean isPrefer1080pEnabled() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(PREF_PREFER_1080P, DEFAULT_PREFER_1080P);
    }

    private void showPlaybackSettings() {
        CheckBox prefer1080p = new CheckBox(this);
        prefer1080p.setText("Prefer 1080p when available");
        prefer1080p.setTextColor(Color.WHITE);
        prefer1080p.setTextSize(18);
        prefer1080p.setFocusable(true);
        prefer1080p.setChecked(isPrefer1080pEnabled());

        TextView note = new TextView(this);
        note.setText("When BingeBang exposes its quality menu to the page, Second Show will try to choose the original 1080p stream. Otherwise, use BingeBang's own player controls.");
        note.setTextColor(Color.LTGRAY);
        note.setTextSize(14);
        note.setPadding(0, dp(12), 0, 0);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(12), dp(24), dp(8));
        content.addView(prefer1080p);
        content.addView(note);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Playback settings")
                .setView(content)
                .setNeutralButton("Open player quality controls", (d, which) -> openPlayerQualityControls())
                .setPositiveButton("Done", (d, which) -> { })
                .create();

        prefer1080p.setOnCheckedChangeListener((button, checked) -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putBoolean(PREF_PREFER_1080P, checked)
                    .apply();
            if (webView != null) {
                webView.evaluateJavascript(
                        "window.SecondShowPlayer && window.SecondShowPlayer.setPrefer1080p(" + checked + ");",
                        null);
            }
        });
        dialog.setOnShowListener(ignored -> prefer1080p.requestFocus());
        dialog.show();
    }

    private void openPlayerQualityControls() {
        if (webView == null) return;
        webView.evaluateJavascript(
                "window.SecondShowPlayer ? window.SecondShowPlayer.openQuality() : 'unavailable'",
                value -> {
                    if (value != null && value.contains("opened")) {
                        Toast.makeText(this, "BingeBang player settings opened. Choose a quality using the remote.", Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(this, "The embedded player does not expose its quality menu to Second Show. Use the player’s on-screen settings if available.", Toast.LENGTH_LONG).show();
                    }
                });
    }

    private boolean handleMediaKey(KeyEvent event) {
        int key = event.getKeyCode();
        String action = null;
        if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) action = "toggle";
        else if (key == KeyEvent.KEYCODE_MEDIA_PLAY) action = "play";
        else if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) action = "pause";
        else if (key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) action = "forward";
        else if (key == KeyEvent.KEYCODE_MEDIA_REWIND) action = "rewind";
        else return false;

        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && webView != null) {
            webView.evaluateJavascript(
                    "window.SecondShowPlayer && window.SecondShowPlayer.dispatchMedia('" + action + "');",
                    null);
        }
        return true;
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

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK) {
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
        if (key == KeyEvent.KEYCODE_MENU || key == KeyEvent.KEYCODE_SETTINGS) {
            if (event.getAction() == KeyEvent.ACTION_UP) showPlaybackSettings();
            return true;
        }
        if (handleMediaKey(event)) return true;
        // D-pad and OK remain directed to BingeBang's page/player. The native
        // fullscreen custom view retains focus while its player is displayed.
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
