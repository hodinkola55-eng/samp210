package com.samp.mobile.game.ui.hud;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;

import com.samp.mobile.R;
import com.samp.mobile.launcher.util.ConfigValidator;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

public class PauseMenuManager {

    public interface Callbacks {
        void onResumeGame();
        void onSetMapOpen(boolean open);
        void onExitGame();
        void onApplySettings(
                int preset, int resolution, int drawDist, int shadows, int carRef, int fxQuality,
                int brightness, int atmosphere, int colorBoost,
                int sensitivity, boolean invertY, int steering, boolean vibration,
                int sfxVol, int musicVol, boolean mute,
                int fpsLimit, boolean autoAim
        );
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final FrameLayout mRoot;
    private final View mMainPanel;
    private final View mSettingsPanel;
    private final View mMapPanel;
    private final View mBackdrop;

    private final TextView mPlayerInfo;
    private final TextView mAfkTimer;
    private final View mAfkDot;
    private final View mExitBtn;
    private final TextView mExitText;

    private final View[] mTabRoots = new View[3];
    private final TextView[] mTabLabels = new TextView[3];
    private final ImageView[] mTabIcons = new ImageView[3];
    private final View[] mTabBars = new View[3];
    private final View[] mPages = new View[3];

    private final TextView[] mPresetBtns = new TextView[4];
    private final TextView[] mAtmoBtns = new TextView[4];
    private final TextView[] mSteerBtns = new TextView[3];

    private final SeekBar mSeekRes, mSeekDd, mSeekBri, mSeekBoost, mSeekSens, mSeekSfx, mSeekMusic;
    private final TextView mValRes, mValDd, mValBri, mValBoost, mValSens, mValSfx, mValMusic;
    private final TextView mBtnShadows, mBtnCarRef, mBtnFx, mBtnFps;
    private final SwitchCompat mSwitchAutoAim, mSwitchInvertY, mSwitchVib, mSwitchMute;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private ObjectAnimator mDotPulse;

    private boolean mVisible = false;
    private boolean mSettingsOpen = false;
    private boolean mMapOpen = false;
    private boolean mExitArmed = false;
    private boolean mSuppressUi = false;
    private long mAfkStartMs = 0;

    // Live state
    private int mPreset = 2;
    private int mRes = 90;
    private int mDd = 85;
    private int mShadows = 2;
    private int mCarRef = 3;
    private int mFx = 2;
    private int mBri = 62;
    private int mAtmo = 1;
    private int mBoost = 60;
    private int mSens = 50;
    private boolean mInvertY = false;
    private int mSteer = 1;
    private boolean mVib = true;
    private int mSfx = 80;
    private int mMusic = 60;
    private boolean mMute = false;
    private int mFps = 60;
    private boolean mAutoAim = false;

    private final String[] mShadowLabels = { "Выкл", "Обычные", "Чёткие" };
    private final String[] mCarRefLabels = { "Выкл", "Низкие", "Средние", "Высокие" };
    private final String[] mFxLabels = { "Низкие", "Средние", "Высокие", "Ультра" };
    private final int[] mFpsChoices = { 30, 60, 90, 120 };

    private final Runnable mTimerTick = new Runnable() {
        @Override
        public void run() {
            if (!mVisible) return;
            long sec = Math.max(0, (SystemClock.elapsedRealtime() - mAfkStartMs) / 1000L);
            if (sec >= 3600) {
                mAfkTimer.setText(String.format(Locale.US, "%d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60));
            } else {
                mAfkTimer.setText(String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60));
            }
            mHandler.postDelayed(this, 1000L);
        }
    };

    private final Runnable mResetExitTask = () -> resetExitButton();
    private final Runnable mDeferredApplyTask = () -> applyNativeOnly();

    private void resetExitButton() {
        mExitArmed = false;
        if (mExitText != null) mExitText.setText("ВЫЙТИ");
        if (mExitBtn != null) mExitBtn.setBackgroundResource(R.drawable.gc_btn_danger);
    }

    public PauseMenuManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;

        mRoot = (FrameLayout) activity.getLayoutInflater().inflate(R.layout.pause_menu_overlay, null);
        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));

        mMainPanel = mRoot.findViewById(R.id.pause_main_panel);
        mSettingsPanel = mRoot.findViewById(R.id.pause_settings_panel);
        mMapPanel = mRoot.findViewById(R.id.pause_map_panel);
        mBackdrop = mRoot.findViewById(R.id.pause_backdrop);

        mPlayerInfo = mRoot.findViewById(R.id.pause_player_info);
        mAfkTimer = mRoot.findViewById(R.id.pause_afk_timer);
        mAfkDot = mRoot.findViewById(R.id.pause_afk_dot);
        mExitBtn = mRoot.findViewById(R.id.pause_btn_exit);
        mExitText = mRoot.findViewById(R.id.pause_btn_exit_text);

        mTabRoots[0] = mRoot.findViewById(R.id.tab_gfx);
        mTabRoots[1] = mRoot.findViewById(R.id.tab_controls);
        mTabRoots[2] = mRoot.findViewById(R.id.tab_audio);
        mTabLabels[0] = mRoot.findViewById(R.id.tab_gfx_label);
        mTabLabels[1] = mRoot.findViewById(R.id.tab_controls_label);
        mTabLabels[2] = mRoot.findViewById(R.id.tab_audio_label);
        mTabIcons[0] = mRoot.findViewById(R.id.tab_gfx_icon);
        mTabIcons[1] = mRoot.findViewById(R.id.tab_controls_icon);
        mTabIcons[2] = mRoot.findViewById(R.id.tab_audio_icon);
        mTabBars[0] = mRoot.findViewById(R.id.tab_gfx_bar);
        mTabBars[1] = mRoot.findViewById(R.id.tab_controls_bar);
        mTabBars[2] = mRoot.findViewById(R.id.tab_audio_bar);
        mPages[0] = mRoot.findViewById(R.id.page_gfx);
        mPages[1] = mRoot.findViewById(R.id.page_controls);
        mPages[2] = mRoot.findViewById(R.id.page_audio);

        mPresetBtns[0] = mRoot.findViewById(R.id.preset_low);
        mPresetBtns[1] = mRoot.findViewById(R.id.preset_med);
        mPresetBtns[2] = mRoot.findViewById(R.id.preset_high);
        mPresetBtns[3] = mRoot.findViewById(R.id.preset_ultra);

        mAtmoBtns[0] = mRoot.findViewById(R.id.atmo_0);
        mAtmoBtns[1] = mRoot.findViewById(R.id.atmo_1);
        mAtmoBtns[2] = mRoot.findViewById(R.id.atmo_2);
        mAtmoBtns[3] = mRoot.findViewById(R.id.atmo_3);

        mSteerBtns[0] = mRoot.findViewById(R.id.steer_0);
        mSteerBtns[1] = mRoot.findViewById(R.id.steer_1);
        mSteerBtns[2] = mRoot.findViewById(R.id.steer_2);

        mSeekRes = mRoot.findViewById(R.id.seek_res);
        mSeekDd = mRoot.findViewById(R.id.seek_dd);
        mSeekBri = mRoot.findViewById(R.id.seek_bri);
        mSeekBoost = mRoot.findViewById(R.id.seek_boost);
        mSeekSens = mRoot.findViewById(R.id.seek_sens);
        mSeekSfx = mRoot.findViewById(R.id.seek_sfx);
        mSeekMusic = mRoot.findViewById(R.id.seek_music);

        mValRes = mRoot.findViewById(R.id.val_res);
        mValDd = mRoot.findViewById(R.id.val_dd);
        mValBri = mRoot.findViewById(R.id.val_bri);
        mValBoost = mRoot.findViewById(R.id.val_boost);
        mValSens = mRoot.findViewById(R.id.val_sens);
        mValSfx = mRoot.findViewById(R.id.val_sfx);
        mValMusic = mRoot.findViewById(R.id.val_music);

        mBtnShadows = mRoot.findViewById(R.id.btn_shadows);
        mBtnCarRef = mRoot.findViewById(R.id.btn_carref);
        mBtnFx = mRoot.findViewById(R.id.btn_fx);
        mBtnFps = mRoot.findViewById(R.id.btn_fps);

        mSwitchAutoAim = mRoot.findViewById(R.id.switch_autoaim);
        mSwitchInvertY = mRoot.findViewById(R.id.switch_inverty);
        mSwitchVib = mRoot.findViewById(R.id.switch_vib);
        mSwitchMute = mRoot.findViewById(R.id.switch_mute);

        bindActions();
        loadFromIni();
        syncUiFromState();
    }

    private void bindActions() {
        View resumeBtn = mRoot.findViewById(R.id.pause_btn_resume);
        resumeBtn.setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onResumeGame();
        });

        mRoot.findViewById(R.id.pause_btn_map).setOnClickListener(v -> openMap());
        mRoot.findViewById(R.id.map_btn_back).setOnClickListener(v -> closeMap());

        mRoot.findViewById(R.id.pause_btn_settings).setOnClickListener(v -> openSettings());
        mRoot.findViewById(R.id.settings_btn_done).setOnClickListener(v -> closeSettings());

        mExitBtn.setOnClickListener(v -> {
            if (!mExitArmed) {
                mExitArmed = true;
                mExitText.setText("ТОЧНО ВЫЙТИ?");
                mExitBtn.setBackgroundResource(R.drawable.gc_btn_danger_armed);
                mHandler.removeCallbacks(mResetExitTask);
                mHandler.postDelayed(mResetExitTask, 3000L);
            } else {
                mHandler.removeCallbacks(mResetExitTask);
                if (mCallbacks != null) mCallbacks.onExitGame();
            }
        });

        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            mTabRoots[i].setOnClickListener(v -> selectTab(tabIdx));
        }

        for (int i = 0; i < 4; i++) {
            final int preset = i;
            mPresetBtns[i].setOnClickListener(v -> applyPreset(preset));
        }

        for (int i = 0; i < 4; i++) {
            final int atmo = i;
            mAtmoBtns[i].setOnClickListener(v -> {
                mAtmo = atmo;
                mPreset = 4;
                syncChips();
                applyAndSave();
            });
        }

        for (int i = 0; i < 3; i++) {
            final int mode = i;
            mSteerBtns[i].setOnClickListener(v -> {
                mSteer = mode;
                syncChips();
                applyAndSave();
            });
        }

        mBtnShadows.setOnClickListener(v -> {
            mShadows = (mShadows + 1) % 3;
            mPreset = 4;
            syncChips();
            applyAndSave();
        });
        mBtnCarRef.setOnClickListener(v -> {
            mCarRef = (mCarRef + 1) % 4;
            mPreset = 4;
            syncChips();
            applyAndSave();
        });
        mBtnFx.setOnClickListener(v -> {
            mFx = (mFx + 1) % 4;
            mPreset = 4;
            syncChips();
            applyAndSave();
        });
        mBtnFps.setOnClickListener(v -> {
            int nextIdx = 0;
            for (int i = 0; i < mFpsChoices.length; i++) {
                if (mFpsChoices[i] == mFps) {
                    nextIdx = (i + 1) % mFpsChoices.length;
                    break;
                }
            }
            mFps = mFpsChoices[nextIdx];
            syncChips();
            applyAndSave();
        });

        bindSeek(mSeekRes, p -> { mRes = 50 + p; mPreset = 4; mValRes.setText(mRes + "%"); });
        bindSeek(mSeekDd, p -> { mDd = 30 + p; mPreset = 4; mValDd.setText(mDd + "%"); });
        bindSeek(mSeekBri, p -> { mBri = 20 + p; mValBri.setText(mBri + "%"); });
        bindSeek(mSeekBoost, p -> { mBoost = p; mValBoost.setText(mBoost + "%"); });
        bindSeek(mSeekSens, p -> { mSens = 10 + p; mValSens.setText(mSens + "%"); });
        bindSeek(mSeekSfx, p -> { mSfx = p; mValSfx.setText(mSfx + "%"); });
        bindSeek(mSeekMusic, p -> { mMusic = p; mValMusic.setText(mMusic + "%"); });

        mSwitchAutoAim.setOnCheckedChangeListener((b, ch) -> { if (!mSuppressUi) { mAutoAim = ch; applyAndSave(); } });
        mSwitchInvertY.setOnCheckedChangeListener((b, ch) -> { if (!mSuppressUi) { mInvertY = ch; applyAndSave(); } });
        mSwitchVib.setOnCheckedChangeListener((b, ch) -> { if (!mSuppressUi) { mVib = ch; applyAndSave(); } });
        mSwitchMute.setOnCheckedChangeListener((b, ch) -> { if (!mSuppressUi) { mMute = ch; applyAndSave(); } });
    }

    private interface IntConsumer { void accept(int value); }

    private void bindSeek(SeekBar bar, IntConsumer onChange) {
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (mSuppressUi) return;
                onChange.accept(progress);
                if (fromUser) {
                    syncChips();
                    mHandler.removeCallbacks(mDeferredApplyTask);
                    mHandler.postDelayed(mDeferredApplyTask, 65L);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (mSuppressUi) return;
                mHandler.removeCallbacks(mDeferredApplyTask);
                applyAndSave();
            }
        });
    }

    private void applyPreset(int preset) {
        mPreset = preset;
        switch (preset) {
            case 0: // Низкая
                mRes = 65; mDd = 50; mShadows = 0; mCarRef = 0; mFx = 0; mBri = 60; mAtmo = 0; mBoost = 40; mFps = 60;
                break;
            case 1: // Средняя
                mRes = 80; mDd = 70; mShadows = 2; mCarRef = 2; mFx = 1; mBri = 62; mAtmo = 1; mBoost = 55; mFps = 60;
                break;
            case 2: // Высокая
                mRes = 90; mDd = 85; mShadows = 2; mCarRef = 3; mFx = 2; mBri = 62; mAtmo = 1; mBoost = 60; mFps = 60;
                break;
            case 3: // Ультра
                mRes = 100; mDd = 100; mShadows = 2; mCarRef = 3; mFx = 3; mBri = 64; mAtmo = 1; mBoost = 75; mFps = 60;
                break;
        }
        syncUiFromState();
        applyAndSave();
    }

    private void selectTab(int idx) {
        int activeColor = Color.parseColor("#34D399");
        int idleColor = Color.parseColor("#8D99AE");
        for (int i = 0; i < 3; i++) {
            boolean active = (i == idx);
            mPages[i].setVisibility(active ? View.VISIBLE : View.GONE);
            mTabRoots[i].setBackgroundResource(active ? R.drawable.gc_nav_item_active : R.drawable.gc_nav_item_idle);
            mTabLabels[i].setTextColor(active ? Color.parseColor("#F3F6FA") : idleColor);
            mTabIcons[i].setColorFilter(active ? activeColor : idleColor);
            mTabBars[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void syncUiFromState() {
        mSuppressUi = true;
        mSeekRes.setProgress(Math.max(0, Math.min(50, mRes - 50)));
        mSeekDd.setProgress(Math.max(0, Math.min(70, mDd - 30)));
        mSeekBri.setProgress(Math.max(0, Math.min(80, mBri - 20)));
        mSeekBoost.setProgress(Math.max(0, Math.min(100, mBoost)));
        mSeekSens.setProgress(Math.max(0, Math.min(90, mSens - 10)));
        mSeekSfx.setProgress(Math.max(0, Math.min(100, mSfx)));
        mSeekMusic.setProgress(Math.max(0, Math.min(100, mMusic)));

        mValRes.setText(mRes + "%");
        mValDd.setText(mDd + "%");
        mValBri.setText(mBri + "%");
        mValBoost.setText(mBoost + "%");
        mValSens.setText(mSens + "%");
        mValSfx.setText(mSfx + "%");
        mValMusic.setText(mMusic + "%");

        mSwitchAutoAim.setChecked(mAutoAim);
        mSwitchInvertY.setChecked(mInvertY);
        mSwitchVib.setChecked(mVib);
        mSwitchMute.setChecked(mMute);

        syncChips();
        mSuppressUi = false;
    }

    private void syncChips() {
        for (int i = 0; i < 4; i++) {
            boolean active = (mPreset == i);
            mPresetBtns[i].setBackgroundResource(active ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            mPresetBtns[i].setTextColor(Color.parseColor(active ? "#34D399" : "#9AA5B4"));
        }
        for (int i = 0; i < 4; i++) {
            boolean active = (mAtmo == i);
            mAtmoBtns[i].setBackgroundResource(active ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            mAtmoBtns[i].setTextColor(Color.parseColor(active ? "#34D399" : "#9AA5B4"));
        }
        for (int i = 0; i < 3; i++) {
            boolean active = (mSteer == i);
            mSteerBtns[i].setBackgroundResource(active ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            mSteerBtns[i].setTextColor(Color.parseColor(active ? "#34D399" : "#9AA5B4"));
        }
        mBtnShadows.setText(mShadowLabels[Math.max(0, Math.min(2, mShadows))]);
        mBtnCarRef.setText(mCarRefLabels[Math.max(0, Math.min(3, mCarRef))]);
        mBtnFx.setText(mFxLabels[Math.max(0, Math.min(3, mFx))]);
        mBtnFps.setText(mFps + " FPS");
    }

    private void loadFromIni() {
        ConfigValidator.validateConfigFiles(mActivity);
        File file = new File(mActivity.getExternalFilesDir(null), "SAMP/settings.ini");
        if (!file.exists()) return;
        try {
            Wini wini = new Wini(file);
            mPreset = getInt(wini, "graphics", "preset", 2);
            mRes = getInt(wini, "graphics", "resolution", 90);
            mDd = getInt(wini, "graphics", "draw_distance", 85);
            mShadows = getInt(wini, "graphics", "shadows", 2);
            mCarRef = getInt(wini, "graphics", "car_reflections", 3);
            mFx = getInt(wini, "graphics", "fx_quality", 2);
            mBri = getInt(wini, "graphics", "brightness", 62);
            mAtmo = getInt(wini, "graphics", "atmosphere", 1);
            mBoost = getInt(wini, "graphics", "color_boost", 60);

            mSens = getInt(wini, "controls", "sensitivity", 50);
            mInvertY = getInt(wini, "controls", "invert_y", 0) != 0;
            mSteer = getInt(wini, "controls", "steering", 1);
            mVib = getInt(wini, "controls", "vibration", 1) != 0;

            mSfx = getInt(wini, "audio", "sfx_volume", 80);
            mMusic = getInt(wini, "audio", "music_volume", 60);
            mMute = getInt(wini, "audio", "mute", 0) != 0;

            mFps = getInt(wini, "gui", "FPSLimit", 60);
            mAutoAim = getInt(wini, "client", "autoaim", 0) != 0;
        } catch (Exception ignored) {}
    }

    private static int getInt(Wini wini, String sec, String key, int def) {
        try {
            String v = wini.get(sec, key);
            if (v == null || v.trim().isEmpty()) return def;
            v = v.trim();
            if ("true".equalsIgnoreCase(v)) return 1;
            if ("false".equalsIgnoreCase(v)) return 0;
            return Integer.parseInt(v);
        } catch (Exception e) {
            return def;
        }
    }

    private void applyNativeOnly() {
        if (mCallbacks != null) {
            mCallbacks.onApplySettings(
                    mPreset, mRes, mDd, mShadows, mCarRef, mFx, mBri, mAtmo, mBoost,
                    mSens, mInvertY, mSteer, mVib,
                    mSfx, mMusic, mMute,
                    mFps, mAutoAim
            );
        }
    }

    private void applyAndSave() {
        applyNativeOnly();
        try {
            ConfigValidator.validateConfigFiles(mActivity);
            File file = new File(mActivity.getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                wini.put("graphics", "preset", mPreset);
                wini.put("graphics", "resolution", mRes);
                wini.put("graphics", "draw_distance", mDd);
                wini.put("graphics", "shadows", mShadows);
                wini.put("graphics", "car_reflections", mCarRef);
                wini.put("graphics", "fx_quality", mFx);
                wini.put("graphics", "brightness", mBri);
                wini.put("graphics", "atmosphere", mAtmo);
                wini.put("graphics", "color_boost", mBoost);

                wini.put("controls", "sensitivity", mSens);
                wini.put("controls", "invert_y", mInvertY ? 1 : 0);
                wini.put("controls", "steering", mSteer);
                wini.put("controls", "vibration", mVib ? 1 : 0);

                wini.put("audio", "sfx_volume", mSfx);
                wini.put("audio", "music_volume", mMusic);
                wini.put("audio", "mute", mMute ? 1 : 0);

                wini.put("gui", "FPSLimit", mFps);
                wini.put("client", "autoaim", mAutoAim ? 1 : 0);
                wini.store();
            }
        } catch (IOException ignored) {}
    }

    public void show(String nick, int playerId) {
        if (!mVisible) {
            mAfkStartMs = SystemClock.elapsedRealtime();
            mAfkTimer.setText("00:00");
        }
        mVisible = true;
        mSettingsOpen = false;
        mMapOpen = false;
        resetExitButton();

        String safeNick = TextUtils.isEmpty(nick) ? "Игрок" : nick;
        mPlayerInfo.setText(safeNick + " [" + playerId + "]");

        loadFromIni();
        syncUiFromState();
        selectTab(0);

        mRoot.setVisibility(View.VISIBLE);
        mBackdrop.setVisibility(View.VISIBLE);
        mMainPanel.setVisibility(View.VISIBLE);
        mSettingsPanel.setVisibility(View.GONE);
        mMapPanel.setVisibility(View.GONE);

        mHandler.removeCallbacks(mTimerTick);
        mHandler.postDelayed(mTimerTick, 1000L);
        startPulse();
    }

    public void hide() {
        mVisible = false;
        mSettingsOpen = false;
        mMapOpen = false;
        resetExitButton();
        mHandler.removeCallbacks(mTimerTick);
        mHandler.removeCallbacks(mResetExitTask);
        mHandler.removeCallbacks(mDeferredApplyTask);
        stopPulse();
        mRoot.setVisibility(View.GONE);
    }

    private void openSettings() {
        mSettingsOpen = true;
        mBackdrop.setVisibility(View.VISIBLE);
        mMainPanel.setVisibility(View.GONE);
        mMapPanel.setVisibility(View.GONE);
        mSettingsPanel.setVisibility(View.VISIBLE);
    }

    private void closeSettings() {
        mSettingsOpen = false;
        mSettingsPanel.setVisibility(View.GONE);
        mBackdrop.setVisibility(View.VISIBLE);
        mMainPanel.setVisibility(View.VISIBLE);
    }

    private void openMap() {
        mMapOpen = true;
        mBackdrop.setVisibility(View.GONE);
        mMainPanel.setVisibility(View.GONE);
        mSettingsPanel.setVisibility(View.GONE);
        mMapPanel.setVisibility(View.VISIBLE);
        if (mCallbacks != null) mCallbacks.onSetMapOpen(true);
    }

    private void closeMap() {
        mMapOpen = false;
        mMapPanel.setVisibility(View.GONE);
        mBackdrop.setVisibility(View.VISIBLE);
        mMainPanel.setVisibility(View.VISIBLE);
        if (mCallbacks != null) mCallbacks.onSetMapOpen(false);
    }

    public boolean isVisible() {
        return mVisible;
    }

    public boolean handleBack() {
        if (!mVisible) return false;
        if (mMapOpen) {
            closeMap();
            return true;
        }
        if (mSettingsOpen) {
            closeSettings();
            return true;
        }
        if (mCallbacks != null) {
            mCallbacks.onResumeGame();
        }
        return true;
    }

    private void startPulse() {
        if (mDotPulse == null) {
            mDotPulse = ObjectAnimator.ofFloat(mAfkDot, "alpha", 1f, 0.35f);
            mDotPulse.setDuration(750L);
            mDotPulse.setRepeatMode(ValueAnimator.REVERSE);
            mDotPulse.setRepeatCount(ValueAnimator.INFINITE);
        }
        if (!mDotPulse.isRunning()) mDotPulse.start();
    }

    private void stopPulse() {
        if (mDotPulse != null && mDotPulse.isRunning()) {
            mDotPulse.cancel();
            mAfkDot.setAlpha(1f);
        }
    }

    public void destroy() {
        mHandler.removeCallbacksAndMessages(null);
        stopPulse();
    }
}
