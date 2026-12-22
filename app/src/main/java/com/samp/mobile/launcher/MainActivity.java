package com.samp.mobile.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentPagerAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import com.google.android.material.tabs.TabLayout;
import com.samp.mobile.R;
import com.samp.mobile.game.SAMP;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.data.FavoriteServerData;
import com.samp.mobile.launcher.data.FavoritesInfo;
import com.samp.mobile.launcher.data.StoryItem;
import com.samp.mobile.launcher.fragments.HomeFragment;
import com.samp.mobile.launcher.fragments.ServerPagesItemFragment;
import com.samp.mobile.launcher.fragments.ServersFragment;
import com.samp.mobile.launcher.fragments.SettingsFragment;
import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.SAMPServerInfo;
import com.samp.mobile.launcher.util.SampQueryAPI;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.UpdateChecker;
import com.samp.mobile.launcher.util.Util;
import com.samp.mobile.launcher.util.ViewPagerWithoutSwipe;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.lang.ref.WeakReference;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    public final String[] tabTitles = { "Главная", "Серверы", "Настройки" };
    public final int[] tabImages = { R.drawable.ic_mainmenu, R.drawable.ic_server, R.drawable.ic_settingsmenu };
    public final int[] tabSelectedImages = { R.drawable.ic_mainmenu_on, R.drawable.ic_serveron, R.drawable.ic_settingsmenu_on };

    public static ArrayList<SAMPServerInfo> mServersList = new ArrayList<>();
    public static ArrayList<SAMPServerInfo> mFavoriteServersList = new ArrayList<>();

    private final ArrayList<StoryItem> mStoriesList = new ArrayList<>();
    private final Map<String, String> mServerBadges = new HashMap<>();
    private final ExecutorService mExecutor = Executors.newCachedThreadPool();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private RequestQueue mRequestQueue;

    private ViewPagerWithoutSwipe mViewPager;
    private TabLayout mTabLayout;
    private WeakReference<HomeFragment> mHomeRef;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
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
            Config.sSelectedServer = def;
        }

        mFavoriteServersList = new ArrayList<>();
        seedFallbackStories();

        mViewPager = findViewById(R.id.fragment_place);
        mViewPager.setOffscreenPageLimit(2);
        mViewPager.setAdapter(new ViewPagerAdapter(getSupportFragmentManager()));

        mTabLayout = findViewById(R.id.constraintLayout);
        mTabLayout.setupWithViewPager(mViewPager);
        setupTabs();

        FavoritesInfo.Load(this);
        getServersInfo();
        getStoriesInfo();
        getFavoriteServersInfo();
        pingPrimaryServer();

        // In case Splash skipped network check (offline->online), quietly fetch remote config
        if (!Config.sConfigLoaded && Util.isNetworkConnected(this)) {
            UpdateChecker.fetchRemoteConfig(this, ok -> mMainHandler.post(this::notifyHomeChanged));
        }
    }

    private void setupTabs() {
        for (int i = 0; i < mTabLayout.getTabCount(); i++) {
            View custom = LayoutInflater.from(this).inflate(R.layout.tablayout_item, mTabLayout, false);
            ImageView icon = custom.findViewById(R.id.imageView2);
            TextView label = custom.findViewById(R.id.tab_label);
            icon.setImageResource(tabImages[i]);
            label.setText(tabTitles[i]);
            TabLayout.Tab tab = mTabLayout.getTabAt(i);
            if (tab != null) {
                tab.setCustomView(custom);
            }
        }
        mTabLayout.clearOnTabSelectedListeners();
        mTabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                hideKeyboard(MainActivity.this);
                int pos = tab.getPosition();
                mViewPager.setCurrentItem(pos, true);
                applyTabState(tab, pos, true);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
                applyTabState(tab, tab.getPosition(), false);
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });

        TabLayout.Tab first = mTabLayout.getTabAt(0);
        if (first != null) {
            applyTabState(first, 0, true);
        }
    }

    private void applyTabState(TabLayout.Tab tab, int pos, boolean selected) {
        View custom = tab.getCustomView();
        if (custom == null || pos < 0 || pos >= tabImages.length) return;
        ImageView icon = custom.findViewById(R.id.imageView2);
        TextView label = custom.findViewById(R.id.tab_label);
        icon.setImageResource(selected ? tabSelectedImages[pos] : tabImages[pos]);
        icon.setAlpha(selected ? 1.0f : 0.55f);
        label.setTextColor(Color.parseColor(selected ? "#10B981" : "#6B7686"));
    }

    public void switchToTab(int position) {
        if (mTabLayout != null) {
            TabLayout.Tab tab = mTabLayout.getTabAt(position);
            if (tab != null) {
                tab.select();
            }
        }
    }

    public void registerHomeFragment(HomeFragment fragment) {
        mHomeRef = new WeakReference<>(fragment);
    }

    public void unregisterHomeFragment(HomeFragment fragment) {
        if (mHomeRef != null && mHomeRef.get() == fragment) {
            mHomeRef = null;
        }
    }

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

    private void seedFallbackStories() {
        mStoriesList.clear();
        mStoriesList.add(new StoryItem(
                1,
                "GREEN CITY RP",
                "Добро пожаловать",
                "Введите RP никнейм в формате Имя_Фамилия ниже и нажмите «Играть».",
                "",
                "",
                ""
        ));
    }

    public void getServersInfo() {
        StringRequest req = new StringRequest(
                Request.Method.GET,
                Config.cacheBust(Config.SERVERS_URL),
                response -> {
                    try {
                        String utf8 = new String(response.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
                        JSONObject root = new JSONObject(utf8);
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
                                info.setServerName(obj.optString("name", Config.PROJECT_NAME));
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

                            // Keep selected server synced or pick primary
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

                            refreshOfficialServersUi();
                            notifyHomeChanged();
                            pingAllOfficialServers();
                        }
                    } catch (Exception e) {
                        Log.w(Config.TAG, "Failed parsing servers.json", e);
                    }
                },
                error -> Log.w(Config.TAG, "servers.json fetch failed: " + error)
        );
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
                        String utf8 = new String(response.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
                        JSONObject root = new JSONObject(utf8);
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
                            notifyHomeChanged();
                        }
                    } catch (Exception e) {
                        Log.w(Config.TAG, "Failed parsing stories.json", e);
                    }
                },
                error -> Log.w(Config.TAG, "stories.json fetch failed: " + error)
        );
        req.setShouldCache(false);
        req.setRetryPolicy(new DefaultRetryPolicy(8000, 1, 1.0f));
        mRequestQueue.add(req);
    }

    private void pingPrimaryServer() {
        SAMPServerInfo target = Config.getSelectedServer(this);
        pingServerAsync(target, true);
    }

    private void pingAllOfficialServers() {
        ArrayList<SAMPServerInfo> copy = new ArrayList<>(mServersList);
        for (SAMPServerInfo info : copy) {
            pingServerAsync(info, true);
        }
    }

    private void pingServerAsync(SAMPServerInfo target, boolean official) {
        if (target == null) return;
        mExecutor.execute(() -> {
            DatagramSocket socket = null;
            try {
                SampQueryAPI query = new SampQueryAPI(target.getAddress(), target.getPort());
                socket = query.f7277a;
                if (!query.mo7166d()) {
                    return;
                }
                String[] info = query.mo7164b();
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
                    if (!official && !TextUtils.isEmpty(name)) {
                        target.setServerName(name);
                    }
                    if (!TextUtils.isEmpty(lang)) {
                        target.setLanguage(lang);
                    }
                    target.setQueried(true);
                    if (official) {
                        refreshOfficialServersUi();
                    } else {
                        refreshFavoriteServers();
                    }
                    notifyHomeChanged();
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

    public void getFavoriteServersInfo() {
        mFavoriteServersList.clear();
        ArrayList<FavoriteServerData> saved = FavoritesInfo.getServerList(this);
        for (int i = 0; i < saved.size(); i++) {
            FavoriteServerData data = saved.get(i);
            SAMPServerInfo info = new SAMPServerInfo(
                    i, i, data.ip + ":" + data.port, data.ip, data.port,
                    0, 0, 0, 0, 1, Config.DEFAULT_LANGUAGE
            );
            info.setFavorite(true);
            info.setQueried(false);
            mFavoriteServersList.add(info);
            pingServerAsync(info, false);
        }
        refreshFavoriteServers();
    }

    public void refreshOfficialServersUi() {
        refreshServerPageAdapter(0);
    }

    public void refreshFavoriteServers() {
        refreshServerPageAdapter(1);
    }

    private void refreshServerPageAdapter(int page) {
        if (isFinishing() || isDestroyed()) return;
        for (Fragment fragment : getSupportFragmentManager().getFragments()) {
            if (fragment instanceof ServersFragment && fragment.isAdded()) {
                for (Fragment child : fragment.getChildFragmentManager().getFragments()) {
                    if (child instanceof ServerPagesItemFragment
                            && ((ServerPagesItemFragment) child).getPage() == page
                            && child.getView() != null) {
                        RecyclerView rv = child.getView().findViewById(R.id.server_recycler);
                        if (rv != null && rv.getAdapter() != null) {
                            rv.getAdapter().notifyDataSetChanged();
                        }
                    }
                }
            }
        }
    }

    public void notifyHomeChanged() {
        if (mHomeRef != null) {
            HomeFragment f = mHomeRef.get();
            if (f != null && f.isAdded()) {
                f.refreshUi();
            }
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
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).switchToTab(0);
            }
            return;
        }

        // Auto-install cache if missing and remote URL is configured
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

        // Keep MonetLoader profile creation safe if enabled
        if (new SharedPreferenceCore().getBoolean(activity, "MLOADER")) {
            try {
                File[] mediaDirs = activity.getExternalMediaDirs();
                if (mediaDirs != null && mediaDirs.length > 0 && mediaDirs[0] != null) {
                    File profile = new File(mediaDirs[0], "monetloader/compat/profile.json");
                    if (profile.isDirectory()) {
                        //noinspection ResultOfMethodCallIgnored
                        profile.delete();
                    }
                    if (!profile.exists()) {
                        File parent = profile.getParentFile();
                        if (parent != null) {
                            //noinspection ResultOfMethodCallIgnored
                            parent.mkdirs();
                        }
                        try (java.io.FileWriter writer = new java.io.FileWriter(profile)) {
                            writer.write("{\n" +
                                    "  \"gtasa_name\": \"libGTASA.so\",\n" +
                                    "  \"profile_name\": \"SA-MP 0.3.7\",\n" +
                                    "  \"compat_scripts\": [],\n" +
                                    "  \"samp_name\": \"libsamp.so\",\n" +
                                    "  \"receiveignorerpc_pattern\": \"F0B503AF2DE900????B004460068C16A20468847\",\n" +
                                    "  \"cnetgame_ctor_pattern\": \"F0B503AF2DE9000788B00D46????9146????0446002079447A44\",\n" +
                                    "  \"rakclientinterface_netgame_offset\": 528,\n" +
                                    "  \"use_samp_touch_workaround\": true,\n" +
                                    "  \"nveventinsertnewest_offset\": 2606320\n" +
                                    "}");
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(Config.TAG, "MonetLoader profile init failed", e);
            }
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

    public class ViewPagerAdapter extends FragmentPagerAdapter {
        public ViewPagerAdapter(FragmentManager fm) {
            super(fm, BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT);
        }

        @NonNull
        @Override
        public Fragment getItem(int position) {
            if (position == 1) return new ServersFragment();
            if (position == 2) return new SettingsFragment();
            return new HomeFragment();
        }

        @Override
        public int getCount() {
            return 3;
        }
    }

    @Override
    protected void onDestroy() {
        mMainHandler.removeCallbacksAndMessages(null);
        mExecutor.shutdownNow();
        super.onDestroy();
    }
}
