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
            webView.setWebViewClient(new WebViewClient());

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

    public void show() {
        if (destroyed) return;
        rootLayout.animate().cancel();
        rootLayout.setAlpha(1f);
        rootLayout.setVisibility(View.VISIBLE);
        rootLayout.bringToFront();
        if (webView != null) {
            try {
                webView.onResume();
                webView.evaluateJavascript("if (window.restartLoading) window.restartLoading();", null);
            } catch (Throwable ignored) {
            }
        }
    }

    public void setProgress(int percent) {
        if (destroyed || webView == null) return;
        int clamped = Math.max(0, Math.min(100, percent));
        try {
            webView.evaluateJavascript("if (window.setProgress) window.setProgress(" + clamped + ");", null);
        } catch (Throwable ignored) {
        }
    }

    public void setLoadingText(String text) {
        if (destroyed || webView == null || text == null) return;
        String escaped = text.replace("\\", "\\\\").replace("'", "\\'");
        try {
            webView.evaluateJavascript("if (window.setLoadingText) window.setLoadingText('" + escaped + "', true);", null);
        } catch (Throwable ignored) {
        }
    }

    public void hide() {
        if (destroyed || rootLayout.getVisibility() == View.GONE) return;
        rootLayout.animate().cancel();
        rootLayout.animate()
                .alpha(0f)
                .setDuration(320)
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
