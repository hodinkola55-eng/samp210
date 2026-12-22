package com.samp.mobile.game.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

public class LoadingScreen {

    private final Activity activity;
    private final FrameLayout rootLayout;
    private WebView webView;
    private boolean destroyed = false;
    private int pendingProgress = 8;
    private String pendingText = "Инициализация клиента";
    private boolean pageLoaded = false;

    @SuppressLint("SetJavaScriptEnabled")
    public LoadingScreen(Activity activity) {
        this.activity = activity;
        this.rootLayout = new FrameLayout(activity);
        this.rootLayout.setBackgroundColor(Color.BLACK);
        this.rootLayout.setClickable(true);
        this.rootLayout.setFocusable(true);

        try {
            webView = new WebView(activity);
            webView.setBackgroundColor(Color.BLACK);
            webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            webView.setVerticalScrollBarEnabled(false);
            webView.setHorizontalScrollBarEnabled(false);
            webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    pageLoaded = true;
                    pushStateToWeb();
                }
            });

            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(false);
            settings.setAllowFileAccess(true);
            settings.setAllowContentAccess(false);
            settings.setUseWideViewPort(true);
            settings.setLoadWithOverviewMode(true);
            settings.setDisplayZoomControls(false);
            settings.setBuiltInZoomControls(false);
            settings.setSupportZoom(false);
            settings.setMediaPlaybackRequiresUserGesture(true);
            settings.setCacheMode(WebSettings.LOAD_NO_CACHE);

            webView.loadUrl("file:///android_asset/loading/index.html");
            rootLayout.addView(webView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable t) {
            webView = null;
            TextView fallback = new TextView(activity);
            fallback.setText("GREEN CITY RP\nЗагрузка...");
            fallback.setTextColor(Color.WHITE);
            fallback.setTextSize(20f);
            fallback.setGravity(Gravity.CENTER);
            rootLayout.addView(fallback, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }

        activity.addContentView(rootLayout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void pushStateToWeb() {
        if (destroyed || webView == null || !pageLoaded) return;
        String escaped = pendingText == null ? "" : pendingText.replace("\\", "\\\\").replace("'", "\\'");
        try {
            webView.evaluateJavascript("if (window.setProgress) window.setProgress(" + pendingProgress + ", '" + escaped + "');", null);
        } catch (Throwable ignored) {
        }
    }

    public void show() {
        if (destroyed) return;
        pendingProgress = 8;
        pendingText = "Инициализация клиента";
        rootLayout.animate().cancel();
        rootLayout.setAlpha(1f);
        rootLayout.setVisibility(View.VISIBLE);
        rootLayout.bringToFront();
        if (webView != null) {
            try {
                webView.onResume();
                if (pageLoaded) {
                    webView.evaluateJavascript("if (window.restartLoading) window.restartLoading();", null);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public void update(int percent, String text) {
        if (destroyed) return;
        int clamped = Math.max(0, Math.min(100, percent));
        if (clamped > pendingProgress) {
            pendingProgress = clamped;
        }
        if (text != null && !text.isEmpty()) {
            pendingText = text;
        }
        pushStateToWeb();
    }

    public void setProgress(int percent) {
        update(percent, null);
    }

    public void setLoadingText(String text) {
        update(pendingProgress, text);
    }

    public void hide() {
        if (destroyed || rootLayout.getVisibility() == View.GONE) return;
        update(100, "Готово");
        rootLayout.animate().cancel();
        rootLayout.animate()
                .alpha(0f)
                .setStartDelay(120)
                .setDuration(300)
                .withEndAction(() -> {
                    if (destroyed) return;
                    rootLayout.setVisibility(View.GONE);
                    if (webView != null) {
                        try {
                            webView.onPause();
                        } catch (Throwable ignored) {
                        }
                    }
                })
                .start();
    }

    public void destroy() {
        if (destroyed) return;
        destroyed = true;
        try {
            rootLayout.animate().cancel();
            if (webView != null) {
                ViewGroup parent = (ViewGroup) webView.getParent();
                if (parent != null) parent.removeView(webView);
                webView.stopLoading();
                webView.loadUrl("about:blank");
                webView.destroy();
                webView = null;
            }
            ViewGroup rootParent = (ViewGroup) rootLayout.getParent();
            if (rootParent != null) rootParent.removeView(rootLayout);
        } catch (Throwable ignored) {
        }
    }
}
