package com.samp.mobile.launcher.util;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.Response;
import com.android.volley.toolbox.StringRequest;
import com.samp.mobile.launcher.config.Config;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Pluggable player statistics connector for the GREEN CITY RP lobby.
 *
 * Supported sources (checked in order):
 * 1) Local file: <externalFilesDir>/SAMP/player_stats.json
 *    Can be written by the game client / server sync or cached from the API.
 * 2) Remote HTTP API: Config.sStatsApiUrl (set "stats_api_url" in version.json)
 *    Placeholders: {nick}, {uid}, {server_ip}, {server_port}
 *
 * Expected JSON payload:
 * {
 *   "nick": "Ivan_Petrov",
 *   "level": 7,
 *   "exp": 12,
 *   "exp_max": 20,
 *   "family": "Marvel Squad",
 *   "cash": 35010000
 * }
 */
public class PlayerStatsProvider {

    public interface Listener {
        void onStats(JSONObject statsPayload);
    }

    public static JSONObject disconnected(String statusText) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("connected", false);
            obj.put("statusText", TextUtils.isEmpty(statusText) ? "Не подключена" : statusText);
        } catch (Exception ignored) {}
        return obj;
    }

    public static JSONObject loadLocal(Context context, String expectedNick) {
        if (context == null) return null;
        File file = new File(context.getExternalFilesDir(null), "SAMP/player_stats.json");
        if (!file.exists()) return null;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
            JSONObject raw = new JSONObject(sb.toString());
            return normalize(raw, expectedNick);
        } catch (Exception e) {
            Log.w(Config.TAG, "Failed reading local player_stats.json", e);
            return null;
        }
    }

    private static void saveLocal(Context context, JSONObject normalized) {
        if (context == null || normalized == null) return;
        File dir = new File(context.getExternalFilesDir(null), "SAMP");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File file = new File(dir, "player_stats.json");
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(file, false))) {
            bw.write(normalized.toString());
        } catch (Exception e) {
            Log.w(Config.TAG, "Failed caching player_stats.json", e);
        }
    }

    public static void loadAndFetch(
            Context context,
            RequestQueue queue,
            String nick,
            String uid,
            String serverIp,
            int serverPort,
            Listener listener
    ) {
        if (listener == null) return;
        String cleanNick = nick == null ? "" : nick.trim();

        JSONObject local = loadLocal(context, cleanNick);
        if (local != null) {
            listener.onStats(local);
        }

        String apiTemplate = Config.sStatsApiUrl;
        if (TextUtils.isEmpty(apiTemplate)) {
            if (local == null) {
                listener.onStats(disconnected("Не подключена"));
            }
            return;
        }

        if (TextUtils.isEmpty(cleanNick) || queue == null) {
            if (local == null) {
                listener.onStats(disconnected("Введите ник"));
            }
            return;
        }

        if (local == null) {
            listener.onStats(disconnected("Загрузка..."));
        }

        String url;
        try {
            url = apiTemplate
                    .replace("{nick}", URLEncoder.encode(cleanNick, "UTF-8"))
                    .replace("{uid}", URLEncoder.encode(uid == null ? "" : uid, "UTF-8"))
                    .replace("{server_ip}", URLEncoder.encode(serverIp == null ? "" : serverIp, "UTF-8"))
                    .replace("{server_port}", String.valueOf(serverPort));
            url = Config.cacheBust(url);
        } catch (Exception e) {
            if (local == null) {
                listener.onStats(disconnected("Ошибка URL API"));
            }
            return;
        }

        StringRequest req = new StringRequest(
                Request.Method.GET,
                url,
                response -> {
                    try {
                        JSONObject root = new JSONObject(response);
                        if (root.has("ok") && !root.optBoolean("ok", true)) {
                            if (local == null) listener.onStats(disconnected("Аккаунт не найден"));
                            return;
                        }
                        JSONObject data = root.has("player") ? root.getJSONObject("player") : root;
                        JSONObject norm = normalize(data, cleanNick);
                        if (norm != null) {
                            saveLocal(context, norm);
                            listener.onStats(norm);
                        } else if (local == null) {
                            listener.onStats(disconnected("Нет данных"));
                        }
                    } catch (Exception e) {
                        Log.w(Config.TAG, "Failed parsing stats API response", e);
                        if (local == null) listener.onStats(disconnected("Ошибка ответа API"));
                    }
                },
                error -> {
                    Log.w(Config.TAG, "Stats API request failed: " + error);
                    if (local == null) listener.onStats(disconnected("API недоступен"));
                }
        ) {
            @Override
            protected Response<String> parseNetworkResponse(NetworkResponse response) {
                String utf8 = new String(response.data, StandardCharsets.UTF_8);
                return Response.success(utf8, null);
            }
        };
        req.setShouldCache(false);
        req.setRetryPolicy(new DefaultRetryPolicy(6000, 0, 1.0f));
        queue.add(req);
    }

    private static JSONObject normalize(JSONObject raw, String expectedNick) {
        if (raw == null) return null;
        String fileNick = raw.optString("nick", raw.optString("nickname", "")).trim();
        if (!TextUtils.isEmpty(fileNick) && !TextUtils.isEmpty(expectedNick)
                && !fileNick.equalsIgnoreCase(expectedNick)) {
            return null;
        }
        int level = raw.optInt("level", raw.optInt("lvl", 1));
        int exp = raw.optInt("exp", 0);
        int expMax = raw.optInt("exp_max", raw.optInt("expMax", 10));
        String family = raw.optString("family", raw.optString("fraction", "Нет")).trim();
        long cash = raw.optLong("cash", raw.optLong("money", 0L));
        try {
            JSONObject out = new JSONObject();
            out.put("connected", true);
            out.put("nick", !TextUtils.isEmpty(fileNick) ? fileNick : expectedNick);
            out.put("level", Math.max(0, level));
            out.put("exp", Math.max(0, exp));
            out.put("exp_max", Math.max(1, expMax));
            out.put("expMax", Math.max(1, expMax));
            out.put("family", TextUtils.isEmpty(family) ? "Нет" : family);
            out.put("cash", Math.max(0L, cash));
            return out;
        } catch (Exception e) {
            return null;
        }
    }
}
