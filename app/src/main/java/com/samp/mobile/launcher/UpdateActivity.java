package com.samp.mobile.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.content.FileProvider;

import com.samp.mobile.R;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.util.FullscreenHelper;
import com.samp.mobile.launcher.util.UpdateChecker;

import java.io.File;
import java.util.Locale;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class UpdateActivity extends AppCompatActivity {

    private static final int REQ_INSTALL_APK = 1001;
    private static final int REQ_UNKNOWN_SOURCES = 1002;

    public enum UpdateMode {
        Undefined,
        GameDataUpdate,
        GameUpdate
    }

    public enum GameStatus {
        Unknown,
        GameUpdateRequired,
        UpdateRequired,
        Updated
    }

    public enum UpdateStatus {
        Undefined,
        CheckUpdate,
        CheckFiles,
        DownloadGame,
        DownloadGameData,
        ExtractGameData
    }

    public enum eGPUType {
        DXT,
        PVR,
        ETC
    }

    private Messenger mMessenger;
    private Messenger mService;
    private boolean mIsBound = false;
    private boolean mWorkStarted = false;
    private boolean mGpuDetected = false;
    private boolean mPendingInstall = false;
    private int mGpuType = 2; // ETC fallback

    private UpdateMode mUpdateMode = UpdateMode.GameDataUpdate;
    private File mGameApk;

    private TextView mTitleText;
    private TextView mSubtitleText;
    private TextView mPercentText;
    private TextView mCountText;
    private TextView mFileNameText;
    private TextView mErrorText;
    private TextView mSpeedText;
    private TextView mEtaText;
    private TextView mStepDownloadChip;
    private TextView mStepExtractChip;
    private View mStepsRow;
    private View mStatsRow;
    private ProgressBar mProgressBar;
    private LinearLayout mActionsLayout;
    private Button mRetryBtn;
    private Button mBackBtn;

    private long mSpeedStartMs = 0;
    private long mSpeedLastMs = 0;
    private long mSpeedLastBytes = 0;
    private double mSmoothedBps = 0;
    private UpdateStatus mLastStatus = UpdateStatus.Undefined;

    private final Handler mUiHandler = new Handler(Looper.getMainLooper());
    private final Runnable mGpuFallbackRunnable = () -> {
        if (!mGpuDetected && !isFinishing() && !isDestroyed()) {
            mGpuDetected = true;
            bindUpdateService();
        }
    };

    private final ServiceConnection mServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            mService = new Messenger(iBinder);
            mIsBound = true;
            if (!mWorkStarted) {
                startServiceTask();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            mService = null;
            mIsBound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_update);
        FullscreenHelper.apply(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        mTitleText = findViewById(R.id.installation_text);
        mSubtitleText = findViewById(R.id.update_subtitle);
        mPercentText = findViewById(R.id.fileProgressPercent);
        mCountText = findViewById(R.id.fileCount);
        mFileNameText = findViewById(R.id.fileName);
        mErrorText = findViewById(R.id.update_error_text);
        mSpeedText = findViewById(R.id.update_speed_text);
        mEtaText = findViewById(R.id.update_eta_text);
        mStepDownloadChip = findViewById(R.id.step_download_chip);
        mStepExtractChip = findViewById(R.id.step_extract_chip);
        mStepsRow = findViewById(R.id.update_steps_row);
        mStatsRow = findViewById(R.id.update_stats_row);
        mProgressBar = findViewById(R.id.download_progress);
        mActionsLayout = findViewById(R.id.update_actions);
        mRetryBtn = findViewById(R.id.btn_update_retry);
        mBackBtn = findViewById(R.id.btn_update_back);

        mMessenger = new Messenger(new IncomingHandler(Looper.getMainLooper()));

        String rawMode = getIntent() != null ? getIntent().getStringExtra("mode") : null;
        if (!TextUtils.isEmpty(rawMode)) {
            try {
                mUpdateMode = UpdateMode.valueOf(rawMode);
            } catch (IllegalArgumentException ignored) {
                mUpdateMode = UpdateMode.GameDataUpdate;
            }
        }

        if (mUpdateMode == UpdateMode.GameUpdate) {
            mStepsRow.setVisibility(View.GONE);
            mTitleText.setText("Обновление лаунчера");
            mSubtitleText.setText("Скачивание новой версии " + Config.sRemoteVersionName);
        } else {
            mStepsRow.setVisibility(View.VISIBLE);
            setStepState(false);
            mTitleText.setText("Установка кэша игры");
            mSubtitleText.setText("Файлы скачаются и распакуются автоматически");
        }

        mRetryBtn.setOnClickListener(v -> {
            if (mUpdateMode == UpdateMode.GameUpdate && mGameApk != null && mGameApk.exists() && mGameApk.length() > 1024 * 1024) {
                requestInstallGame();
            } else {
                hideErrorAndRestart();
            }
        });

        mBackBtn.setOnClickListener(v -> {
            startActivity(new Intent(UpdateActivity.this, MainActivity.class));
            finish();
        });

        if (mUpdateMode == UpdateMode.GameUpdate) {
            mGpuDetected = true;
            bindUpdateService();
        } else {
            setupGpuDetection();
        }
    }

    private void setupGpuDetection() {
        mUiHandler.postDelayed(mGpuFallbackRunnable, 1500);
        try {
            GLSurfaceView glView = new GLSurfaceView(this);
            glView.setRenderer(new GLSurfaceView.Renderer() {
                @Override
                public void onSurfaceCreated(GL10 gl10, EGLConfig eglConfig) {
                    String ext = gl10.glGetString(GL10.GL_EXTENSIONS);
                    if (ext == null) ext = "";
                    if (ext.contains("GL_IMG_texture_compression_pvrtc")) {
                        mGpuType = 3;
                    } else if (ext.contains("GL_EXT_texture_compression_dxt1")
                            || ext.contains("GL_EXT_texture_compression_s3tc")
                            || ext.contains("GL_AMD_compressed_ATC_texture")) {
                        mGpuType = 1;
                    } else {
                        mGpuType = 2;
                    }
                    Log.i(Config.TAG, "Detected GPU type=" + mGpuType);
                    runOnUiThread(() -> {
                        if (!mGpuDetected && !isFinishing() && !isDestroyed()) {
                            mGpuDetected = true;
                            mUiHandler.removeCallbacks(mGpuFallbackRunnable);
                            bindUpdateService();
                        }
                    });
                }

                @Override
                public void onSurfaceChanged(GL10 gl10, int width, int height) {}

                @Override
                public void onDrawFrame(GL10 gl10) {}
            });
            ConstraintLayout gpuLayout = findViewById(R.id.gpu);
            if (gpuLayout != null) {
                gpuLayout.addView(glView);
            }
        } catch (Throwable t) {
            Log.w(Config.TAG, "GPU detection failed, defaulting to ETC", t);
            mGpuDetected = true;
            mUiHandler.removeCallbacks(mGpuFallbackRunnable);
            bindUpdateService();
        }
    }

    private void bindUpdateService() {
        if (mIsBound) {
            startServiceTask();
            return;
        }
        Intent intent = new Intent(this, UpdateService.class);
        try {
            androidx.core.content.ContextCompat.startForegroundService(this, intent);
        } catch (Throwable t) {
            android.util.Log.w(Config.TAG, "startForegroundService failed", t);
        }
        mIsBound = bindService(intent, mServiceConnection, Context.BIND_AUTO_CREATE);
    }

    private void startServiceTask() {
        if (mService == null) return;
        mWorkStarted = true;
        int what = (mUpdateMode == UpdateMode.GameUpdate)
                ? UpdateService.MSG_START_APK_UPDATE
                : UpdateService.MSG_START_CACHE_INSTALL;
        Message msg = Message.obtain(null, what);
        Bundle b = new Bundle();
        b.putInt("gputype", mGpuType);
        msg.setData(b);
        msg.replyTo = mMessenger;
        try {
            mService.send(msg);
        } catch (RemoteException e) {
            showError("Ошибка связи со службой загрузки");
        }
    }

    private void hideErrorAndRestart() {
        mErrorText.setVisibility(View.GONE);
        mActionsLayout.setVisibility(View.GONE);
        mProgressBar.setIndeterminate(true);
        mPercentText.setText("0%");
        mSpeedText.setText("—");
        mEtaText.setText("Расчёт...");
        mLastStatus = UpdateStatus.Undefined;
        mSmoothedBps = 0;
        mSpeedLastMs = 0;
        mFileNameText.setText("Повторная попытка...");
        mWorkStarted = false;
        bindUpdateService();
    }

    private void setStepState(boolean extracting) {
        if (mStepDownloadChip == null || mStepExtractChip == null) return;
        if (!extracting) {
            mStepDownloadChip.setBackgroundResource(R.drawable.launcher_badge);
            mStepDownloadChip.setTextColor(android.graphics.Color.parseColor("#34D399"));
            mStepDownloadChip.setText("1 · ЗАГРУЗКА");
            mStepExtractChip.setBackgroundResource(R.drawable.launcher_btn_secondary);
            mStepExtractChip.setTextColor(android.graphics.Color.parseColor("#6B7686"));
        } else {
            mStepDownloadChip.setBackgroundResource(R.drawable.launcher_btn_secondary);
            mStepDownloadChip.setTextColor(android.graphics.Color.parseColor("#10B981"));
            mStepDownloadChip.setText("1 · ГОТОВО");
            mStepExtractChip.setBackgroundResource(R.drawable.launcher_badge);
            mStepExtractChip.setTextColor(android.graphics.Color.parseColor("#34D399"));
        }
    }

    private void updateSpeedAndEta(UpdateStatus status, long current, long total) {
        if (status != mLastStatus) {
            mLastStatus = status;
            mSpeedStartMs = System.currentTimeMillis();
            mSpeedLastMs = mSpeedStartMs;
            mSpeedLastBytes = current;
            mSmoothedBps = 0;
        }
        long now = System.currentTimeMillis();
        long dt = now - mSpeedLastMs;
        if (dt >= 400 && current >= mSpeedLastBytes) {
            double instantBps = ((current - mSpeedLastBytes) * 1000.0) / dt;
            mSmoothedBps = mSmoothedBps <= 0 ? instantBps : (mSmoothedBps * 0.65 + instantBps * 0.35);
            mSpeedLastMs = now;
            mSpeedLastBytes = current;
        }
        if (mSmoothedBps > 0) {
            double mbps = mSmoothedBps / 1048576.0;
            mSpeedText.setText(String.format(Locale.US, "%.1f МБ/с", mbps));
            if (total > current) {
                long remSec = (long) ((total - current) / mSmoothedBps);
                if (remSec < 60) {
                    mEtaText.setText("~" + remSec + " сек");
                } else {
                    long m = remSec / 60;
                    long s = remSec % 60;
                    mEtaText.setText(String.format(Locale.US, "~%d мин %02d с", m, s));
                }
            } else {
                mEtaText.setText("Почти готово");
            }
        } else {
            mSpeedText.setText("—");
            mEtaText.setText("Расчёт...");
        }
    }

    private void showError(String message) {
        mProgressBar.setIndeterminate(false);
        mErrorText.setText(message);
        mErrorText.setVisibility(View.VISIBLE);
        mRetryBtn.setText("Повторить");
        mActionsLayout.setVisibility(View.VISIBLE);
    }

    private class IncomingHandler extends Handler {
        IncomingHandler(Looper looper) {
            super(looper);
        }

        @Override
        public void handleMessage(@NonNull Message msg) {
            if (isFinishing() || isDestroyed()) return;
            Bundle data = msg.getData();

            if (msg.what == UpdateService.MSG_PROGRESS) {
                String statusName = data.getString("status", "");
                UpdateStatus status;
                try {
                    status = UpdateStatus.valueOf(statusName);
                } catch (IllegalArgumentException e) {
                    return;
                }

                long current = data.getLong("current", 0);
                long total = data.getLong("total", 0);
                long curFile = data.getLong("currentfile", 0);
                long totalFiles = data.getLong("totalfiles", 0);
                String fileName = data.getString("filename", "");

                if (status == UpdateStatus.CheckUpdate || status == UpdateStatus.CheckFiles) {
                    mProgressBar.setIndeterminate(true);
                    mPercentText.setText("...");
                    mCountText.setText("");
                    mSpeedText.setText("—");
                    mEtaText.setText("Проверка...");
                    mFileNameText.setText(fileName);
                } else if (status == UpdateStatus.ExtractGameData) {
                    setStepState(true);
                    mTitleText.setText("Распаковка кэша");
                    mSubtitleText.setText("Шаг 2 из 2 — не сворачивайте лаунчер");
                    int pct = total > 0 ? (int) Math.min(100, (current * 100L) / total) : 0;
                    int bar = total > 0 ? (int) Math.min(1000, (current * 1000L) / total) : 0;
                    mProgressBar.setIndeterminate(false);
                    mProgressBar.setMax(1000);
                    mProgressBar.setProgress(bar);
                    mPercentText.setText(pct + "%");
                    if (total > 1048576L) {
                        mCountText.setText(formatMb(current) + " / " + formatMb(total));
                        updateSpeedAndEta(status, current, total);
                    } else {
                        mCountText.setText(curFile + " / " + totalFiles + " файлов");
                        mSpeedText.setText("Распаковка");
                        mEtaText.setText(curFile + "/" + totalFiles);
                    }
                    mFileNameText.setText("Файл " + curFile + "/" + totalFiles + " · " + fileName);
                } else {
                    if (status == UpdateStatus.DownloadGameData) {
                        setStepState(false);
                        mTitleText.setText("Загрузка кэша игры");
                        mSubtitleText.setText("Шаг 1 из 2 — можно свернуть позже, лучше не закрывать");
                    } else {
                        mTitleText.setText("Загрузка обновления");
                    }
                    if (total > 0) {
                        int pct = (int) Math.min(100, (current * 100L) / total);
                        int bar = (int) Math.min(1000, (current * 1000L) / total);
                        mProgressBar.setIndeterminate(false);
                        mProgressBar.setMax(1000);
                        mProgressBar.setProgress(bar);
                        mPercentText.setText(pct + "%");
                        mCountText.setText(formatMb(current) + " / " + formatMb(total));
                        updateSpeedAndEta(status, current, total);
                    } else {
                        mProgressBar.setIndeterminate(true);
                        mPercentText.setText("...");
                        mCountText.setText(formatMb(current));
                        mSpeedText.setText("—");
                        mEtaText.setText("Подключение...");
                    }
                    if (totalFiles > 1) {
                        mFileNameText.setText("[" + curFile + "/" + totalFiles + "] " + fileName);
                    } else {
                        mFileNameText.setText(fileName);
                    }
                }
            } else if (msg.what == UpdateService.MSG_DONE) {
                String mode = data.getString("mode", "");
                if (UpdateMode.GameUpdate.name().equals(mode)) {
                    String apkPath = data.getString("apkPath", "");
                    if (!TextUtils.isEmpty(apkPath)) {
                        mGameApk = new File(apkPath);
                    }
                    if (mGameApk == null || !mGameApk.exists()) {
                        showError("Файл обновления не найден.");
                        return;
                    }
                    mProgressBar.setIndeterminate(false);
                    mProgressBar.setProgress(1000);
                    mPercentText.setText("100%");
                    mTitleText.setText("Готово к установке");
                    mSubtitleText.setText("Подтвердите установку новой версии");
                    mRetryBtn.setText("Установить");
                    mActionsLayout.setVisibility(View.VISIBLE);
                    requestInstallGame();
                } else {
                    mProgressBar.setIndeterminate(false);
                    mProgressBar.setProgress(1000);
                    mPercentText.setText("100%");
                    mTitleText.setText("Кэш установлен");
                    Toast.makeText(UpdateActivity.this, "Кэш успешно установлен!", Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(UpdateActivity.this, MainActivity.class));
                    finish();
                }
            } else if (msg.what == UpdateService.MSG_ERROR) {
                String err = data.getString("error", "Ошибка загрузки");
                showError(err);
            }
        }
    }

    private String formatMb(long bytes) {
        double mb = bytes / 1048576.0;
        return String.format(Locale.US, "%.1f МБ", mb);
    }

    private void requestInstallGame() {
        if (mGameApk == null || !mGameApk.exists()) {
            showError("APK файл обновления не найден.");
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            mPendingInstall = true;
            UpdateChecker.showObsidianDialog(
                    this,
                    "РАЗРЕШЕНИЕ",
                    "Установка обновлений",
                    "Разрешите лаунчеру установку неизвестных приложений, чтобы автоматически обновить клиент.",
                    "Открыть настройки",
                    () -> {
                        try {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                            intent.setData(Uri.parse("package:" + getPackageName()));
                            startActivityForResult(intent, REQ_UNKNOWN_SOURCES);
                        } catch (Exception e) {
                            Toast.makeText(this, "Откройте настройки приложения вручную", Toast.LENGTH_LONG).show();
                        }
                    },
                    "Позже",
                    null,
                    true
            );
            return;
        }

        mPendingInstall = false;
        try {
            Uri uri = FileProvider.getUriForFile(
                    getApplicationContext(),
                    getPackageName() + ".provider",
                    mGameApk
            );
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            startActivityForResult(intent, REQ_INSTALL_APK);
        } catch (Exception e) {
            Log.e(Config.TAG, "Failed launching APK installer", e);
            showError("Не удалось открыть установщик: " + e.getMessage());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        FullscreenHelper.apply(this);
        if (mPendingInstall && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().canRequestPackageInstalls()) {
            requestInstallGame();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_UNKNOWN_SOURCES) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && getPackageManager().canRequestPackageInstalls()) {
                requestInstallGame();
            } else {
                Toast.makeText(this, "Разрешение не выдано — обновление не установлено", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_INSTALL_APK) {
            // If user cancelled installation, keep button visible to retry
            if (!isFinishing() && mGameApk != null && mGameApk.exists()) {
                mRetryBtn.setText("Установить");
                mActionsLayout.setVisibility(View.VISIBLE);
            }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            FullscreenHelper.apply(this);
        }
    }

    @Override
    public void onDestroy() {
        mUiHandler.removeCallbacks(mGpuFallbackRunnable);
        if (mIsBound) {
            try {
                unbindService(mServiceConnection);
            } catch (IllegalArgumentException ignored) {}
            mIsBound = false;
        }
        super.onDestroy();
    }
}
