package com.samp.mobile.launcher;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.samp.mobile.R;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.FullscreenHelper;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.UpdateChecker;
import com.samp.mobile.launcher.util.Util;

public class SplashActivity extends AppCompatActivity {

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private TextView mStatusText;
    private boolean mNavigated = false;
    private boolean mConfigResolved = false;

    private void installLauncherCrashHandler() {
        final android.content.Context appCtx = getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                java.io.File dir = appCtx.getExternalFilesDir(null);
                if (dir != null) {
                    java.io.File out = new java.io.File(dir, "launcher_crash.log");
                    boolean append = out.length() < 512L * 1024L;
                    try (java.io.FileWriter fw = new java.io.FileWriter(out, append)) {
                        fw.write("=== CRASH " + new java.util.Date() + " [" + thread.getName() + "] ===\n");
                        fw.write(android.util.Log.getStackTraceString(throwable) + "\n");
                    }
                }
            } catch (Throwable ignored) {
            }
            if (prev != null) {
                prev.uncaughtException(thread, throwable);
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        installLauncherCrashHandler();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        FullscreenHelper.apply(this);

        initFirstRunDefaults();
        ConfigValidator.validateConfigFiles(this);

        mStatusText = findViewById(R.id.textView2);
        TextView versionText = findViewById(R.id.splash_version);
        if (versionText != null) {
            versionText.setText("v" + Config.getCurrentVersionName(this) + " (" + Config.getCurrentVersionCode(this) + ")");
        }

        if (!Util.isNetworkConnected(this)) {
            setStatus("Нет интернета — офлайн режим");
            mHandler.postDelayed(this::openMain, 650);
            return;
        }

        setStatus("Проверка обновлений...");
        // Hard watchdog so Splash NEVER hangs infinitely on slow DNS / blocked raw.githubusercontent.com
        final Runnable watchdog = () -> {
            if (isFinishing() || isDestroyed() || mNavigated || mConfigResolved) {
                return;
            }
            mConfigResolved = true;
            setStatus("Запуск лаунчера...");
            mHandler.postDelayed(this::openMain, 250);
        };
        mHandler.postDelayed(watchdog, 6500);

        UpdateChecker.fetchRemoteConfig(this, success -> {
            if (isFinishing() || isDestroyed() || mNavigated || mConfigResolved) {
                return;
            }
            mConfigResolved = true;
            mHandler.removeCallbacks(watchdog);
            if (!success) {
                setStatus("Запуск лаунчера...");
                mHandler.postDelayed(this::openMain, 350);
                return;
            }

            if (Config.isAppUpdateAvailable(this)) {
                promptAppUpdate();
            } else {
                checkCacheAndProceed();
            }
        });
    }

    private void initFirstRunDefaults() {
        SharedPreferences prefs = getSharedPreferences("com.samp.mobile", MODE_PRIVATE);
        if (prefs.getBoolean("firstrun", true)) {
            SharedPreferenceCore sp = new SharedPreferenceCore();
            sp.setInt(getApplicationContext(), "FPS_LIMIT", 60);
            sp.setInt(getApplicationContext(), "MESSAGE_COUNT", 9);
            sp.setBoolean(getApplicationContext(), "ANDROID_KEYBOARD", true);
            sp.setBoolean(getApplicationContext(), "AIM", false);
            sp.setBoolean(getApplicationContext(), "MODIFIED_DATA", false);
            sp.setBoolean(getApplicationContext(), "AML", false);
            sp.setBoolean(getApplicationContext(), "CLEO", false);
            sp.setBoolean(getApplicationContext(), "MLOADER", false);
            sp.setInt(getApplicationContext(), "VERSION", 0);
            prefs.edit().putBoolean("firstrun", false).apply();
        }
    }

    private void promptAppUpdate() {
        setStatus("Доступно обновление v" + Config.sRemoteVersionName);
        String body = TextUtils.isEmpty(Config.sChangelog)
                ? "Вышла новая версия лаунчера GREEN CITY RP.\nРекомендуется обновиться перед входом на сервер."
                : Config.sChangelog;

        UpdateChecker.showObsidianDialog(
                this,
                "ОБНОВЛЕНИЕ",
                "Версия " + Config.sRemoteVersionName,
                body,
                "Обновить",
                () -> {
                    mNavigated = true;
                    Intent intent = new Intent(SplashActivity.this, UpdateActivity.class);
                    intent.putExtra("mode", UpdateActivity.UpdateMode.GameUpdate.name());
                    startActivity(intent);
                    finish();
                },
                Config.sForceUpdate ? null : "Позже",
                Config.sForceUpdate ? null : this::checkCacheAndProceed,
                !Config.sForceUpdate
        );
    }

    private void checkCacheAndProceed() {
        if (isFinishing() || isDestroyed() || mNavigated) {
            return;
        }
        if (Config.isCacheUpdateNeeded(this)) {
            boolean hasCache = Config.hasGameCache(this);
            boolean isDelta = hasCache && !TextUtils.isEmpty(Config.sCacheFilesUrl);
            String title = hasCache ? "Обновление кэша" : "Установка кэша";
            String sizeNote;
            if (isDelta) {
                sizeNote = Config.sCachePatchSizeMb > 0
                        ? "\nДокачка: ~" + Config.sCachePatchSizeMb + " МБ (только изменённые файлы)."
                        : "\nСкачаются только изменённые или отсутствующие файлы.";
            } else {
                sizeNote = Config.sCacheSizeMb > 0
                        ? "\nПримерный размер: ~" + Config.sCacheSizeMb + " МБ."
                        : "";
            }
            String body = (hasCache
                    ? "Доступны исправления игровых файлов GREEN CITY RP."
                    : "Игровой кэш не найден. Лаунчер автоматически скачает и распакует его.") + sizeNote;

            UpdateChecker.showObsidianDialog(
                    this,
                    "КЭШ ИГРЫ",
                    title,
                    body,
                    "Установить",
                    () -> {
                        mNavigated = true;
                        Intent intent = new Intent(SplashActivity.this, UpdateActivity.class);
                        intent.putExtra("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
                        startActivity(intent);
                        finish();
                    },
                    "Позже",
                    this::openMain,
                    true
            );
            return;
        }

        openMain();
    }

    private void openMain() {
        if (isFinishing() || isDestroyed() || mNavigated) {
            return;
        }
        mNavigated = true;
        startActivity(new Intent(SplashActivity.this, MainActivity.class));
        finish();
    }

    private void setStatus(String text) {
        if (mStatusText != null) {
            mStatusText.setText(text);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        FullscreenHelper.apply(this);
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
        mHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
