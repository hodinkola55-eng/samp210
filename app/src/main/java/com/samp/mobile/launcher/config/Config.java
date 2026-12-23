package com.samp.mobile.launcher.config;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.SAMPServerInfo;
import com.samp.mobile.launcher.util.SharedPreferenceCore;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;
import java.util.regex.Pattern;

public class Config {

    public static final String TAG = "GreenCityLauncher";

    public static final String PROJECT_NAME = "GREEN CITY RP";
    public static final String DEFAULT_SERVER_NAME = "Москва";
    public static final String DEFAULT_HOST = "188.127.241.74";
    public static final int DEFAULT_PORT = 3428;
    public static final String DEFAULT_MODE = "CRMP Mobile";
    public static final String DEFAULT_LANGUAGE = "Русский";
    public static final String DEFAULT_TELEGRAM_URL = "https://t.me/GreenCityrolerp";

    // Public GitHub raw configs (repo: hodinkola55-eng/samp210)
    public static final String BASE_RAW_URL = "https://raw.githubusercontent.com/hodinkola55-eng/samp210/main/";
    public static final String VERSION_URL = BASE_RAW_URL + "version.json";
    public static final String SERVERS_URL = BASE_RAW_URL + "servers.json";
    public static final String STORIES_URL = BASE_RAW_URL + "stories.json";

    public static final String PREF_NICKNAME = "NICKNAME";
    public static final String PREF_LAST_HOST = "LAST_HOST";
    public static final String PREF_LAST_PORT = "LAST_PORT";
    public static final String PREF_CACHE_VERSION = "INSTALLED_CACHE_VERSION";
    public static final String PREF_CLIENT_UID = "CLIENT_UID";

    private static final Pattern NICK_PATTERN = Pattern.compile("^[A-Za-z0-9_.\\[\\]()\\-]{3,20}$");

    public static Activity currentContext;

    // Latest remote metadata populated from version.json
    public static volatile boolean sConfigLoaded = false;
    public static volatile int sRemoteVersionCode = 0;
    public static volatile String sRemoteVersionName = "";
    public static volatile String sApkUrl = "";
    public static volatile String sChangelog = "";
    public static volatile boolean sForceUpdate = false;
    public static volatile int sCacheVersion = 1;
    public static volatile int sCacheSizeMb = 0;
    public static volatile int sCachePatchSizeMb = 0;
    public static volatile String sCacheZipUrl = "";
    public static volatile String sCacheFilesUrl = "";
    public static volatile String sCacheBaseUrl = "";
    public static volatile String sLinkTelegram = "";
    public static volatile String sLinkDiscord = "";
    public static volatile String sLinkWebsite = "";
    public static volatile String sStatsApiUrl = "";

    public static String getTelegramUrl() {
        return !TextUtils.isEmpty(sLinkTelegram) ? sLinkTelegram : DEFAULT_TELEGRAM_URL;
    }

    public static String getOrCreateUid(Context context) {
        SharedPreferenceCore prefs = new SharedPreferenceCore();
        String uid = prefs.getString(context, PREF_CLIENT_UID);
        if (TextUtils.isEmpty(uid)) {
            uid = java.util.UUID.randomUUID().toString();
            prefs.setString(context, PREF_CLIENT_UID, uid);
        }
        return uid;
    }

    // Selected server shared between Home and Servers tabs
    public static volatile SAMPServerInfo sSelectedServer = null;

    public static String cacheBust(String url) {
        if (TextUtils.isEmpty(url)) {
            return url;
        }
        String sep = url.contains("?") ? "&" : "?";
        return url + sep + "t=" + System.currentTimeMillis();
    }

    public static int getCurrentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    public static String getCurrentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "1.0";
        } catch (Exception e) {
            return "1.0";
        }
    }

    public static boolean isAppUpdateAvailable(Context context) {
        return sConfigLoaded
                && !TextUtils.isEmpty(sApkUrl)
                && sRemoteVersionCode > getCurrentVersionCode(context);
    }

    public static boolean hasRemoteCacheSource() {
        return !TextUtils.isEmpty(sCacheZipUrl) || !TextUtils.isEmpty(sCacheFilesUrl);
    }

    public static boolean isCacheUpdateNeeded(Context context) {
        if (!hasRemoteCacheSource()) {
            return false;
        }
        if (!hasGameCache(context)) {
            return true;
        }
        SharedPreferenceCore prefs = new SharedPreferenceCore();
        int installed = prefs.getInt(context, PREF_CACHE_VERSION, 0);
        // Existing pre-installed cache (before version tracking): adopt baseline v1 so delta patches >= v2 apply.
        if (installed == 0) {
            installed = 1;
            prefs.setInt(context, PREF_CACHE_VERSION, 1);
        }
        return sCacheVersion > installed;
    }

    public static boolean hasGameCache(Context context) {
        File root = context.getExternalFilesDir(null);
        if (root == null || !root.exists()) {
            return false;
        }
        File texdb = new File(root, "texdb");
        if (texdb.isDirectory()) {
            String[] entries = texdb.list();
            if (entries != null && entries.length > 0) {
                return true;
            }
        }
        File gtaDat = new File(root, "data/gta.dat");
        File americanDxt = new File(root, "Text/american.dxt");
        File americanGxt = new File(root, "Text/american.gxt");
        return gtaDat.exists() || americanDxt.exists() || americanGxt.exists();
    }

    public static boolean isValidNickname(String nick) {
        if (nick == null) {
            return false;
        }
        String trimmed = nick.trim();
        return NICK_PATTERN.matcher(trimmed).matches();
    }

    public static String loadNickname(Context context) {
        ConfigValidator.validateConfigFiles(context);
        File iniFile = new File(context.getExternalFilesDir(null), "SAMP/settings.ini");
        if (iniFile.exists()) {
            try {
                Wini wini = new Wini(iniFile);
                String name = wini.get("client", "name");
                if (name != null) {
                    name = name.trim();
                    if (!name.isEmpty() && !"Nick_Name".equals(name)) {
                        return name;
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed reading nickname from ini", e);
            }
        }
        String saved = new SharedPreferenceCore().getString(context, PREF_NICKNAME);
        return saved != null ? saved : "";
    }

    public static void saveNickname(Context context, String rawNick) {
        String nick = rawNick == null ? "" : rawNick.trim();
        new SharedPreferenceCore().setString(context, PREF_NICKNAME, nick);
        ConfigValidator.validateConfigFiles(context);
        File iniFile = new File(context.getExternalFilesDir(null), "SAMP/settings.ini");
        if (iniFile.exists()) {
            try {
                Wini wini = new Wini(iniFile);
                wini.put("client", "name", nick);
                wini.store();
            } catch (IOException e) {
                Log.w(TAG, "Failed saving nickname to ini", e);
            }
        }
    }

    public static void saveServer(Context context, String host, int port) {
        String cleanHost = TextUtils.isEmpty(host) ? DEFAULT_HOST : host.trim();
        int cleanPort = port > 0 ? port : DEFAULT_PORT;
        SharedPreferenceCore prefs = new SharedPreferenceCore();
        prefs.setString(context, PREF_LAST_HOST, cleanHost);
        prefs.setInt(context, PREF_LAST_PORT, cleanPort);
        ConfigValidator.validateConfigFiles(context);
        File iniFile = new File(context.getExternalFilesDir(null), "SAMP/settings.ini");
        if (iniFile.exists()) {
            try {
                Wini wini = new Wini(iniFile);
                wini.put("client", "host", cleanHost);
                wini.put("client", "port", cleanPort);
                wini.store();
            } catch (IOException e) {
                Log.w(TAG, "Failed saving server to ini", e);
            }
        }
    }

    public static SAMPServerInfo createDefaultServer() {
        SAMPServerInfo info = new SAMPServerInfo(
                0,
                1,
                DEFAULT_SERVER_NAME,
                DEFAULT_HOST,
                DEFAULT_PORT,
                0,
                1000,
                0,
                1,
                0,
                DEFAULT_LANGUAGE
        );
        info.setServerMode(DEFAULT_MODE);
        return info;
    }

    public static SAMPServerInfo getSelectedServer(Context context) {
        if (sSelectedServer != null) {
            return sSelectedServer;
        }
        SharedPreferenceCore prefs = new SharedPreferenceCore();
        String host = prefs.getString(context, PREF_LAST_HOST);
        int port = prefs.getInt(context, PREF_LAST_PORT, DEFAULT_PORT);
        SAMPServerInfo info = createDefaultServer();
        if (!TextUtils.isEmpty(host)) {
            info.setAddress(host);
            info.setPort(port > 0 ? port : DEFAULT_PORT);
            if (!DEFAULT_HOST.equals(host) || port != DEFAULT_PORT) {
                info.setServerName(host + ":" + info.getPort());
            }
        }
        sSelectedServer = info;
        return info;
    }
}
