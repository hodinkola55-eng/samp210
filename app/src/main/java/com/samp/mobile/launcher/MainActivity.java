package com.samp.mobile.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.Response;
import com.android.volley.toolbox.HttpHeaderParser;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import com.samp.mobile.R;
import com.samp.mobile.game.SAMP;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.data.FavoriteServerData;
import com.samp.mobile.launcher.data.FavoritesInfo;
import com.samp.mobile.launcher.data.StoryItem;
import com.samp.mobile.launcher.fragments.HomeFragment;
import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.FullscreenHelper;
import com.samp.mobile.launcher.util.PlayerStatsProvider;
import com.samp.mobile.launcher.util.SAMPServerInfo;
import com.samp.mobile.launcher.util.SampQueryAPI;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.UpdateChecker;
import com.samp.mobile.launcher.util.Util;

import org.ini4j.Wini;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    public static ArrayList<SAMPServerInfo> mServersList = new ArrayList<>();
    public static ArrayList<SAMPServerInfo> mFavoriteServersList = new ArrayList<>();

    private final ArrayList<StoryItem> mStoriesList = new ArrayList<>();
    private final Map<String, String> mServerBadges = new HashMap<>();
    private final ExecutorService mExecutor = Executors.newCachedThreadPool();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private RequestQueue mRequestQueue;

    private WebView mWebView;
    private boolean mPageLoaded = false;
    private JSONObject mLatestStats = null;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main_lobby);
        FullscreenHelper.apply(this);

        Config.currentContext = this;
        ConfigValidator.validateConfigFiles(this);

        // Clean leftover update APK
        File oldApk = new File(getExternalFilesDir(null), "download/update.apk");
        if (oldApk.exists()) {
            //noinspection ResultOfMethodCallIgnored
            oldApk.delete();
        }

        mRequestQueue = Volley.newRequestQueue(getApplicationContext());

        // Seed default server & fallback stories so UI is never blank offline
        mServersList = new ArrayList<>();
        SAMPServerInfo def = Config.createDefaultServer();
        mServersList.add(def);
        mServerBadges.put(def.getAddress() + ":" + def.getPort(), "X2");
        if (Config.sSelectedServer == null) {
            Config.sSelectedServer = Config.getSelectedServer(this);
        }

        mFavoriteServersList = new ArrayList<>();
        seedFallbackStories();
        loadFavoritesSync();

        initLobbyWebView();

        getServersInfo();
        getStoriesInfo();
        pingAllOfficialServers();
        pingAllFavoriteServers();

        // Quietly fetch remote config if Splash skipped it (e.g., offline -> online)
        if (!Config.sConfigLoaded && Util.isNetworkConnected(this)) {
            UpdateChecker.fetchRemoteConfig(this, ok -> mMainHandler.post(() -> {
                pushFullStateToWeb();
                fetchPlayerStats(Config.loadNickname(this));
            }));
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void initLobbyWebView() {
        FrameLayout root = findViewById(R.id.lobby_root);
        try {
            mWebView = findViewById(R.id.lobby_webview);
            mWebView.setBackgroundColor(Color.parseColor("#0B1017"));
            mWebView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            mWebView.setVerticalScrollBarEnabled(false);
            mWebView.setHorizontalScrollBarEnabled(false);
            mWebView.setOverScrollMode(View.OVER_SCROLL_NEVER);

            WebSettings settings = mWebView.getSettings();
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
            settings.setCacheMode(WebSettings.LOAD_DEFAULT);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

            mWebView.addJavascriptInterface(new LobbyJsBridge(), "AndroidBridge");
            mWebView.setWebChromeClient(new WebChromeClient());
            mWebView.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(WebView view, String url) {
                    mPageLoaded = true;
                    pushFullStateToWeb();
                    fetchPlayerStats(Config.loadNickname(MainActivity.this));
                }

                @Override
                public boolean shouldOverrideUrlLoading(WebView view, String url) {
                    if (url != null && (url.startsWith("https://") || url.startsWith("http://"))) {
                        openExternalUrl(url);
                        return true;
                    }
                    return false;
                }
            });

            mWebView.loadUrl("file:///android_asset/lobby/index.html");
        } catch (Throwable t) {
            logThrowable("initLobbyWebView", t);
            mWebView = null;
            if (root != null) {
                TextView fallback = new TextView(this);
                fallback.setText("GREEN CITY RP\nНе удалось загрузить WebView.\nОбновите Android System WebView.");
                fallback.setTextColor(Color.WHITE);
                fallback.setTextSize(16f);
                fallback.setGravity(Gravity.CENTER);
                root.addView(fallback, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
    }

    private void logThrowable(String tag, Throwable t) {
        try {
            File f = new File(getExternalFilesDir(null), "launcher_crash.log");
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            try (FileWriter fw = new FileWriter(f, true)) {
                fw.write("=== " + tag + " ===\n" + sw + "\n");
            }
        } catch (Throwable ignored) {}
    }

    private void evalJs(String js) {
        if (!mPageLoaded || mWebView == null || isFinishing() || isDestroyed()) return;
        mMainHandler.post(() -> {
            if (!mPageLoaded || mWebView == null || isFinishing() || isDestroyed()) return;
            try {
                mWebView.evaluateJavascript(js, null);
            } catch (Throwable ignored) {}
        });
    }

    private void showWebToast(String msg, String type) {
        evalJs("if (window.GCLobby) window.GCLobby.showToast("
                + JSONObject.quote(msg == null ? "" : msg) + ", "
                + JSONObject.quote(type == null ? "ok" : type) + ");");
    }

    private void pushFullStateToWeb() {
        try {
            JSONObject payload = new JSONObject();
            String nick = Config.loadNickname(this);
            payload.put("nickname", nick);
            payload.put("uid", Config.getOrCreateUid(this));
            payload.put("version", "v" + Config.getCurrentVersionName(this));
            payload.put("hasCache", Config.hasGameCache(this));
            payload.put("cacheSizeMb", Config.sCacheSizeMb);
            payload.put("telegramUrl", Config.getTelegramUrl());

            SAMPServerInfo sel = Config.getSelectedServer(this);
            payload.put("selectedKey", sel.getAddress() + ":" + sel.getPort());
            payload.put("servers", buildServersJson(mServersList, false));
            payload.put("favorites", buildServersJson(mFavoriteServersList, true));
            payload.put("stories", buildStoriesJson());
            payload.put("settings", readSettingsJson());
            if (mLatestStats != null) {
                payload.put("stats", mLatestStats);
            } else {
                JSONObject local = PlayerStatsProvider.loadLocal(this, nick);
                payload.put("stats", local != null ? local : PlayerStatsProvider.disconnected("Не подключена"));
            }

            evalJs("if (window.GCLobby) window.GCLobby.applyState(" + payload.toString() + ");");
        } catch (Exception e) {
            Log.w(Config.TAG, "Failed building lobby state JSON", e);
        }
    }

    private void pushServersToWeb() {
        try {
            JSONArray off = buildServersJson(mServersList, false);
            JSONArray fav = buildServersJson(mFavoriteServersList, true);
            evalJs("if (window.GCLobby) window.GCLobby.setServers(" + off + ", " + fav + ");");
        } catch (Exception ignored) {}
    }

    private void pushStoriesToWeb() {
        try {
            evalJs("if (window.GCLobby) window.GCLobby.setStories(" + buildStoriesJson() + ");");
        } catch (Exception ignored) {}
    }

    private JSONArray buildServersJson(ArrayList<SAMPServerInfo> list, boolean favorite) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < list.size(); i++) {
            SAMPServerInfo s = list.get(i);
            if (s == null) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", s.getId() > 0 ? s.getId() : (i + 1));
                o.put("name", TextUtils.isEmpty(s.getServerName()) ? (s.getAddress() + ":" + s.getPort()) : s.getServerName());
                o.put("ip", s.getAddress());
                o.put("port", s.getPort());
                o.put("online", Math.max(0, s.getCurrentPlayerCount()));
                o.put("maxOnline", Math.max(1, s.getMaxPlayerCount() > 0 ? s.getMaxPlayerCount() : 1000));
                o.put("ping", Math.max(0, s.getPing()));
                o.put("badge", favorite ? "" : getServerBadge(s));
                o.put("queried", s.getQueried());
                o.put("favorite", favorite);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr;
    }

    private JSONArray buildStoriesJson() {
        JSONArray arr = new JSONArray();
        for (StoryItem st : mStoriesList) {
            if (st == null) continue;
            try {
                JSONObject o = new JSONObject();
                o.put("id", st.id);
                o.put("badge", st.badge);
                o.put("title", st.title);
                o.put("subtitle", st.subtitle);
                o.put("image", st.image);
                o.put("actionUrl", st.actionUrl);
                o.put("actionLabel", st.actionLabel);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr;
    }

    private JSONObject readSettingsJson() {
        JSONObject o = new JSONObject();
        int preset = 2;
        int atmo = 2;
        int drawDist = 85;
        int fpsLimit = 60;
        int chatLines = 9;
        boolean androidKb = true;
        boolean autoAim = false;
        boolean fpsCounter = false;

        try {
            File file = new File(getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                preset = parseIniInt(wini.get("graphics", "preset"), 2);
                atmo = parseIniInt(wini.get("graphics", "atmosphere"), 2);
                drawDist = parseIniInt(wini.get("graphics", "draw_distance"), 85);
                fpsLimit = parseIniInt(wini.get("gui", "FPSLimit"), 60);
                chatLines = parseIniInt(wini.get("gui", "ChatMaxMessages"), 9);
                androidKb = parseIniBool(wini.get("gui", "androidkeyboard"), true);
                autoAim = parseIniBool(wini.get("client", "autoaim"), false);
                fpsCounter = parseIniBool(wini.get("gui", "fps"), false);
            }
        } catch (Exception ignored) {}

        try {
            o.put("preset", preset);
            o.put("atmosphere", atmo);
            o.put("drawDistance", Math.max(30, Math.min(100, drawDist)));
            o.put("fpsLimit", fpsLimit);
            o.put("chatLines", chatLines);
            o.put("androidKeyboard", androidKb);
            o.put("autoAim", autoAim);
            o.put("fpsCounter", fpsCounter);
        } catch (Exception ignored) {}
        return o;
    }

    private void writeIni(String section, String key, String value) {
        try {
            ConfigValidator.validateConfigFiles(this);
            File file = new File(getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                wini.put(section, key, value);
                wini.store();
            }
        } catch (IOException ignored) {}
    }

    private void applyGfxPreset(int preset) {
        int res = 90, dd = 85, sh = 2, cr = 2, fx = 2, bri = 62, atmo = 2, boost = 55;
        if (preset == 0) { res = 60; dd = 45; sh = 0; cr = 0; fx = 0; bri = 60; atmo = 0; boost = 35; }
        else if (preset == 1) { res = 80; dd = 65; sh = 1; cr = 1; fx = 1; bri = 60; atmo = 2; boost = 45; }
        else if (preset == 3) { res = 100; dd = 100; sh = 2; cr = 3; fx = 3; bri = 64; atmo = 1; boost = 75; }
        try {
            ConfigValidator.validateConfigFiles(this);
            File file = new File(getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                wini.put("graphics", "preset", preset);
                wini.put("graphics", "resolution", res);
                wini.put("graphics", "draw_distance", dd);
                wini.put("graphics", "shadows", sh);
                wini.put("graphics", "car_reflections", cr);
                wini.put("graphics", "fx_quality", fx);
                wini.put("graphics", "brightness", bri);
                wini.put("graphics", "atmosphere", atmo);
                wini.put("graphics", "color_boost", boost);
                wini.store();
            }
        } catch (IOException ignored) {}
    }

    private void fetchPlayerStats(String nick) {
        SAMPServerInfo srv = Config.getSelectedServer(this);
        PlayerStatsProvider.loadAndFetch(
                getApplicationContext(),
                mRequestQueue,
                nick,
                Config.getOrCreateUid(this),
                srv != null ? srv.getAddress() : Config.DEFAULT_HOST,
                srv != null ? srv.getPort() : Config.DEFAULT_PORT,
                statsPayload -> mMainHandler.post(() -> {
                    mLatestStats = statsPayload;
                    evalJs("if (window.GCLobby) window.GCLobby.setPlayerStats(" + statsPayload.toString() + ");");
                })
        );
    }

    private void openExternalUrl(String url) {
        if (TextUtils.isEmpty(url)) return;
        String trimmed = url.trim();
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)));
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show();
        }
    }

    private void copyToClipboard(String text) {
        if (TextUtils.isEmpty(text)) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("GREEN CITY RP", text));
            }
        } catch (Throwable ignored) {}
    }

    private class LobbyJsBridge {
        @JavascriptInterface
        public void onLobbyReady() {
            mMainHandler.post(() -> {
                pushFullStateToWeb();
                fetchPlayerStats(Config.loadNickname(MainActivity.this));
            });
        }

        @JavascriptInterface
        public void saveNickname(String nick) {
            mMainHandler.post(() -> Config.saveNickname(MainActivity.this, nick));
        }

        @JavascriptInterface
        public void selectServer(String ip, int port, String name) {
            mMainHandler.post(() -> {
                SAMPServerInfo target = findServerByAddress(ip, port);
                if (target == null) {
                    target = new SAMPServerInfo(0, 0, TextUtils.isEmpty(name) ? (ip + ":" + port) : name,
                            ip, port, 0, 1000, 0, 1, 0, Config.DEFAULT_LANGUAGE);
                }
                Config.sSelectedServer = target;
                Config.saveServer(MainActivity.this, target.getAddress(), target.getPort());
                pingServerAsync(target, !target.getFavorite());
                fetchPlayerStats(Config.loadNickname(MainActivity.this));
            });
        }

        @JavascriptInterface
        public void addFavoriteServer(String ip, int port) {
            mMainHandler.post(() -> {
                if (TextUtils.isEmpty(ip) || port < 1 || port > 65535) {
                    showWebToast("Некорректный IP:PORT", "error");
                    return;
                }
                int nextId = mFavoriteServersList.size() + 1;
                boolean added = FavoritesInfo.AddServer(MainActivity.this, nextId, nextId, ip.trim(), port);
                if (added) {
                    FavoritesInfo.Save(MainActivity.this);
                    getFavoriteServersInfo();
                    showWebToast("Сервер добавлен в избранное", "ok");
                } else {
                    showWebToast("Этот сервер уже в избранном", "warn");
                }
            });
        }

        @JavascriptInterface
        public void removeFavoriteServer(String ip, int port) {
            mMainHandler.post(() -> {
                if (FavoritesInfo.RemoveServer(MainActivity.this, ip, port)) {
                    FavoritesInfo.Save(MainActivity.this);
                    getFavoriteServersInfo();
                    showWebToast("Удалено из избранного", "ok");
                }
            });
        }

        @JavascriptInterface
        public void refreshServers() {
            mMainHandler.post(() -> {
                getServersInfo();
                getFavoriteServersInfo();
            });
        }

        @JavascriptInterface
        public void play(String nick, String ip, int port) {
            mMainHandler.post(() -> {
                Config.saveNickname(MainActivity.this, nick);
                SAMPServerInfo target = findServerByAddress(ip, port);
                if (target == null && !TextUtils.isEmpty(ip) && port > 0) {
                    target = new SAMPServerInfo(0, 0, ip + ":" + port, ip, port, 0, 1000, 0, 1, 0, Config.DEFAULT_LANGUAGE);
                }
                hideKeyboard(MainActivity.this);
                launchGame(MainActivity.this, target);
            });
        }

        @JavascriptInterface
        public void applyGraphicsPreset(int preset) {
            mMainHandler.post(() -> applyGfxPreset(preset));
        }

        @JavascriptInterface
        public void setSettingInt(String key, int value) {
            mMainHandler.post(() -> {
                SharedPreferenceCore sp = new SharedPreferenceCore();
                if ("atmosphere".equals(key)) {
                    writeIni("graphics", "atmosphere", String.valueOf(value));
                } else if ("draw_distance".equals(key)) {
                    writeIni("graphics", "draw_distance", String.valueOf(Math.max(30, Math.min(100, value))));
                } else if ("fps_limit".equals(key)) {
                    sp.setInt(getApplicationContext(), "FPS_LIMIT", value);
                    writeIni("gui", "FPSLimit", String.valueOf(value));
                } else if ("chat_lines".equals(key)) {
                    sp.setInt(getApplicationContext(), "MESSAGE_COUNT", value);
                    writeIni("gui", "ChatMaxMessages", String.valueOf(value));
                }
            });
        }

        @JavascriptInterface
        public void setSettingBool(String key, boolean value) {
            mMainHandler.post(() -> {
                SharedPreferenceCore sp = new SharedPreferenceCore();
                if ("android_keyboard".equals(key)) {
                    sp.setBoolean(getApplicationContext(), "ANDROID_KEYBOARD", value);
                    writeIni("gui", "androidkeyboard", value ? "1" : "0");
                } else if ("auto_aim".equals(key)) {
                    sp.setBoolean(getApplicationContext(), "AIM", value);
                    writeIni("client", "autoaim", value ? "1" : "0");
                } else if ("fps_counter".equals(key)) {
                    sp.setBoolean(getApplicationContext(), "FPS_DISPLAY", value);
                    writeIni("gui", "fps", value ? "1" : "0");
                }
            });
        }

        @JavascriptInterface
        public void checkUpdate() {
            mMainHandler.post(() -> UpdateChecker.checkAndPromptFromSettings(MainActivity.this));
        }

        @JavascriptInterface
        public void openCacheInstaller() {
            mMainHandler.post(() -> UpdateChecker.openCacheInstaller(MainActivity.this));
        }

        @JavascriptInterface
        public void requestPlayerStats(String nick) {
            mMainHandler.post(() -> fetchPlayerStats(nick));
        }

        @JavascriptInterface
        public void copyText(String text) {
            mMainHandler.post(() -> copyToClipboard(text));
        }

        @JavascriptInterface
        public void openUrl(String url) {
            mMainHandler.post(() -> openExternalUrl(url));
        }

        @JavascriptInterface
        public void exitApp() {
            mMainHandler.post(() -> finishAffinity());
        }
    }

    private SAMPServerInfo findServerByAddress(String ip, int port) {
        if (TextUtils.isEmpty(ip)) return null;
        for (SAMPServerInfo s : mServersList) {
            if (ip.equals(s.getAddress()) && port == s.getPort()) return s;
        }
        for (SAMPServerInfo s : mFavoriteServersList) {
            if (ip.equals(s.getAddress()) && port == s.getPort()) return s;
        }
        return null;
    }

    private void loadFavoritesSync() {
        mFavoriteServersList.clear();
        ArrayList<FavoriteServerData> saved = FavoritesInfo.getServerList(this);
        for (int i = 0; i < saved.size(); i++) {
            FavoriteServerData data = saved.get(i);
            SAMPServerInfo info = new SAMPServerInfo(
                    i, i, data.ip + ":" + data.port, data.ip, data.port,
                    0, 1000, 0, 0, 1, Config.DEFAULT_LANGUAGE
            );
            info.setFavorite(true);
            info.setQueried(false);
            mFavoriteServersList.add(info);
        }
    }

    private void seedFallbackStories() {
        mStoriesList.clear();
        mStoriesList.add(new StoryItem(
                1,
                "СЕРВЕР",
                "Открытие «Москва»",
                "Добро пожаловать на сервер Москва проекта GREEN CITY RP.",
                "",
                Config.DEFAULT_TELEGRAM_URL,
                "Telegram"
        ));
    }

    /* ---------- COMPATIBILITY API (используется вспомогательными классами) ---------- */
    public void switchToTab(int position) {
        // В новом лобби всё на одном экране.
    }

    public void registerHomeFragment(HomeFragment fragment) {}

    public void unregisterHomeFragment(HomeFragment fragment) {}

    public ArrayList<SAMPServerInfo> getServerList() {
        return mServersList;
    }

    public ArrayList<SAMPServerInfo> getFavoriteServerList() {
        return mFavoriteServersList;
    }

    public ArrayList<StoryItem> getStoriesList() {
        return mStoriesList;
    }

    public String getServerBadge(SAMPServerInfo info) {
        if (info == null) return "";
        String b = mServerBadges.get(info.getAddress() + ":" + info.getPort());
        return b != null ? b : "";
    }

    public void getServersInfo() {
        StringRequest req = new StringRequest(
                Request.Method.GET,
                Config.cacheBust(Config.SERVERS_URL),
                response -> {
                    try {
                        JSONObject root = new JSONObject(response);
                        JSONArray arr = root.has("servers")
                                ? root.getJSONArray("servers")
                                : root.optJSONArray("query");
                        if (arr != null && arr.length() > 0) {
                            ArrayList<SAMPServerInfo> loaded = new ArrayList<>();
                            SAMPServerInfo primary = null;
                            mServerBadges.clear();
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject obj = arr.getJSONObject(i);
                                SAMPServerInfo info = new SAMPServerInfo();
                                info.setId(obj.optInt("id", obj.optInt("number", i + 1)));
                                info.setServerName(obj.optString("name", Config.DEFAULT_SERVER_NAME));
                                info.setAddress(obj.optString("ip", Config.DEFAULT_HOST));
                                info.setPort(obj.optInt("port", Config.DEFAULT_PORT));
                                info.setCurrentPlayerCount(obj.optInt("online", 0));
                                info.setMaxPlayerCount(obj.optInt("maxplayers", 1000));
                                info.setHasPassword(obj.optBoolean("password", false));
                                info.setServerMode(obj.optString("mode", Config.DEFAULT_MODE));
                                info.setLanguage(obj.optString("language", Config.DEFAULT_LANGUAGE));
                                info.setServerStatus(SAMPServerInfo.Status.ONLINE);
                                info.setPing(0);
                                String badge = obj.optString("badge", "");
                                if (!TextUtils.isEmpty(badge)) {
                                    mServerBadges.put(info.getAddress() + ":" + info.getPort(), badge);
                                }
                                loaded.add(info);
                                if (obj.optBoolean("primary", false) && primary == null) {
                                    primary = info;
                                }
                            }
                            mServersList.clear();
                            mServersList.addAll(loaded);

                            SAMPServerInfo sel = Config.sSelectedServer;
                            if (sel == null) {
                                Config.sSelectedServer = primary != null ? primary : loaded.get(0);
                            } else {
                                for (SAMPServerInfo s : loaded) {
                                    if (s.getAddress().equals(sel.getAddress()) && s.getPort() == sel.getPort()) {
                                        Config.sSelectedServer = s;
                                        break;
                                    }
                                }
                            }

                            pushServersToWeb();
                            pingAllOfficialServers();
                        }
                    } catch (Exception e) {
                        Log.w(Config.TAG, "Failed parsing servers.json", e);
                    }
                },
                error -> Log.w(Config.TAG, "servers.json fetch failed: " + error)
        ) {
            @Override
            protected Response<String> parseNetworkResponse(NetworkResponse response) {
                String utf8 = new String(response.data, StandardCharsets.UTF_8);
                return Response.success(utf8, HttpHeaderParser.parseCacheHeaders(response));
            }
        };
        req.setShouldCache(false);
        req.setRetryPolicy(new DefaultRetryPolicy(8000, 1, 1.0f));
        mRequestQueue.add(req);
    }

    public void getStoriesInfo() {
        StringRequest req = new StringRequest(
                Request.Method.GET,
                Config.cacheBust(Config.STORIES_URL),
                response -> {
                    try {
                        JSONObject root = new JSONObject(response);
                        JSONArray arr = root.optJSONArray("stories");
                        if (arr != null && arr.length() > 0) {
                            mStoriesList.clear();
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.getJSONObject(i);
                                mStoriesList.add(new StoryItem(
                                        o.optInt("id", i + 1),
                                        o.optString("badge", ""),
                                        o.optString("title", ""),
                                        o.optString("subtitle", ""),
                                        o.optString("image", ""),
                                        o.optString("action_url", ""),
                                        o.optString("action_label", "")
                                ));
                            }
                            pushStoriesToWeb();
                        }
                    } catch (Exception e) {
                        Log.w(Config.TAG, "Failed parsing stories.json", e);
                    }
                },
                error -> Log.w(Config.TAG, "stories.json fetch failed: " + error)
        ) {
            @Override
            protected Response<String> parseNetworkResponse(NetworkResponse response) {
                String utf8 = new String(response.data, StandardCharsets.UTF_8);
                return Response.success(utf8, HttpHeaderParser.parseCacheHeaders(response));
            }
        };
        req.setShouldCache(false);
        req.setRetryPolicy(new DefaultRetryPolicy(8000, 1, 1.0f));
        mRequestQueue.add(req);
    }

    public void getFavoriteServersInfo() {
        loadFavoritesSync();
        pushServersToWeb();
        pingAllFavoriteServers();
    }

    public void refreshOfficialServersUi() {
        pushServersToWeb();
    }

    public void refreshFavoriteServers() {
        pushServersToWeb();
    }

    public void notifyHomeChanged() {
        pushFullStateToWeb();
    }

    private void pingAllOfficialServers() {
        ArrayList<SAMPServerInfo> copy = new ArrayList<>(mServersList);
        for (SAMPServerInfo info : copy) {
            pingServerAsync(info, true);
        }
    }

    private void pingAllFavoriteServers() {
        ArrayList<SAMPServerInfo> copy = new ArrayList<>(mFavoriteServersList);
        for (SAMPServerInfo info : copy) {
            pingServerAsync(info, false);
        }
    }

    private void pingServerAsync(SAMPServerInfo target, boolean official) {
        if (target == null) return;
        mExecutor.execute(() -> {
            DatagramSocket socket = null;
            try {
                SampQueryAPI query = new SampQueryAPI(target.getAddress(), target.getPort());
                socket = query.f7277a;
                long t0 = System.currentTimeMillis();
                if (!query.mo7166d()) {
                    return;
                }
                String[] info = query.mo7164b();
                int rtt = (int) Math.max(1L, System.currentTimeMillis() - t0);
                if (info == null || info.length < 6) {
                    return;
                }
                int online = safeParseInt(info[1], target.getCurrentPlayerCount());
                int max = safeParseInt(info[2], target.getMaxPlayerCount());
                int hasPass = safeParseInt(info[0], 0);
                String name = info[3];
                String lang = info[5];
                mMainHandler.post(() -> {
                    target.setCurrentPlayerCount(online);
                    if (max > 0) target.setMaxPlayerCount(max);
                    target.setHasPassword(hasPass != 0);
                    target.setPing(rtt);
                    if (!official && !TextUtils.isEmpty(name)) {
                        target.setServerName(name);
                    }
                    if (!TextUtils.isEmpty(lang)) {
                        target.setLanguage(lang);
                    }
                    target.setQueried(true);
                    pushServersToWeb();
                });
            } catch (Throwable ignored) {
            } finally {
                if (socket != null) {
                    try { socket.close(); } catch (Throwable ignored) {}
                }
            }
        });
    }

    private int safeParseInt(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    public static void launchGame(Activity activity, SAMPServerInfo server) {
        if (activity == null || activity.isFinishing()) return;
        if (server == null) {
            server = Config.getSelectedServer(activity);
        }
        Config.sSelectedServer = server;
        Config.saveServer(activity, server.getAddress(), server.getPort());

        String nick = Config.loadNickname(activity);
        if (!Config.isValidNickname(nick)) {
            Toast.makeText(activity, "Сначала введите никнейм (3–20 симв., латиница и _)", Toast.LENGTH_LONG).show();
            return;
        }

        if (!Config.hasGameCache(activity) && Config.hasRemoteCacheSource()) {
            UpdateChecker.showObsidianDialog(
                    activity,
                    "КЭШ ИГРЫ",
                    "Нужно установить кэш",
                    "Игровые файлы ещё не скачаны. Лаунчер автоматически загрузит и распакует кэш.",
                    "Установить",
                    () -> {
                        Intent intent = new Intent(activity, UpdateActivity.class);
                        intent.putExtra("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
                        activity.startActivity(intent);
                    },
                    "Отмена",
                    null,
                    true
            );
            return;
        }

        activity.startActivity(new Intent(activity, SAMP.class));
        activity.finish();
    }

    public static void hideKeyboard(Activity activity) {
        if (activity == null) return;
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        View focused = activity.getCurrentFocus();
        if (imm != null && focused != null) {
            imm.hideSoftInputFromWindow(focused.getWindowToken(), InputMethodManager.HIDE_NOT_ALWAYS);
        }
    }

    private static boolean parseIniBool(String v, boolean def) {
        if (v == null || v.trim().isEmpty()) return def;
        v = v.trim();
        if ("1".equals(v) || "true".equalsIgnoreCase(v)) return true;
        if ("0".equals(v) || "false".equalsIgnoreCase(v)) return false;
        return def;
    }

    private static int parseIniInt(String v, int def) {
        if (v == null || v.trim().isEmpty()) return def;
        try { return Integer.parseInt(v.trim()); } catch (Exception e) { return def; }
    }

    @Override
    public void onBackPressed() {
        if (mPageLoaded && mWebView != null) {
            mWebView.evaluateJavascript("window.GCLobby ? window.GCLobby.handleBack() : ''", result -> {
                if (!isFinishing() && !isDestroyed() && (result == null || !result.contains("handled"))) {
                    MainActivity.super.onBackPressed();
                }
            });
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        FullscreenHelper.apply(this);
        if (mWebView != null) {
            try { mWebView.onResume(); } catch (Throwable ignored) {}
        }
        if (mPageLoaded) {
            pushFullStateToWeb();
        }
    }

    @Override
    protected void onPause() {
        if (mWebView != null) {
            try { mWebView.onPause(); } catch (Throwable ignored) {}
        }
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            FullscreenHelper.apply(this);
        }
    }

    @Override
    protected void onDestroy() {
        mMainHandler.removeCallbacksAndMessages(null);
        mExecutor.shutdownNow();
        if (mWebView != null) {
            try {
                ViewGroup p = (ViewGroup) mWebView.getParent();
                if (p != null) p.removeView(mWebView);
                mWebView.stopLoading();
                mWebView.loadUrl("about:blank");
                mWebView.destroy();
            } catch (Throwable ignored) {}
            mWebView = null;
        }
        super.onDestroy();
    }
}
