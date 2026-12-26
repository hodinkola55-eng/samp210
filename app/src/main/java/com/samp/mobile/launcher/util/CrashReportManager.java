package com.samp.mobile.launcher.util;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.samp.mobile.launcher.config.Config;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Safe consent-based crash reporter for Green City RP.
 * Security note: NEVER embeds a GitHub Personal Access Token inside the APK.
 * - If version.json sets "crash_report_url" (e.g., a Cloudflare Worker relay holding GITHUB_TOKEN in secrets),
 *   posts sanitized JSON over HTTPS straight to that relay (which creates a GitHub Issue).
 * - Otherwise offers 1-tap GitHub Issue pre-filled URL (clipboard + browser) OR FileProvider share (e.g., Telegram).
 */
public final class CrashReportManager {
    private static final String TAG = "CrashReportManager";
    private static final String PREFS = "gc_crash_reporter";
    private static final String KEY_LAST_HASH = "last_crash_hash";
    private static final String CRASH_DIR = "crash_logs";
    private static final String JAVA_CRASH_FILE = "java_crash.txt";
    private static final int MAX_LOG_CHARS = 5500;
    private static final Pattern IPV4_PATTERN = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");

    private static volatile boolean sHandlerInstalled = false;
    private static volatile boolean sPromptedThisSession = false;
    private static final ExecutorService sExec = Executors.newSingleThreadExecutor();

    private CrashReportManager() {}

    public static void installUncaughtHandler(Context context) {
        if (sHandlerInstalled || context == null) return;
        final Context appCtx = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                writeJavaCrash(appCtx, thread, throwable);
            } catch (Throwable ignored) {
                Log.w(TAG, "Failed persisting Java crash");
            }
            if (prev != null) {
                prev.uncaughtException(thread, throwable);
            }
        });
        sHandlerInstalled = true;
    }

    private static void writeJavaCrash(Context ctx, Thread thread, Throwable t) {
        File dir = new File(ctx.getCacheDir(), CRASH_DIR);
        if (!dir.exists() && !dir.mkdirs()) return;
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        String body = "=== JAVA CRASH ===\n"
                + "Time: " + ts + "\n"
                + "Thread: " + (thread != null ? thread.getName() : "unknown") + "\n"
                + "App: " + Config.getCurrentVersionName(ctx) + " (" + Config.getCurrentVersionCode(ctx) + ")\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + " / SDK " + Build.VERSION.SDK_INT + ")\n\n"
                + sw.toString();
        File out = new File(dir, JAVA_CRASH_FILE);
        try (FileOutputStream fos = new FileOutputStream(out, false)) {
            fos.write(truncate(sanitize(body), MAX_LOG_CHARS).getBytes(StandardCharsets.UTF_8));
        } catch (Throwable e) {
            Log.w(TAG, "writeJavaCrash failed", e);
        }
    }

    public static void checkAndPrompt(Activity activity) {
        if (activity == null || sPromptedThisSession) return;
        sPromptedThisSession = true;
        final Context appCtx = activity.getApplicationContext();
        sExec.execute(() -> {
            CrashEntry entry = findLatestCrash(appCtx);
            if (entry == null) return;
            SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String last = sp.getString(KEY_LAST_HASH, "");
            if (entry.hash.equals(last)) return;
            activity.runOnUiThread(() -> showConsentDialog(activity, entry));
        });
    }

    private static class CrashEntry {
        final String kind;
        final String hash;
        final String text;
        final File javaFileToDelete;

        CrashEntry(String kind, String hash, String text, File javaFileToDelete) {
            this.kind = kind;
            this.hash = hash;
            this.text = text;
            this.javaFileToDelete = javaFileToDelete;
        }
    }

    private static CrashEntry findLatestCrash(Context ctx) {
        try {
            File javaCrash = new File(new File(ctx.getCacheDir(), CRASH_DIR), JAVA_CRASH_FILE);
            if (javaCrash.exists() && javaCrash.length() > 16) {
                String raw = readTail(javaCrash, MAX_LOG_CHARS);
                if (!TextUtils.isEmpty(raw)) {
                    String clean = sanitize(raw);
                    return new CrashEntry("Java", sha256(clean), clean, javaCrash);
                }
            }
            File ext = ctx.getExternalFilesDir(null);
            if (ext != null) {
                File[] extJavaCandidates = {
                        new File(new File(ext, "logs"), JAVA_CRASH_FILE),
                        new File(ext, JAVA_CRASH_FILE)
                };
                for (File cand : extJavaCandidates) {
                    if (cand.exists() && cand.length() > 32) {
                        String tail = readTail(cand, 10000);
                        int idx = tail.lastIndexOf("=== JAVA CRASH ===");
                        if (idx >= 0) {
                            String block = tail.substring(idx);
                            String header = "App: " + Config.getCurrentVersionName(ctx) + " (" + Config.getCurrentVersionCode(ctx) + ")\n"
                                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + " / SDK " + Build.VERSION.SDK_INT + ")\n\n";
                            String clean = truncate(sanitize(header + block), MAX_LOG_CHARS);
                            return new CrashEntry("Java", sha256(block), clean, null);
                        }
                    }
                }
                File sampLog = new File(ext, "samp_log.txt");
                if (sampLog.exists() && sampLog.length() > 32) {
                    String tail = readTail(sampLog, 14000);
                    int idx = tail.lastIndexOf("=== CRASH ===");
                    if (idx >= 0) {
                        String block = tail.substring(idx);
                        String header = "App: " + Config.getCurrentVersionName(ctx) + " (" + Config.getCurrentVersionCode(ctx) + ")\n"
                                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + " / SDK " + Build.VERSION.SDK_INT + ")\n\n";
                        String clean = truncate(sanitize(header + block), MAX_LOG_CHARS);
                        return new CrashEntry("Native", sha256(block), clean, null);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "findLatestCrash error", t);
        }
        return null;
    }

    private static void showConsentDialog(Activity activity, CrashEntry entry) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        String endpoint = Config.sCrashReportUrl;
        boolean hasRelay = !TextUtils.isEmpty(endpoint) && endpoint.startsWith("https://");
        String desc = "Тип: " + entry.kind + " · Версия " + Config.getCurrentVersionName(activity) + "\n"
                + (hasRelay
                    ? "Отправить обезличенный лог разработчикам автоматически?"
                    : "Откройте готовый отчёт для GitHub (лог скопируется в буфер) или поделитесь файлом в Telegram.");
        UpdateChecker.showObsidianDialog(
                activity,
                "ОБНАРУЖЕН ВЫЛЕТ",
                "Отправить лог разработчикам?",
                desc,
                hasRelay ? "Отправить" : "GitHub / Поделиться",
                () -> {
                    markHandled(activity, entry);
                    if (hasRelay) {
                        uploadToRelay(activity, endpoint, entry);
                    } else {
                        showSendMethodDialog(activity, entry);
                    }
                },
                "Пропустить",
                () -> markHandled(activity, entry),
                false
        );
    }

    private static void showSendMethodDialog(Activity activity, CrashEntry entry) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        copyToClipboard(activity, entry.text);
        UpdateChecker.showObsidianDialog(
                activity,
                "ВЫБОР ОТПРАВКИ",
                "Лог скопирован в буфер",
                "Отправить через GitHub Issues (нужен аккаунт) или поделиться файлом .txt в Telegram / мессенджер?",
                "GitHub Issues",
                () -> openGitHubIssue(activity, entry),
                "Поделиться .txt",
                () -> shareLogFile(activity, entry.text),
                false
        );
    }

    private static void uploadToRelay(Activity activity, String endpoint, CrashEntry entry) {
        Toast.makeText(activity, "Отправляем лог...", Toast.LENGTH_SHORT).show();
        sExec.execute(() -> {
            HttpURLConnection conn = null;
            boolean ok = false;
            try {
                JSONObject payload = new JSONObject();
                String vName = Config.getCurrentVersionName(activity);
                int vCode = Config.getCurrentVersionCode(activity);
                payload.put("title", "[Crash][" + entry.kind + "] v" + vName + " (" + vCode + ")");
                payload.put("kind", entry.kind);
                payload.put("versionName", vName);
                payload.put("versionCode", vCode);
                payload.put("device", Build.MANUFACTURER + " " + Build.MODEL);
                payload.put("android", Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
                payload.put("hash", entry.hash);
                payload.put("log", entry.text);

                byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
                URL url = new URL(endpoint);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(10000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body);
                }
                int code = conn.getResponseCode();
                ok = (code >= 200 && code < 300);
            } catch (Throwable t) {
                Log.w(TAG, "Relay crash upload failed", t);
            } finally {
                if (conn != null) conn.disconnect();
            }
            final boolean sent = ok;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (sent) {
                    Toast.makeText(activity, "Спасибо! Отчёт о вылете отправлен.", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(activity, "Не удалось отправить автоматически — выберите ручную отправку.", Toast.LENGTH_LONG).show();
                    showSendMethodDialog(activity, entry);
                }
            });
        });
    }

    private static void openGitHubIssue(Activity activity, CrashEntry entry) {
        try {
            String title = "[Crash][" + entry.kind + "] v" + Config.getCurrentVersionName(activity) + " (" + Build.MANUFACTURER + " " + Build.MODEL + ")";
            // Keep query URL compact so mobile browsers never truncate badly; full text is also copied to clipboard.
            String shortBody = truncate(entry.text, 1600);
            String body = "### Краш-отчёт Green City RP\n```\n" + shortBody + "\n```\n_(Полный лог также скопирован в буфер обмена)_";
            String url = Config.GITHUB_ISSUES_NEW_URL
                    + "?labels=crash-report"
                    + "&title=" + URLEncoder.encode(title, "UTF-8")
                    + "&body=" + URLEncoder.encode(body, "UTF-8");
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            Toast.makeText(activity, "Лог в буфере — нажмите Submit new issue.", Toast.LENGTH_LONG).show();
        } catch (Throwable t) {
            Log.w(TAG, "openGitHubIssue failed", t);
            shareLogFile(activity, entry.text);
        }
    }

    public static void shareLogFile(Activity activity, String text) {
        try {
            File dir = new File(activity.getCacheDir(), CRASH_DIR);
            if (!dir.exists()) dir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File f = new File(dir, "gc_crash_" + ts + ".txt");
            try (FileOutputStream fos = new FileOutputStream(f, false)) {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".provider", f);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "GREEN CITY RP Crash Log v" + Config.getCurrentVersionName(activity));
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, "Отправить лог вылета"));
        } catch (Throwable t) {
            Log.w(TAG, "shareLogFile failed", t);
            Toast.makeText(activity, "Не удалось поделиться файлом лога.", Toast.LENGTH_SHORT).show();
        }
    }

    private static void markHandled(Context ctx, CrashEntry entry) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_HASH, entry.hash)
                .apply();
        if (entry.javaFileToDelete != null && entry.javaFileToDelete.exists()) {
            //noinspection ResultOfMethodCallIgnored
            entry.javaFileToDelete.delete();
        }
    }

    private static void copyToClipboard(Context ctx, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("GC Crash Log", text));
        } catch (Throwable ignored) {}
    }

    private static String readTail(File file, int maxBytes) throws Exception {
        long len = file.length();
        long skip = Math.max(0L, len - maxBytes);
        try (FileInputStream fis = new FileInputStream(file)) {
            if (skip > 0) {
                long remaining = skip;
                while (remaining > 0) {
                    long s = fis.skip(remaining);
                    if (s <= 0) break;
                    remaining -= s;
                }
            }
            BufferedReader br = new BufferedReader(new InputStreamReader(fis, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        }
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        return IPV4_PATTERN.matcher(s).replaceAll("[ip]");
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) return s == null ? "" : s;
        return s.substring(0, max) + "\n...[truncated]";
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(16, dig.length); i++) {
                sb.append(String.format(Locale.US, "%02x", dig[i]));
            }
            return sb.toString();
        } catch (Throwable t) {
            return String.valueOf(s.hashCode());
        }
    }
}
