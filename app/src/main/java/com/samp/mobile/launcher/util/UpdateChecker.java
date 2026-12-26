package com.samp.mobile.launcher.util;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.android.volley.DefaultRetryPolicy;
import com.android.volley.NetworkResponse;
import com.android.volley.Request;
import com.android.volley.RequestQueue;
import com.android.volley.Response;
import com.android.volley.toolbox.HttpHeaderParser;
import com.android.volley.toolbox.StringRequest;
import com.android.volley.toolbox.Volley;
import com.samp.mobile.R;
import com.samp.mobile.launcher.UpdateActivity;
import com.samp.mobile.launcher.config.Config;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

public class UpdateChecker {

    public interface Callback {
        void onResult(boolean success);
    }

    private static RequestQueue sQueue;

    private static RequestQueue getQueue(Context ctx) {
        if (sQueue == null) {
            sQueue = Volley.newRequestQueue(ctx.getApplicationContext());
        }
        return sQueue;
    }

    public static void fetchRemoteConfig(Context context, Callback callback) {
        // Use direct GitHub raw URL (no api.github.com 60 req/hr unauthenticated IP rate limit).
        fetchFromUrl(context, Config.cacheBust(Config.VERSION_URL), false, callback);
    }

    private static void fetchFromUrl(Context context, String url, boolean isGitHubApi, Callback callback) {
        StringRequest req = new StringRequest(
                Request.Method.GET,
                url,
                response -> {
                    boolean ok = parseVersionJson(response);
                    if (callback != null) {
                        callback.onResult(ok);
                    }
                },
                error -> {
                    Log.w(Config.TAG, "version.json fetch failed (" + url + "): " + error);
                    if (callback != null) {
                        callback.onResult(false);
                    }
                }
        ) {
            @Override
            public java.util.Map<String, String> getHeaders() {
                java.util.Map<String, String> headers = new java.util.HashMap<>();
                headers.put("Cache-Control", "no-cache, no-store, must-revalidate");
                headers.put("Pragma", "no-cache");
                if (isGitHubApi) {
                    headers.put("Accept", "application/vnd.github.raw+json");
                }
                return headers;
            }

            @Override
            protected Response<String> parseNetworkResponse(NetworkResponse response) {
                String utf8 = new String(response.data, StandardCharsets.UTF_8);
                return Response.success(utf8, null);
            }
        };
        req.setShouldCache(false);
        req.setRetryPolicy(new DefaultRetryPolicy(7000, 1, 1.0f));
        getQueue(context).add(req);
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
