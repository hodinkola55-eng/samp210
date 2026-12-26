package com.samp.mobile.launcher.util;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.samp.mobile.R;
import com.samp.mobile.launcher.UpdateActivity;
import com.samp.mobile.launcher.config.Config;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class UpdateChecker {

    public interface Callback {
        void onResult(boolean success);
    }

    private static final int CONNECT_TIMEOUT_MS = 3500;
    private static final int READ_TIMEOUT_MS = 3500;
    private static final int MAX_CONFIG_BYTES = 64 * 1024;
    private static final ExecutorService sExec = Executors.newCachedThreadPool();
    private static final Handler sMain = new Handler(Looper.getMainLooper());

    public static void fetchRemoteConfig(Context context, Callback callback) {
        final AtomicBoolean done = new AtomicBoolean(false);
        sExec.execute(() -> {
            String raw = fetchVersionJsonSync();
            boolean ok = !TextUtils.isEmpty(raw) && parseVersionJson(raw);
            if (done.compareAndSet(false, true) && callback != null) {
                sMain.post(() -> callback.onResult(ok));
            }
        });
    }

    public static String fetchVersionJsonSync() {
        String[] urls = {
                Config.cacheBust(Config.VERSION_URL),
                Config.cacheBust(Config.VERSION_FALLBACK_URL)
        };
        for (String urlStr : urls) {
            String body = httpGetUtf8(urlStr);
            if (!TextUtils.isEmpty(body) && body.trim().startsWith("{")) {
                return body;
            }
        }
        return null;
    }

    private static String httpGetUtf8(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store, must-revalidate");
            conn.setRequestProperty("Pragma", "no-cache");
            conn.setRequestProperty("Connection", "close");
            conn.setRequestProperty("User-Agent", "GreenCityRP-Launcher/1.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(Config.TAG, "version.json HTTP " + code + " (" + urlStr + ")");
                return null;
            }
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                int total = 0;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_CONFIG_BYTES) return null;
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "version.json fetch failed (" + urlStr + "): " + t);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static boolean parseVersionJson(String raw) {
        try {
            JSONObject root = new JSONObject(raw);
            // Support both flat schema and legacy client_config wrapper
            JSONObject obj = root.has("client_config") ? root.getJSONObject("client_config") : root;

            Config.sRemoteVersionCode = obj.optInt("version_code", 0);
            Config.sRemoteVersionName = obj.optString("version_name", String.valueOf(Config.sRemoteVersionCode));
            Config.sApkUrl = obj.optString("apk_url", obj.optString("url_launcher", "")).trim();
            Config.sChangelog = obj.optString("changelog", "").trim();
            Config.sForceUpdate = obj.optBoolean("force_update", false);
            Config.sCacheVersion = obj.optInt("cache_version", 1);
            Config.sCacheSizeMb = obj.optInt("cache_size_mb", 0);
            Config.sCachePatchSizeMb = obj.optInt("cache_patch_size_mb", 0);
            Config.sCacheZipUrl = obj.optString("cache_zip_url", "").trim();
            Config.sCacheFilesUrl = obj.optString("cache_files_url", obj.optString("url_cache_files", "")).trim();
            Config.sCacheBaseUrl = obj.optString("cache_base_url", "").trim();
            Config.sStatsApiUrl = obj.optString("stats_api_url", "").trim();
            Config.sCrashReportUrl = obj.optString("crash_report_url", "").trim();

            JSONObject links = root.optJSONObject("links");
            if (links != null) {
                Config.sLinkTelegram = links.optString("telegram", "").trim();
                Config.sLinkDiscord = links.optString("discord", "").trim();
                Config.sLinkWebsite = links.optString("website", "").trim();
            }

            Config.sConfigLoaded = true;
            return true;
        } catch (JSONException e) {
            Log.e(Config.TAG, "Failed parsing version.json", e);
            return false;
        }
    }

    public static void showObsidianDialog(
            Activity activity,
            String badge,
            String title,
            String message,
            String positiveText,
            Runnable onPositive,
            String negativeText,
            Runnable onNegative,
            boolean cancelable
    ) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_obsidian);
        dialog.setCancelable(cancelable);
        if (dialog.getWindow() != null) {
            Window w = dialog.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.84f);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                android.view.WindowManager.LayoutParams lp = w.getAttributes();
                lp.setBlurBehindRadius(28);
                w.setAttributes(lp);
            }
        }

        TextView badgeView = dialog.findViewById(R.id.obsidian_badge);
        TextView titleView = dialog.findViewById(R.id.obsidian_title);
        TextView messageView = dialog.findViewById(R.id.obsidian_message);
        Button positiveBtn = dialog.findViewById(R.id.obsidian_btn_positive);
        Button negativeBtn = dialog.findViewById(R.id.obsidian_btn_negative);

        if (TextUtils.isEmpty(badge)) {
            badgeView.setVisibility(View.GONE);
        } else {
            badgeView.setVisibility(View.VISIBLE);
            badgeView.setText(badge);
        }
        titleView.setText(title);
        messageView.setText(message);

        positiveBtn.setText(positiveText);
        positiveBtn.setOnClickListener(v -> {
            dialog.dismiss();
            if (onPositive != null) {
                onPositive.run();
            }
        });

        if (TextUtils.isEmpty(negativeText)) {
            negativeBtn.setVisibility(View.GONE);
        } else {
            negativeBtn.setVisibility(View.VISIBLE);
            negativeBtn.setText(negativeText);
            negativeBtn.setOnClickListener(v -> {
                dialog.dismiss();
                if (onNegative != null) {
                    onNegative.run();
                }
            });
        }

        dialog.setOnCancelListener(d -> {
            if (onNegative != null) {
                onNegative.run();
            }
        });

        dialog.show();
        if (dialog.getWindow() != null) {
            android.util.DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            int targetW = Math.min((int) (480 * dm.density), (int) (dm.widthPixels * 0.78f));
            int maxH = (int) (dm.heightPixels * 0.80f);
            View root = dialog.findViewById(R.id.obsidian_dialog_root);
            if (root != null) {
                root.measure(
                        View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int targetH = Math.min(root.getMeasuredHeight(), maxH);
                dialog.getWindow().setLayout(targetW, Math.max(targetH, (int) (160 * dm.density)));
            } else {
                dialog.getWindow().setLayout(targetW, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        }
    }

    public static void checkAndPromptFromSettings(Activity activity) {
        if (!Util.isNetworkConnected(activity)) {
            Toast.makeText(activity, "Нет подключения к интернету", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(activity, "Проверка обновлений...", Toast.LENGTH_SHORT).show();
        fetchRemoteConfig(activity, success -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            if (!success) {
                Toast.makeText(activity, "Не удалось проверить обновления", Toast.LENGTH_SHORT).show();
                return;
            }
            if (Config.isAppUpdateAvailable(activity)) {
                String changelog = TextUtils.isEmpty(Config.sChangelog)
                        ? "Вышла новая версия лаунчера GREEN CITY RP."
                        : Config.sChangelog;
                showObsidianDialog(
                        activity,
                        "ОБНОВЛЕНИЕ",
                        "Версия " + Config.sRemoteVersionName,
                        changelog,
                        "Обновить",
                        () -> {
                            Intent intent = new Intent(activity, UpdateActivity.class);
                            intent.putExtra("mode", UpdateActivity.UpdateMode.GameUpdate.name());
                            activity.startActivity(intent);
                        },
                        Config.sForceUpdate ? null : "Позже",
                        null,
                        !Config.sForceUpdate
                );
            } else {
                Toast.makeText(
                        activity,
                        "Установлена последняя версия (" + Config.getCurrentVersionName(activity) + ")",
                        Toast.LENGTH_SHORT
                ).show();
            }
        });
    }

    public static void openCacheInstaller(Activity activity) {
        if (!Config.hasRemoteCacheSource()) {
            showObsidianDialog(
                    activity,
                    "КЭШ",
                    "Ссылка не задана",
                    "Укажите прямую ссылку на архив кэша в файле version.json (поле cache_zip_url) в репозитории GitHub.",
                    "Понятно",
                    null,
                    null,
                    null,
                    true
            );
            return;
        }
        Intent intent = new Intent(activity, UpdateActivity.class);
        intent.putExtra("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
        activity.startActivity(intent);
    }
}
