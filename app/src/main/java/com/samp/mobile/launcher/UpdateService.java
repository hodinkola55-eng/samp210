package com.samp.mobile.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.StatFs;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.samp.mobile.R;

import com.downloader.Error;
import com.downloader.OnDownloadListener;
import com.downloader.PRDownloader;
import com.downloader.PRDownloaderConfig;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.data.FilesData;
import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.UpdateChecker;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class UpdateService extends Service {

    public static final int MSG_START_APK_UPDATE = 1;
    public static final int MSG_START_CACHE_INSTALL = 2;
    public static final int MSG_PROGRESS = 10;
    public static final int MSG_DONE = 11;
    public static final int MSG_ERROR = 12;

    private static final int MAX_RETRIES = 3;
    private static final long MAX_ZIP_UNCOMPRESSED_BYTES = 6L * 1024L * 1024L * 1024L;
    private static final String NOTIF_CHANNEL_ID = "greencity_cache_updater";
    private static final int NOTIF_ID = 21001;
    private static final AtomicBoolean sPrDownloaderInited = new AtomicBoolean(false);

    private final Object mCancelWaitLock = new Object();
    private Messenger mMessenger;
    private volatile Messenger mActivityMessenger;
    private HandlerThread mWorkerThread;
    private IncomingHandler mInHandler;
    private volatile boolean mCancelled = false;
    private volatile int mActiveDownloadId = -1;
    private volatile boolean mIsForeground = false;
    private long mLastNotifUpdateMs = 0L;
    private int mGpuType = 2; // default ETC

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startUpdateForeground("Подготовка загрузки...");
        return START_NOT_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWorkerThread = new HandlerThread("GreenCityUpdater", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        mWorkerThread.start();
        if (sPrDownloaderInited.compareAndSet(false, true)) {
            PRDownloader.initialize(
                    getApplicationContext(),
                    PRDownloaderConfig.newBuilder()
                            .setDatabaseEnabled(true)
                            .setReadTimeout(30000)
                            .setConnectTimeout(30000)
                            .build()
            );
        }
        mInHandler = new IncomingHandler(mWorkerThread.getLooper());
        mMessenger = new Messenger(mInHandler);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mMessenger.getBinder();
    }

    @Override
    public void onDestroy() {
        mCancelled = true;
        mActivityMessenger = null;
        synchronized (mCancelWaitLock) {
            mCancelWaitLock.notifyAll();
        }
        int dlId = mActiveDownloadId;
        if (dlId != -1) {
            try {
                PRDownloader.cancel(dlId);
            } catch (Throwable t) {
                Log.w(Config.TAG, "PRDownloader.cancel failed in onDestroy", t);
            }
        }
        if (mWorkerThread != null) {
            mWorkerThread.quitSafely();
        }
        stopUpdateForeground();
        super.onDestroy();
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(NOTIF_CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        NOTIF_CHANNEL_ID,
                        "Загрузка кэша GREEN CITY RP",
                        NotificationManager.IMPORTANCE_LOW
                );
                ch.setSound(null, null);
                ch.enableVibration(false);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildForegroundNotification(String text, int percent, boolean indeterminate) {
        ensureNotificationChannel();
        Intent openIntent = new Intent(this, UpdateActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, piFlags);
        return new NotificationCompat.Builder(this, NOTIF_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("GREEN CITY RP")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(100, Math.max(0, Math.min(100, percent)), indeterminate)
                .setContentIntent(pi)
                .build();
    }

    private void startUpdateForeground(String text) {
        try {
            Notification n = buildForegroundNotification(text, 0, true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, n);
            }
            mIsForeground = true;
            mLastNotifUpdateMs = System.currentTimeMillis();
        } catch (Throwable t) {
            Log.w(Config.TAG, "startForeground failed", t);
        }
    }

    private void updateForegroundProgress(String text, int percent, boolean indeterminate) {
        if (!mIsForeground) return;
        long now = System.currentTimeMillis();
        if (!indeterminate && percent < 100 && now - mLastNotifUpdateMs < 400) {
            return;
        }
        mLastNotifUpdateMs = now;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIF_ID, buildForegroundNotification(text, percent, indeterminate));
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "notify failed", t);
        }
    }

    private void stopUpdateForeground() {
        if (!mIsForeground) return;
        mIsForeground = false;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "stopForeground failed", t);
        }
    }

    private class IncomingHandler extends Handler {
        IncomingHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(Message msg) {
            mActivityMessenger = msg.replyTo;
            mCancelled = false;
            mGpuType = msg.getData().getInt("gputype", 2);
            if (mGpuType <= 0) {
                mGpuType = 2;
            }
            if (msg.what == MSG_START_APK_UPDATE) {
                handleApkUpdate();
            } else if (msg.what == MSG_START_CACHE_INSTALL) {
                handleCacheInstall();
            }
        }
    }

    private void ensureRemoteConfigLoaded() {
        if (Config.sConfigLoaded) {
            return;
        }
        sendProgress(UpdateActivity.UpdateStatus.CheckUpdate, "Загрузка конфигурации...", 0, 0, 0, 0);
        String json = httpGetString(Config.cacheBust(Config.VERSION_URL));
        if (!TextUtils.isEmpty(json)) {
            UpdateChecker.parseVersionJson(json);
        }
    }

    private void handleApkUpdate() {
        startUpdateForeground("Загрузка обновления APK...");
        ensureRemoteConfigLoaded();
        if (mCancelled) return;

        if (TextUtils.isEmpty(Config.sApkUrl)) {
            sendError("Ссылка на обновление APK не задана в version.json.");
            return;
        }

        File root = getExternalFilesDir(null);
        if (root == null) {
            sendError("Нет доступа к хранилищу приложения.");
            return;
        }
        File dir = new File(root, "download");
        if (!dir.exists() && !dir.mkdirs()) {
            sendError("Не удалось создать папку download.");
            return;
        }
        File apkFile = new File(dir, "update.apk");
        if (apkFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            apkFile.delete();
        }

        String error = downloadWithRetry(
                Config.sApkUrl,
                dir.getAbsolutePath(),
                "update.apk",
                UpdateActivity.UpdateStatus.DownloadGame,
                "update.apk",
                MAX_RETRIES
        );
        if (mCancelled) return;
        if (error != null) {
            sendError("Ошибка загрузки APK: " + error);
            return;
        }
        if (!apkFile.exists() || apkFile.length() < 1024 * 1024) {
            sendError("Скачанный APK повреждён или пуст. Проверьте ссылку apk_url в version.json.");
            return;
        }

        Bundle data = new Bundle();
        data.putString("mode", UpdateActivity.UpdateMode.GameUpdate.name());
        data.putString("apkPath", apkFile.getAbsolutePath());
        sendMessageToActivity(MSG_DONE, data);
    }

    private void handleCacheInstall() {
        startUpdateForeground("Загрузка игрового кэша...");
        ensureRemoteConfigLoaded();
        if (mCancelled) return;

        File root = getExternalFilesDir(null);
        if (root == null) {
            sendError("Нет доступа к хранилищу приложения.");
            return;
        }

        // Prefer incremental manifest updater when available so players only download changed/missing files.
        if (!TextUtils.isEmpty(Config.sCacheFilesUrl)) {
            installCacheFromManifest(root, Config.sCacheFilesUrl, true);
        } else if (!TextUtils.isEmpty(Config.sCacheZipUrl)) {
            installCacheFromZip(root, Config.sCacheZipUrl, true);
        } else {
            sendError("Ссылка на кэш не указана в version.json (поле cache_files_url или cache_zip_url).");
        }
    }

    private boolean installCacheFromZip(File root, String zipUrl, boolean finishWhenDone) {
        // Check available free space before downloading (~3.3 GB needed for zip + unpacked cache)
        long requiredBytes = 3500L * 1048576L;
        if (Config.sCacheSizeMb > 0) {
            requiredBytes = Math.max(requiredBytes, (long) (Config.sCacheSizeMb * 3.8) * 1048576L);
        }
        try {
            StatFs stat = new StatFs(root.getAbsolutePath());
            long avail = stat.getAvailableBytes();
            if (avail < requiredBytes) {
                long needMb = requiredBytes / 1048576L;
                long availMb = avail / 1048576L;
                sendError("Недостаточно свободного места: нужно ~" + needMb + " МБ, свободно " + availMb + " МБ.");
                return false;
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "Free space check failed via StatFs", t);
        }

        File dir = new File(root, "download");
        if (!dir.exists() && !dir.mkdirs()) {
            sendError("Не удалось создать временную папку.");
            return false;
        }
        File zipFile = new File(dir, "cache.zip");
        if (zipFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            zipFile.delete();
        }

        String dlErr = downloadWithRetry(
                zipUrl,
                dir.getAbsolutePath(),
                "cache.zip",
                UpdateActivity.UpdateStatus.DownloadGameData,
                "cache.zip",
                MAX_RETRIES
        );
        if (mCancelled) return false;
        if (dlErr != null) {
            sendError("Ошибка загрузки кэша: " + dlErr);
            return false;
        }
        if (!zipFile.exists() || zipFile.length() < 1024) {
            sendError("Архив кэша пуст или повреждён. Проверьте прямую ссылку cache_zip_url.");
            return false;
        }

        try {
            extractZipSafely(zipFile, root);
        } catch (IOException e) {
            Log.e(Config.TAG, "Zip extract failed", e);
            sendError("Ошибка распаковки кэша: " + e.getMessage());
            return false;
        } finally {
            if (zipFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                zipFile.delete();
            }
        }

        if (mCancelled) return false;

        if (finishWhenDone) {
            ConfigValidator.validateConfigFiles(getApplicationContext());
            new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Config.sCacheVersion);
            Bundle data = new Bundle();
            data.putString("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
            sendMessageToActivity(MSG_DONE, data);
        }
        return true;
    }

    private void extractZipSafely(File zipFile, File destRoot) throws IOException {
        sendProgress(UpdateActivity.UpdateStatus.ExtractGameData, "Анализ архива...", 0, 100, 0, 1);
        String destCanonical = destRoot.getCanonicalPath();
        byte[] buffer = new byte[65536];

        try (ZipFile zf = new ZipFile(zipFile)) {
            int totalEntries = 0;
            long totalUncompressed = 0;
            String stripPrefix = detectStripPrefix(zf);

            Enumeration<? extends ZipEntry> countEnum = zf.entries();
            while (countEnum.hasMoreElements()) {
                ZipEntry e = countEnum.nextElement();
                if (!e.isDirectory()) {
                    totalEntries++;
                    if (e.getSize() > 0) {
                        totalUncompressed += e.getSize();
                        if (totalUncompressed > MAX_ZIP_UNCOMPRESSED_BYTES) {
                            throw new IOException("Архив слишком большой (лимит 6 ГБ)");
                        }
                    }
                }
            }
            if (totalEntries == 0) {
                throw new IOException("Архив пуст");
            }
            final long finalTotalBytes = totalUncompressed;

            int extracted = 0;
            long extractedBytes = 0;
            long lastNotify = 0;
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                if (mCancelled) return;
                ZipEntry entry = entries.nextElement();
                String relName = normalizeZipName(entry.getName(), stripPrefix);
                if (TextUtils.isEmpty(relName)) {
                    continue;
                }

                // Skip overwriting player config & logs
                String lower = relName.toLowerCase();
                File outFile = new File(destRoot, relName);
                String outCanonical = outFile.getCanonicalPath();
                if (!outCanonical.startsWith(destCanonical + File.separator) && !outCanonical.equals(destCanonical)) {
                    throw new IOException("Небезопасный путь в архиве: " + relName);
                }

                if (entry.isDirectory()) {
                    if (!outFile.exists() && !outFile.mkdirs()) {
                        Log.w(Config.TAG, "Could not create dir: " + outFile);
                    }
                    continue;
                }

                if ((lower.endsWith("samp/settings.ini") || lower.endsWith("gta_sa.set")) && outFile.exists()) {
                    extracted++;
                    if (entry.getSize() > 0) extractedBytes += entry.getSize();
                    continue;
                }
                if (lower.endsWith("samp_log.txt") || lower.endsWith("svlog.txt")
                        || lower.endsWith("native_crash.txt") || lower.endsWith("java_crash.txt")) {
                    extracted++;
                    if (entry.getSize() > 0) extractedBytes += entry.getSize();
                    continue;
                }

                File parent = outFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }

                try (InputStream is = new BufferedInputStream(zf.getInputStream(entry));
                     FileOutputStream fos = new FileOutputStream(outFile);
                     BufferedOutputStream bos = new BufferedOutputStream(fos, buffer.length)) {
                    int read;
                    while ((read = is.read(buffer)) != -1) {
                        if (mCancelled) return;
                        bos.write(buffer, 0, read);
                        extractedBytes += read;
                        if (extractedBytes > MAX_ZIP_UNCOMPRESSED_BYTES) {
                            throw new IOException("Превышен лимит распакованных данных (6 ГБ)");
                        }
                        long now = System.currentTimeMillis();
                        if (finalTotalBytes > 0 && now - lastNotify > 120) {
                            lastNotify = now;
                            sendProgress(
                                    UpdateActivity.UpdateStatus.ExtractGameData,
                                    outFile.getName(),
                                    extractedBytes,
                                    finalTotalBytes,
                                    extracted + 1,
                                    totalEntries
                            );
                        }
                    }
                    bos.flush();
                }

                extracted++;
                long now = System.currentTimeMillis();
                if (now - lastNotify > 120 || extracted == totalEntries) {
                    lastNotify = now;
                    sendProgress(
                            UpdateActivity.UpdateStatus.ExtractGameData,
                            outFile.getName(),
                            finalTotalBytes > 0 ? extractedBytes : extracted,
                            finalTotalBytes > 0 ? finalTotalBytes : totalEntries,
                            extracted,
                            totalEntries
                    );
                }
            }
        }
    }

    private String detectStripPrefix(ZipFile zf) {
        Set<String> topDirs = new HashSet<>();
        boolean hasRootFile = false;
        boolean hasFilesPrefix = true;
        String pkgPrefix = "com.samp.mobile/files/";
        boolean hasPkgPrefix = true;

        Enumeration<? extends ZipEntry> entries = zf.entries();
        int count = 0;
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            if (e.isDirectory()) continue;
            String n = e.getName().replace('\\', '/');
            while (n.startsWith("/")) n = n.substring(1);
            if (n.isEmpty()) continue;
            count++;

            if (!n.startsWith("files/")) hasFilesPrefix = false;
            if (!n.startsWith(pkgPrefix)) hasPkgPrefix = false;

            int slash = n.indexOf('/');
            if (slash < 0) {
                hasRootFile = true;
            } else {
                topDirs.add(n.substring(0, slash + 1));
            }
        }
        if (count == 0) return "";
        if (hasPkgPrefix) return pkgPrefix;
        if (hasFilesPrefix) return "files/";
        if (!hasRootFile && topDirs.size() == 1) {
            String onlyDir = topDirs.iterator().next();
            String lower = onlyDir.toLowerCase();
            // Strip wrapper dir if it's not one of GTA's real top-level dirs
            if (!lower.equals("texdb/") && !lower.equals("data/") && !lower.equals("samp/")
                    && !lower.equals("anim/") && !lower.equals("audio/") && !lower.equals("models/")
                    && !lower.equals("text/") && !lower.equals("textures/")) {
                return onlyDir;
            }
        }
        return "";
    }

    private String normalizeZipName(String raw, String stripPrefix) {
        String n = raw.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        if (!stripPrefix.isEmpty() && n.startsWith(stripPrefix)) {
            n = n.substring(stripPrefix.length());
        }
        return n;
    }

    private String fetchManifestJson(String manifestUrl) {
        // Always fetch directly via raw/CDN URL to avoid api.github.com 60 req/hr IP rate limit.
        return httpGetString(Config.cacheBust(manifestUrl));
    }

    private boolean isSkippedUserFile(String relPath) {
        String lower = relPath.toLowerCase();
        String name = lower.contains("/") ? lower.substring(lower.lastIndexOf('/') + 1) : lower;
        return name.equals("samp_log.txt") || name.equals("svlog.txt")
                || name.equals("native_crash.txt") || name.equals("java_crash.txt")
                || name.equals("gtasatelem.set") || name.equals("gtasamp10.b")
                || name.equals(".htaccess") || name.equals("gta_sa.set")
                || name.equals("settings.ini") || name.equals("cache_index.json")
                || name.equals("crash_log.log");
    }

    private String computeFileCrc32Hex(File file) throws IOException {
        CRC32 crc = new CRC32();
        byte[] buf = new byte[65536];
        try (FileInputStream fis = new FileInputStream(file)) {
            int r;
            while ((r = fis.read(buf)) != -1) {
                if (mCancelled) return "";
                crc.update(buf, 0, r);
            }
        }
        return String.format(java.util.Locale.US, "%08x", crc.getValue());
    }

    private Map<String, String> loadLocalCacheIndex(File root) {
        Map<String, String> idx = new HashMap<>();
        File f = new File(root, "cache_index.json");
        if (!f.exists()) return idx;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            JSONObject obj = new JSONObject(sb.toString());
            Iterator<String> it = obj.keys();
            while (it.hasNext()) {
                String k = it.next();
                idx.put(k, obj.optString(k, ""));
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "Failed reading cache_index.json", t);
        }
        return idx;
    }

    private void saveLocalCacheIndex(File root, Map<String, String> idx) {
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, String> e : idx.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
            File out = new File(root, "cache_index.json");
            File tmp = new File(root, "cache_index.json.tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            if (out.exists()) //noinspection ResultOfMethodCallIgnored
                out.delete();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(out);
        } catch (Throwable t) {
            Log.w(Config.TAG, "Failed saving cache_index.json", t);
        }
    }

    private void installCacheFromManifest(File root, String manifestUrl, boolean allowZipFallback) {
        sendProgress(UpdateActivity.UpdateStatus.CheckFiles, "Загрузка манифеста кэша...", 0, 0, 0, 0);
        String body = fetchManifestJson(manifestUrl);
        if (TextUtils.isEmpty(body)) {
            if (allowZipFallback && !TextUtils.isEmpty(Config.sCacheZipUrl) && !new File(root, "texdb/gta3.img").exists()) {
                installCacheFromZip(root, Config.sCacheZipUrl, true);
                return;
            }
            sendError("Не удалось загрузить манифест кэша.");
            return;
        }

        int manifestVersion = Config.sCacheVersion;
        String fullZipUrl = Config.sCacheZipUrl;
        String baseUrl = Config.sCacheBaseUrl;
        JSONArray arr;
        try {
            JSONObject obj = new JSONObject(body);
            manifestVersion = obj.optInt("version", Config.sCacheVersion);
            String mZip = obj.optString("full_zip_url", "").trim();
            if (!TextUtils.isEmpty(mZip)) fullZipUrl = mZip;
            String mBase = obj.optString("base_url", "").trim();
            if (!TextUtils.isEmpty(mBase)) baseUrl = mBase;
            arr = obj.getJSONArray("files");
        } catch (Exception e) {
            Log.e(Config.TAG, "Manifest parse error", e);
            sendError("Ошибка чтения манифеста кэша: " + e.getMessage());
            return;
        }

        if (!TextUtils.isEmpty(baseUrl) && !baseUrl.endsWith("/")) {
            baseUrl += "/";
        }

        // Fresh install path: if core archive is missing, grab full cache.zip ONCE, then apply delta patches on top.
        File coreImg = new File(root, "texdb/gta3.img");
        if (allowZipFallback && (!coreImg.exists() || coreImg.length() < 10_000_000L) && !TextUtils.isEmpty(fullZipUrl)) {
            if (!installCacheFromZip(root, fullZipUrl, false)) {
                return;
            }
            installCacheFromManifest(root, manifestUrl, false);
            return;
        }

        Map<String, String> localIndex = loadLocalCacheIndex(root);
        ArrayList<FilesData> toDownload = new ArrayList<>();
        ArrayList<String> missingWithoutUrl = new ArrayList<>();
        long totalBytes = 0;
        int totalEntries = arr.length();
        long lastNotify = 0;
        String rootCanonical;
        try {
            rootCanonical = root.getCanonicalPath();
        } catch (IOException e) {
            sendError("Ошибка доступа к папке кэша.");
            return;
        }

        for (int i = 0; i < totalEntries; i++) {
            if (mCancelled) return;
            JSONObject item = arr.optJSONObject(i);
            if (item == null) continue;

            String relPath = item.optString("path", "").replace('\\', '/');
            while (relPath.startsWith("/")) relPath = relPath.substring(1);
            if (TextUtils.isEmpty(relPath) || relPath.contains("..")) continue;
            if (isSkippedUserFile(relPath)) continue;

            // Optional explicit GPU tag (only skip when manifest explicitly marks texture format).
            String gpuTag = item.optString("gpu", "").trim().toLowerCase();
            if (!gpuTag.isEmpty()) {
                if (gpuTag.equals("dxt") && mGpuType != 1) continue;
                if (gpuTag.equals("etc") && mGpuType != 2) continue;
                if (gpuTag.equals("pvr") && mGpuType != 3) continue;
            }

            long size = item.optLong("size", 0);
            String crc32 = item.optString("crc32", "").trim().toLowerCase();
            String name = item.optString("name", "");
            String url = item.optString("url", "").trim();

            File local = new File(root, relPath);
            try {
                String outCanonical = local.getCanonicalPath();
                if (!outCanonical.startsWith(rootCanonical + File.separator)) continue;
            } catch (IOException ignored) {
                continue;
            }

            long now = System.currentTimeMillis();
            if (now - lastNotify > 120 || i == totalEntries - 1) {
                lastNotify = now;
                sendProgress(UpdateActivity.UpdateStatus.CheckFiles, local.getName(), i + 1, totalEntries, i + 1, totalEntries);
            }

            boolean needsUpdate = false;
            if (!local.exists()) {
                needsUpdate = true;
            } else if (size > 0 && local.length() != size) {
                needsUpdate = true;
            } else if (!crc32.isEmpty()) {
                String fastKey = local.length() + ":" + local.lastModified() + ":" + crc32;
                String cached = localIndex.get(relPath);
                if (!fastKey.equals(cached)) {
                    try {
                        String actualCrc = computeFileCrc32Hex(local);
                        if (mCancelled) return;
                        if (crc32.equals(actualCrc)) {
                            localIndex.put(relPath, fastKey);
                        } else {
                            needsUpdate = true;
                        }
                    } catch (IOException e) {
                        needsUpdate = true;
                    }
                }
            }

            if (needsUpdate) {
                if (TextUtils.isEmpty(url) && !TextUtils.isEmpty(baseUrl)) {
                    url = baseUrl + relPath;
                }
                if (TextUtils.isEmpty(url)) {
                    missingWithoutUrl.add(relPath);
                    continue;
                }
                toDownload.add(new FilesData(
                        TextUtils.isEmpty(name) ? local.getName() : name,
                        size,
                        relPath,
                        url,
                        crc32
                ));
                totalBytes += Math.max(size, 0);
            }
        }

        if (!missingWithoutUrl.isEmpty() && allowZipFallback && !TextUtils.isEmpty(fullZipUrl)) {
            Log.w(Config.TAG, "Missing " + missingWithoutUrl.size() + " base files without patch URLs; restoring base cache.zip");
            if (!installCacheFromZip(root, fullZipUrl, false)) {
                return;
            }
            installCacheFromManifest(root, manifestUrl, false);
            return;
        }

        if (toDownload.isEmpty()) {
            saveLocalCacheIndex(root, localIndex);
            ConfigValidator.validateConfigFiles(getApplicationContext());
            new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Math.max(Config.sCacheVersion, manifestVersion));
            Bundle data = new Bundle();
            data.putString("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
            sendMessageToActivity(MSG_DONE, data);
            return;
        }

        long completedBytes = 0;
        for (int i = 0; i < toDownload.size(); i++) {
            if (mCancelled) return;
            FilesData fd = toDownload.get(i);
            File target = new File(root, fd.getPath());
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            String tmpName = target.getName() + ".gctmp";
            File tmpFile = new File(parent != null ? parent : root, tmpName);
            if (tmpFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
            }

            final long baseCompleted = completedBytes;
            final long finalTotal = totalBytes;
            final int fileIdx = i + 1;
            final int fileCount = toDownload.size();

            String err = downloadSingleWithCallback(
                    fd.getUrl(),
                    parent != null ? parent.getAbsolutePath() : root.getAbsolutePath(),
                    tmpName,
                    MAX_RETRIES,
                    (cur, tot) -> sendProgress(
                            UpdateActivity.UpdateStatus.DownloadGameData,
                            fd.getName(),
                            baseCompleted + cur,
                            finalTotal > 0 ? finalTotal : tot,
                            fileIdx,
                            fileCount
                    )
            );
            if (mCancelled) {
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                return;
            }
            if (err != null) {
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                sendError("Не удалось скачать " + fd.getName() + ": " + err);
                return;
            }
            if (fd.getSize() > 0 && tmpFile.length() != fd.getSize()) {
                //noinspection ResultOfMethodCallIgnored
                tmpFile.delete();
                sendError("Размер файла не совпал: " + fd.getName());
                return;
            }
            if (!fd.getCrc32().isEmpty()) {
                try {
                    String dlCrc = computeFileCrc32Hex(tmpFile);
                    if (!fd.getCrc32().equals(dlCrc)) {
                        //noinspection ResultOfMethodCallIgnored
                        tmpFile.delete();
                        sendError("Контрольная сумма не совпала: " + fd.getName());
                        return;
                    }
                } catch (IOException e) {
                    //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                    sendError("Ошибка проверки файла " + fd.getName());
                    return;
                }
            }
            if (target.exists() && !target.delete()) {
                Log.w(Config.TAG, "Could not remove old file before replace: " + target);
            }
            if (!tmpFile.renameTo(target)) {
                sendError("Не удалось сохранить файл " + fd.getName());
                return;
            }
            if (!fd.getCrc32().isEmpty()) {
                localIndex.put(fd.getPath(), target.length() + ":" + target.lastModified() + ":" + fd.getCrc32());
            }
            completedBytes += fd.getSize() > 0 ? fd.getSize() : target.length();
        }

        saveLocalCacheIndex(root, localIndex);
        ConfigValidator.validateConfigFiles(getApplicationContext());
        new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Math.max(Config.sCacheVersion, manifestVersion));
        Bundle data = new Bundle();
        data.putString("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
        sendMessageToActivity(MSG_DONE, data);
    }

    private interface ByteProgress {
        void onProgress(long current, long total);
    }

    private String downloadWithRetry(
            String url,
            String dirPath,
            String fileName,
            UpdateActivity.UpdateStatus status,
            String displayName,
            int maxRetries
    ) {
        return downloadSingleWithCallback(
                url,
                dirPath,
                fileName,
                maxRetries,
                (cur, tot) -> sendProgress(status, displayName, cur, tot, 1, 1)
        );
    }

    private String downloadSingleWithCallback(
            String url,
            String dirPath,
            String fileName,
            int maxRetries,
            ByteProgress progressCb
    ) {
        String lastError = "неизвестная ошибка";
        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            if (mCancelled) return "отменено";
            CountDownLatch latch = new CountDownLatch(1);
            AtomicBoolean ok = new AtomicBoolean(false);
            AtomicReference<String> errRef = new AtomicReference<>("ошибка сети");
            final long[] lastEmit = {0L};

            int dlId = PRDownloader.download(url, dirPath, fileName)
                    .build()
                    .setOnProgressListener(progress -> {
                        long now = System.currentTimeMillis();
                        if (now - lastEmit[0] > 100 || (progress.totalBytes > 0 && progress.currentBytes == progress.totalBytes)) {
                            lastEmit[0] = now;
                            if (progressCb != null) {
                                progressCb.onProgress(progress.currentBytes, progress.totalBytes);
                            }
                        }
                    })
                    .start(new OnDownloadListener() {
                        @Override
                        public void onDownloadComplete() {
                            ok.set(true);
                            latch.countDown();
                        }

                        @Override
                        public void onError(Error error) {
                            String detail;
                            if (error.isServerError()) {
                                detail = "ошибка сервера HTTP " + error.getResponseCode();
                            } else if (error.isConnectionError()) {
                                detail = "нет соединения";
                            } else {
                                detail = "ошибка загрузки";
                            }
                            errRef.set(detail);
                            latch.countDown();
                        }
                    });
            mActiveDownloadId = dlId;
            if (mCancelled) {
                try {
                    PRDownloader.cancel(dlId);
                } catch (Throwable t) {
                    Log.w(Config.TAG, "PRDownloader.cancel failed after start", t);
                }
                mActiveDownloadId = -1;
                return "отменено";
            }

            try {
                latch.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return "прервано";
            } finally {
                mActiveDownloadId = -1;
            }

            if (ok.get()) {
                return null;
            }
            lastError = errRef.get();
            Log.w(Config.TAG, "Download attempt " + attempt + " failed for " + fileName + ": " + lastError);
            if (attempt < maxRetries && !mCancelled) {
                synchronized (mCancelWaitLock) {
                    if (mCancelled) {
                        return "отменено";
                    }
                    try {
                        mCancelWaitLock.wait(1500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "прервано";
                    }
                }
            }
        }
        return lastError;
    }

    private String httpGetString(String urlStr) {
        return httpGetStringWithHeaders(urlStr, null);
    }

    private String httpGetStringWithHeaders(String urlStr, String acceptHeader) {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setUseCaches(false);
            if (!TextUtils.isEmpty(acceptHeader)) {
                conn.setRequestProperty("Accept", acceptHeader);
            }
            conn.connect();
            if (conn.getResponseCode() >= 400) {
                return null;
            }
            reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            Log.w(Config.TAG, "httpGetString failed: " + urlStr, e);
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (IOException ignored) {}
            }
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private void sendProgress(
            UpdateActivity.UpdateStatus status,
            String filename,
            long current,
            long total,
            long currentFile,
            long totalFiles
    ) {
        String label = !TextUtils.isEmpty(filename) ? filename : "Загрузка...";
        if (total > 0) {
            int pct = (int) Math.max(0L, Math.min(100L, (current * 100L) / total));
            updateForegroundProgress(label + " (" + pct + "%)", pct, false);
        } else {
            updateForegroundProgress(label, 0, true);
        }
        Bundle b = new Bundle();
        b.putString("status", status.name());
        b.putString("filename", filename != null ? filename : "");
        b.putLong("current", Math.max(0, current));
        b.putLong("total", Math.max(0, total));
        b.putLong("currentfile", currentFile);
        b.putLong("totalfiles", totalFiles);
        sendMessageToActivity(MSG_PROGRESS, b);
    }

    private void sendError(String message) {
        stopUpdateForeground();
        Bundle b = new Bundle();
        b.putString("error", message);
        sendMessageToActivity(MSG_ERROR, b);
        stopSelf();
    }

    private void sendMessageToActivity(int what, Bundle data) {
        if (what == MSG_DONE) {
            stopUpdateForeground();
        }
        Messenger target = mActivityMessenger;
        if (target == null) {
            if (what == MSG_DONE) stopSelf();
            return;
        }
        Message msg = Message.obtain(null, what);
        msg.setData(data);
        try {
            target.send(msg);
        } catch (RemoteException e) {
            Log.w(Config.TAG, "Failed sending message to UpdateActivity", e);
        }
        if (what == MSG_DONE) {
            stopSelf();
        }
    }
}
