package com.samp.mobile.launcher;

import android.app.Service;
import android.content.Intent;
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
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class UpdateService extends Service {

    public static final int MSG_START_APK_UPDATE = 1;
    public static final int MSG_START_CACHE_INSTALL = 2;
    public static final int MSG_PROGRESS = 10;
    public static final int MSG_DONE = 11;
    public static final int MSG_ERROR = 12;

    private static final int MAX_RETRIES = 3;

    private Messenger mMessenger;
    private volatile Messenger mActivityMessenger;
    private HandlerThread mWorkerThread;
    private IncomingHandler mInHandler;
    private volatile boolean mCancelled = false;
    private volatile int mActiveDownloadId = -1;
    private int mGpuType = 2; // default ETC

    @Override
    public void onCreate() {
        super.onCreate();
        mWorkerThread = new HandlerThread("GreenCityUpdater", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        mWorkerThread.start();
        PRDownloader.initialize(
                getApplicationContext(),
                PRDownloaderConfig.newBuilder()
                        .setDatabaseEnabled(true)
                        .setReadTimeout(30000)
                        .setConnectTimeout(30000)
                        .build()
        );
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
        if (mActiveDownloadId != -1) {
            try {
                PRDownloader.cancel(mActiveDownloadId);
            } catch (Throwable ignored) {}
        }
        if (mWorkerThread != null) {
            mWorkerThread.quitSafely();
        }
        super.onDestroy();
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
        ensureRemoteConfigLoaded();
        if (mCancelled) return;

        File root = getExternalFilesDir(null);
        if (root == null) {
            sendError("Нет доступа к хранилищу приложения.");
            return;
        }

        if (!TextUtils.isEmpty(Config.sCacheZipUrl)) {
            installCacheFromZip(root, Config.sCacheZipUrl);
        } else if (!TextUtils.isEmpty(Config.sCacheFilesUrl)) {
            installCacheFromManifest(root, Config.sCacheFilesUrl);
        } else {
            sendError("Ссылка на кэш не указана в version.json (поле cache_zip_url).");
        }
    }

    private void installCacheFromZip(File root, String zipUrl) {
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
                return;
            }
        } catch (Throwable ignored) {}

        File dir = new File(root, "download");
        if (!dir.exists() && !dir.mkdirs()) {
            sendError("Не удалось создать временную папку.");
            return;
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
        if (mCancelled) return;
        if (dlErr != null) {
            sendError("Ошибка загрузки кэша: " + dlErr);
            return;
        }
        if (!zipFile.exists() || zipFile.length() < 1024) {
            sendError("Архив кэша пуст или повреждён. Проверьте прямую ссылку cache_zip_url.");
            return;
        }

        try {
            extractZipSafely(zipFile, root);
        } catch (IOException e) {
            Log.e(Config.TAG, "Zip extract failed", e);
            sendError("Ошибка распаковки кэша: " + e.getMessage());
            return;
        } finally {
            if (zipFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                zipFile.delete();
            }
        }

        if (mCancelled) return;

        ConfigValidator.validateConfigFiles(getApplicationContext());
        new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Config.sCacheVersion);

        Bundle data = new Bundle();
        data.putString("mode", UpdateActivity.UpdateMode.GameDataUpdate.name());
        sendMessageToActivity(MSG_DONE, data);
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

    private void installCacheFromManifest(File root, String manifestUrl) {
        sendProgress(UpdateActivity.UpdateStatus.CheckFiles, "Проверка файлов кэша...", 0, 0, 0, 0);
        String body = httpGetString(Config.cacheBust(manifestUrl));
        if (TextUtils.isEmpty(body)) {
            sendError("Не удалось загрузить манифест кэша.");
            return;
        }

        ArrayList<FilesData> toDownload = new ArrayList<>();
        long totalBytes = 0;

        try {
            JSONObject obj = new JSONObject(body);
            JSONArray arr = obj.getJSONArray("files");
            String baseUrl = Config.sCacheBaseUrl;
            if (!TextUtils.isEmpty(baseUrl) && !baseUrl.endsWith("/")) {
                baseUrl += "/";
            }

            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.getJSONObject(i);
                String name = item.optString("name", "");
                long size = item.optLong("size", 0);
                String relPath = item.optString("path", "").replace('\\', '/');
                String url = item.optString("url", "");
                while (relPath.startsWith("/")) relPath = relPath.substring(1);

                if (TextUtils.isEmpty(relPath)) continue;
                if ("samp_log.txt".equalsIgnoreCase(name) || "svlog.txt".equalsIgnoreCase(name)
                        || "gtasatelem.set".equalsIgnoreCase(name) || "GTASAMP10.b".equalsIgnoreCase(name)
                        || ".htaccess".equalsIgnoreCase(name) || "gta_sa.set".equalsIgnoreCase(name)
                        || "settings.ini".equalsIgnoreCase(name)) {
                    continue;
                }

                // GPU texture filter
                String lowerPath = relPath.toLowerCase();
                if (!lowerPath.contains("player") && !lowerPath.contains("menu") && !lowerPath.contains("samp")) {
                    if (lowerPath.contains(".dxt.") && mGpuType != 1) continue;
                    if (lowerPath.contains(".etc.") && mGpuType != 2) continue;
                    if (lowerPath.contains(".pvr.") && mGpuType != 3) continue;
                }

                File local = new File(root, relPath);
                if (!local.exists() || (size > 0 && local.length() != size)) {
                    if (TextUtils.isEmpty(url) && !TextUtils.isEmpty(baseUrl)) {
                        url = baseUrl + relPath;
                    }
                    if (TextUtils.isEmpty(url)) {
                        continue;
                    }
                    toDownload.add(new FilesData(
                            TextUtils.isEmpty(name) ? local.getName() : name,
                            size,
                            relPath,
                            url
                    ));
                    totalBytes += Math.max(size, 0);
                }
            }
        } catch (Exception e) {
            Log.e(Config.TAG, "Manifest parse error", e);
            sendError("Ошибка чтения манифеста кэша: " + e.getMessage());
            return;
        }

        if (toDownload.isEmpty()) {
            ConfigValidator.validateConfigFiles(getApplicationContext());
            new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Config.sCacheVersion);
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
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }

            final long baseCompleted = completedBytes;
            final long finalTotal = totalBytes;
            final int fileIdx = i + 1;
            final int fileCount = toDownload.size();

            String err = downloadSingleWithCallback(
                    fd.getUrl(),
                    parent != null ? parent.getAbsolutePath() : root.getAbsolutePath(),
                    target.getName(),
                    2,
                    (cur, tot) -> sendProgress(
                            UpdateActivity.UpdateStatus.DownloadGameData,
                            fd.getName(),
                            baseCompleted + cur,
                            finalTotal > 0 ? finalTotal : tot,
                            fileIdx,
                            fileCount
                    )
            );
            if (mCancelled) return;
            if (err != null) {
                sendError("Не удалось скачать " + fd.getName() + ": " + err);
                return;
            }
            completedBytes += fd.getSize() > 0 ? fd.getSize() : target.length();
        }

        ConfigValidator.validateConfigFiles(getApplicationContext());
        new SharedPreferenceCore().setInt(getApplicationContext(), Config.PREF_CACHE_VERSION, Config.sCacheVersion);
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

            mActiveDownloadId = PRDownloader.download(url, dirPath, fileName)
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
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "прервано";
                }
            }
        }
        return lastError;
    }

    private String httpGetString(String urlStr) {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setUseCaches(false);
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
        Bundle b = new Bundle();
        b.putString("error", message);
        sendMessageToActivity(MSG_ERROR, b);
    }

    private void sendMessageToActivity(int what, Bundle data) {
        Messenger target = mActivityMessenger;
        if (target == null) return;
        Message msg = Message.obtain(null, what);
        msg.setData(data);
        try {
            target.send(msg);
        } catch (RemoteException e) {
            Log.w(Config.TAG, "Failed sending message to UpdateActivity", e);
        }
    }
}
