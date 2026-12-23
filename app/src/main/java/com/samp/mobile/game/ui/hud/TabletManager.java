package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.samp.mobile.R;
import com.samp.mobile.launcher.util.ConfigValidator;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TabletManager {

    public interface Callbacks {
        void onCloseTablet();
        void onTabletAction(String appKey);
        void onExitGame();
        void onUnreadChanged(boolean hasUnread);
        void onApplySettings(
                int preset, int resolution, int drawDist, int shadows, int carRef, int fxQuality,
                int brightness, int atmosphere, int colorBoost,
                int sensitivity, boolean invertY, int steering, boolean vibration,
                int sfxVol, int musicVol, boolean mute,
                int fpsLimit, boolean autoAim
        );
    }

    private static class TileDef {
        final String key;
        final String label;
        final int iconRes;
        final int openDock; // >=0 switches dock tab instead of sending Packet 251
        final boolean highlight;

        TileDef(String key, String label, int iconRes, int openDock, boolean highlight) {
            this.key = key;
            this.label = label;
            this.iconRes = iconRes;
            this.openDock = openDock;
            this.highlight = highlight;
        }
    }

    private static class NotifItem {
        final String title;
        final String text;
        final String time;
        boolean unread;

        NotifItem(String title, String text, String time, boolean unread) {
            this.title = title;
            this.text = text;
            this.time = time;
            this.unread = unread;
        }
    }

    private static final TileDef[][] PAGES = new TileDef[][] {
        {
            new TileDef("info",      "Информация",   R.drawable.gc_tab_info,    -1, false),
            new TileDef("factions",  "Фракции",      R.drawable.gc_tab_faction, -1, false),
            new TileDef("event",     "Событие",      R.drawable.gc_tab_event,   -1, true),
            new TileDef("storm_cup", "Кубок Шторма", R.drawable.gc_tab_cup,     -1, false),
            new TileDef("donate",    "Донат",        R.drawable.gc_tab_donate,  -1, true),
            new TileDef("rewards",   "Добыча",       R.drawable.gc_tab_trophy,  -1, false),
            new TileDef("inventory", "Инвентарь",    R.drawable.gc_tab_bag,     -1, false),
            new TileDef("market",    "Маркетплейс",  R.drawable.gc_tab_shop,    -1, false),
            new TileDef("taxi",      "Вызов такси",  R.drawable.gc_tab_taxi,    -1, false),
            new TileDef("promo",     "Промокод",     R.drawable.gc_tab_promo,   -1, false),
            new TileDef("vehicles",  "Транспорт",    R.drawable.gc_tab_car,     -1, false),
            new TileDef("gps",       "Навигатор",    R.drawable.gc_tab_gps,     -1, false),
            new TileDef("family",    "Семья",        R.drawable.gc_tab_family,  -1, false),
            new TileDef("news",      "Новости",      R.drawable.gc_tab_news,    -1, false),
            new TileDef("anim",      "Анимация",     R.drawable.gc_tab_anim,    -1, false),
        },
        {
            new TileDef("jobs",      "Работа",       R.drawable.gc_tab_job,     -1, false),
            new TileDef("business",  "Бизнес",       R.drawable.gc_tab_biz,     -1, false),
            new TileDef("house",     "Жильё",        R.drawable.gc_tab_home,    -1, false),
            new TileDef("bank",      "Банк",         R.drawable.gc_tab_bank,    -1, false),
            new TileDef("phone",     "Телефон",      R.drawable.gc_tab_phone,   -1, false),
            new TileDef("report",    "Репорт",       R.drawable.gc_tab_report,  -1, false),
            new TileDef("rules",     "Правила",      R.drawable.gc_tab_rules,   -1, false),
            new TileDef("settings",  "Настройки",    R.drawable.gc_tab_gear,     2, false),
            null, null, null, null, null, null, null
        }
    };

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final FrameLayout mRoot;

    private final TextView mClock;
    private final TextView mPlayerNick;
    private final TextView mPlayerSub;
    private final TextView mLevelTitle;
    private final ProgressBar mXpBar;
    private final TextView mXpText;
    private final TextView mVersionText;

    private final ViewPager mTilesPager;
    private final View mDot0, mDot1;
    private final View mDotHit0, mDotHit1;
    private final LinearLayout mNotifList;
    private final View mDockNotifDot;

    private final View[] mPanes = new View[4];
    private final View[] mDockBtns = new View[4];
    private final View[] mDockBars = new View[4];
    private final ImageView[] mDockIcons = new ImageView[4];

    private final TextView mSetGfxBtn, mSetCtrlBtn, mSetSndBtn;
    private final View mPageGfx, mPageCtrl, mPageSnd;

    private final TextView[] mPresetBtns = new TextView[4];
    private final TextView[] mAtmoBtns = new TextView[4];
    private final TextView[] mSteerBtns = new TextView[3];

    private final SeekBar mSeekRes, mSeekDd, mSeekBri, mSeekBoost, mSeekSens, mSeekSfx, mSeekMusic;
    private final TextView mValRes, mValDd, mValBri, mValBoost, mValSens, mValSfx, mValMusic;
    private final TextView mBtnShadows, mBtnCarRef, mBtnFx, mBtnFps;
    private final SwitchCompat mSwitchAutoAim, mSwitchInvertY, mSwitchVib, mSwitchMute;

    private final TextView mExitBtn;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat mTimeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final List<NotifItem> mNotifications = new ArrayList<>();

    private final Typeface mFontBold;
    private final Typeface mFontMed;

    private boolean mVisible = false;
    private boolean mExitArmed = false;
    private boolean mSuppressUi = false;
    private int mCurrentPage = 0;

    // Profile cache
    private String mNick = "Игрок";
    private int mPlayerId = 0;
    private String mFamily = "";
    private int mLevel = 1;
    private int mXp = 0;
    private int mXpMax = 100;

    // Settings state
    private int mPreset = 2;
    private int mRes = 90;
    private int mDd = 85;
    private int mShadows = 2;
    private int mCarRef = 2;
    private int mFx = 2;
    private int mBri = 62;
    private int mAtmo = 2;
    private int mBoost = 55;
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

    private final Runnable mClockTick = new Runnable() {
        @Override
        public void run() {
            if (!mVisible) return;
            updateClock();
            mHandler.postDelayed(this, 15000L);
        }
    };
    private final Runnable mResetExitTask = this::resetExitButton;
    private final Runnable mDeferredApplyTask = this::applyNativeOnly;

    public TabletManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;

        mFontBold = ResourcesCompat.getFont(activity, R.font.montserrat_bold);
        mFontMed = ResourcesCompat.getFont(activity, R.font.montserrat_medium);

        mRoot = (FrameLayout) activity.getLayoutInflater().inflate(R.layout.tablet_overlay, null);
        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));

        mClock = mRoot.findViewById(R.id.tab_clock);
        mPlayerNick = mRoot.findViewById(R.id.tab_player_nick);
        mPlayerSub = mRoot.findViewById(R.id.tab_player_sub);
        mLevelTitle = mRoot.findViewById(R.id.tab_level_title);
        mXpBar = mRoot.findViewById(R.id.tab_xp_bar);
        mXpText = mRoot.findViewById(R.id.tab_xp_text);
        mVersionText = mRoot.findViewById(R.id.tab_version_text);

        mTilesPager = mRoot.findViewById(R.id.tab_tiles_pager);
        mDot0 = mRoot.findViewById(R.id.tab_dot_0);
        mDot1 = mRoot.findViewById(R.id.tab_dot_1);
        mDotHit0 = mRoot.findViewById(R.id.tab_dot_hit_0);
        mDotHit1 = mRoot.findViewById(R.id.tab_dot_hit_1);
        mNotifList = mRoot.findViewById(R.id.tab_notif_list);
        mDockNotifDot = mRoot.findViewById(R.id.tab_dock_notif_dot);

        mPanes[0] = mRoot.findViewById(R.id.tab_pane_home);
        mPanes[1] = mRoot.findViewById(R.id.tab_pane_notif);
        mPanes[2] = mRoot.findViewById(R.id.tab_pane_settings);
        mPanes[3] = mRoot.findViewById(R.id.tab_pane_exit);

        mDockBtns[0] = mRoot.findViewById(R.id.tab_dock_0);
        mDockBtns[1] = mRoot.findViewById(R.id.tab_dock_1);
        mDockBtns[2] = mRoot.findViewById(R.id.tab_dock_2);
        mDockBtns[3] = mRoot.findViewById(R.id.tab_dock_3);
        mDockBars[0] = mRoot.findViewById(R.id.tab_dock_bar_0);
        mDockBars[1] = mRoot.findViewById(R.id.tab_dock_bar_1);
        mDockBars[2] = mRoot.findViewById(R.id.tab_dock_bar_2);
        mDockBars[3] = mRoot.findViewById(R.id.tab_dock_bar_3);
        mDockIcons[0] = mRoot.findViewById(R.id.tab_dock_ico_0);
        mDockIcons[1] = mRoot.findViewById(R.id.tab_dock_ico_1);
        mDockIcons[2] = mRoot.findViewById(R.id.tab_dock_ico_2);
        mDockIcons[3] = mRoot.findViewById(R.id.tab_dock_ico_3);

        mSetGfxBtn = mRoot.findViewById(R.id.tab_set_gfx_btn);
        mSetCtrlBtn = mRoot.findViewById(R.id.tab_set_ctrl_btn);
        mSetSndBtn = mRoot.findViewById(R.id.tab_set_snd_btn);
        mPageGfx = mRoot.findViewById(R.id.tab_page_gfx);
        mPageCtrl = mRoot.findViewById(R.id.tab_page_ctrl);
        mPageSnd = mRoot.findViewById(R.id.tab_page_snd);

        mPresetBtns[0] = mRoot.findViewById(R.id.tab_preset_0);
        mPresetBtns[1] = mRoot.findViewById(R.id.tab_preset_1);
        mPresetBtns[2] = mRoot.findViewById(R.id.tab_preset_2);
        mPresetBtns[3] = mRoot.findViewById(R.id.tab_preset_3);

        mAtmoBtns[0] = mRoot.findViewById(R.id.tab_atmo_0);
        mAtmoBtns[1] = mRoot.findViewById(R.id.tab_atmo_1);
        mAtmoBtns[2] = mRoot.findViewById(R.id.tab_atmo_2);
        mAtmoBtns[3] = mRoot.findViewById(R.id.tab_atmo_3);

        mSteerBtns[0] = mRoot.findViewById(R.id.tab_steer_0);
        mSteerBtns[1] = mRoot.findViewById(R.id.tab_steer_1);
        mSteerBtns[2] = mRoot.findViewById(R.id.tab_steer_2);

        mSeekRes = mRoot.findViewById(R.id.tab_seek_res);
        mSeekDd = mRoot.findViewById(R.id.tab_seek_dd);
        mSeekBri = mRoot.findViewById(R.id.tab_seek_bri);
        mSeekBoost = mRoot.findViewById(R.id.tab_seek_boost);
        mSeekSens = mRoot.findViewById(R.id.tab_seek_sens);
        mSeekSfx = mRoot.findViewById(R.id.tab_seek_sfx);
        mSeekMusic = mRoot.findViewById(R.id.tab_seek_music);

        mValRes = mRoot.findViewById(R.id.tab_val_res);
        mValDd = mRoot.findViewById(R.id.tab_val_dd);
        mValBri = mRoot.findViewById(R.id.tab_val_bri);
        mValBoost = mRoot.findViewById(R.id.tab_val_boost);
        mValSens = mRoot.findViewById(R.id.tab_val_sens);
        mValSfx = mRoot.findViewById(R.id.tab_val_sfx);
        mValMusic = mRoot.findViewById(R.id.tab_val_music);

        mBtnShadows = mRoot.findViewById(R.id.tab_btn_shadows);
        mBtnCarRef = mRoot.findViewById(R.id.tab_btn_carref);
        mBtnFx = mRoot.findViewById(R.id.tab_btn_fx);
        mBtnFps = mRoot.findViewById(R.id.tab_btn_fps);

        mSwitchAutoAim = mRoot.findViewById(R.id.tab_switch_autoaim);
        mSwitchInvertY = mRoot.findViewById(R.id.tab_switch_inverty);
        mSwitchVib = mRoot.findViewById(R.id.tab_switch_vib);
        mSwitchMute = mRoot.findViewById(R.id.tab_switch_mute);

        mExitBtn = mRoot.findViewById(R.id.tab_btn_exit);

        try {
            PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            mVersionText.setText("GREEN CITY RP · v" + pi.versionName);
        } catch (Throwable ignored) {}

        bindActions();
        setupTilesPager();
        loadFromIni();
        syncUiFromState();
        renderNotifications();
        updateProfileUi();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, mActivity.getResources().getDisplayMetrics()));
    }

    private void bindActions() {
        mRoot.findViewById(R.id.tab_btn_close).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onCloseTablet();
        });
        mRoot.findViewById(R.id.tab_btn_resume).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onCloseTablet();
        });

        mExitBtn.setOnClickListener(v -> {
            if (!mExitArmed) {
                mExitArmed = true;
                mExitBtn.setText("ТОЧНО ВЫЙТИ?");
                mExitBtn.setTextColor(Color.WHITE);
                mExitBtn.setBackgroundResource(R.drawable.gc_btn_danger_armed);
                mHandler.removeCallbacks(mResetExitTask);
                mHandler.postDelayed(mResetExitTask, 3000L);
            } else {
                mHandler.removeCallbacks(mResetExitTask);
                if (mCallbacks != null) mCallbacks.onExitGame();
            }
        });

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            mDockBtns[i].setOnClickListener(v -> selectDock(idx));
        }

        mDotHit0.setOnClickListener(v -> mTilesPager.setCurrentItem(0, true));
        mDotHit1.setOnClickListener(v -> mTilesPager.setCurrentItem(1, true));

        mRoot.findViewById(R.id.tab_btn_mark_read).setOnClickListener(v -> {
            for (NotifItem item : mNotifications) item.unread = false;
            renderNotifications();
            updateUnreadBadge();
        });

        mSetGfxBtn.setOnClickListener(v -> selectSettingsTab(0));
        mSetCtrlBtn.setOnClickListener(v -> selectSettingsTab(1));
        mSetSndBtn.setOnClickListener(v -> selectSettingsTab(2));

        for (int i = 0; i < 4; i++) {
            final int preset = i;
            mPresetBtns[i].setOnClickListener(v -> applyPreset(preset));
        }
        for (int i = 0; i < 4; i++) {
            final int atmo = i;
            mAtmoBtns[i].setOnClickListener(v -> { mAtmo = atmo; mPreset = 4; syncChips(); applyAndSave(); });
        }
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            mSteerBtns[i].setOnClickListener(v -> { mSteer = mode; syncChips(); applyAndSave(); });
        }

        mBtnShadows.setOnClickListener(v -> { mShadows = (mShadows + 1) % 3; mPreset = 4; syncChips(); applyAndSave(); });
        mBtnCarRef.setOnClickListener(v -> { mCarRef = (mCarRef + 1) % 4; mPreset = 4; syncChips(); applyAndSave(); });
        mBtnFx.setOnClickListener(v -> { mFx = (mFx + 1) % 4; mPreset = 4; syncChips(); applyAndSave(); });
        mBtnFps.setOnClickListener(v -> {
            int nextIdx = 0;
            for (int i = 0; i < mFpsChoices.length; i++) {
                if (mFpsChoices[i] == mFps) { nextIdx = (i + 1) % mFpsChoices.length; break; }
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

    private void setupTilesPager() {
        final View[] pageViews = new View[PAGES.length];
        for (int i = 0; i < PAGES.length; i++) {
            pageViews[i] = buildTilesPageView(i);
        }
        mTilesPager.setAdapter(new PagerAdapter() {
            @Override
            public int getCount() {
                return pageViews.length;
            }

            @Override
            public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
                return view == object;
            }

            @NonNull
            @Override
            public Object instantiateItem(@NonNull ViewGroup container, int position) {
                View v = pageViews[position];
                if (v.getParent() != null) {
                    ((ViewGroup) v.getParent()).removeView(v);
                }
                container.addView(v, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                return v;
            }

            @Override
            public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
                container.removeView((View) object);
            }
        });
        mTilesPager.setOffscreenPageLimit(PAGES.length);
        mTilesPager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
            @Override
            public void onPageSelected(int position) {
                updatePagerDots(position);
            }
        });
        updatePagerDots(0);
    }

    private void updatePagerDots(int pageIdx) {
        mCurrentPage = pageIdx;
        ViewGroup.LayoutParams p0 = mDot0.getLayoutParams();
        ViewGroup.LayoutParams p1 = mDot1.getLayoutParams();
        p0.width = dp(pageIdx == 0 ? 22 : 7);
        p1.width = dp(pageIdx == 1 ? 22 : 7);
        mDot0.setLayoutParams(p0);
        mDot1.setLayoutParams(p1);
        mDot0.setBackgroundResource(pageIdx == 0 ? R.drawable.gc_tablet_dot_active : R.drawable.gc_tablet_dot_idle);
        mDot1.setBackgroundResource(pageIdx == 1 ? R.drawable.gc_tablet_dot_active : R.drawable.gc_tablet_dot_idle);
    }

    private View buildTilesPageView(int pageIdx) {
        LinearLayout page = new LinearLayout(mActivity);
        page.setOrientation(LinearLayout.VERTICAL);
        TileDef[] items = PAGES[pageIdx];
        int gap = dp(8);

        for (int r = 0; r < 3; r++) {
            LinearLayout row = new LinearLayout(mActivity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            if (r > 0) rlp.topMargin = gap;
            row.setLayoutParams(rlp);

            for (int c = 0; c < 5; c++) {
                TileDef def = items[r * 5 + c];
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) clp.leftMargin = gap;

                if (def == null) {
                    View spacer = new View(mActivity);
                    spacer.setLayoutParams(clp);
                    spacer.setVisibility(View.INVISIBLE);
                    row.addView(spacer);
                    continue;
                }

                LinearLayout tile = new LinearLayout(mActivity);
                tile.setLayoutParams(clp);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackgroundResource(R.drawable.gc_tablet_tile);
                tile.setClickable(true);
                tile.setFocusable(false);
                tile.setPadding(dp(4), dp(4), dp(4), dp(4));

                ImageView ico = new ImageView(mActivity);
                int icoSize = def.highlight ? dp(40) : dp(36);
                ico.setLayoutParams(new LinearLayout.LayoutParams(icoSize, icoSize));
                ico.setScaleType(ImageView.ScaleType.FIT_CENTER);
                ico.setImageResource(def.iconRes);

                TextView label = new TextView(mActivity);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = dp(4);
                label.setLayoutParams(tlp);
                label.setGravity(Gravity.CENTER);
                label.setMaxLines(1);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setText(def.label);
                label.setTextColor(Color.parseColor("#FFE8EFF1"));
                label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                if (mFontMed != null) label.setTypeface(mFontMed);

                tile.addView(ico);
                tile.addView(label);

                tile.setOnClickListener(v -> {
                    v.animate().cancel();
                    v.setScaleX(0.94f);
                    v.setScaleY(0.94f);
                    v.animate().scaleX(1f).scaleY(1f).setDuration(90L).start();
                    if (def.openDock >= 0) {
                        selectDock(def.openDock);
                    } else if (mCallbacks != null) {
                        mCallbacks.onTabletAction(def.key);
                    }
                });

                row.addView(tile);
            }
            page.addView(row);
        }
        return page;
    }

    private void selectDock(int idx) {
        int activeTint = Color.parseColor("#FF22D471");
        for (int i = 0; i < 4; i++) {
            boolean active = (i == idx);
            mPanes[i].setVisibility(active ? View.VISIBLE : View.GONE);
            mDockBtns[i].setBackgroundResource(active ? R.drawable.gc_tablet_dock_active : 0);
            mDockBars[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            if (active) {
                mDockIcons[i].setColorFilter(activeTint);
            } else {
                mDockIcons[i].clearColorFilter();
            }
        }
        if (idx == 1) {
            renderNotifications();
        }
    }

    private void selectSettingsTab(int idx) {
        mPageGfx.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        mPageCtrl.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        mPageSnd.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);

        TextView[] btns = { mSetGfxBtn, mSetCtrlBtn, mSetSndBtn };
        for (int i = 0; i < 3; i++) {
            boolean act = (i == idx);
            btns[i].setBackgroundResource(act ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            btns[i].setTextColor(Color.parseColor(act ? "#FF34D399" : "#FF9AA5B4"));
        }
    }

    public void addNotification(String title, String text) {
        String cleanTitle = TextUtils.isEmpty(title) ? "GREEN CITY RP" : title;
        String cleanText = text == null ? "" : text;
        String time = mTimeFmt.format(new Date());
        mNotifications.add(0, new NotifItem(cleanTitle, cleanText, time, true));
        while (mNotifications.size() > 30) {
            mNotifications.remove(mNotifications.size() - 1);
        }
        if (mVisible) {
            renderNotifications();
        }
        updateUnreadBadge();
    }

    public void updateProfileData(int level, int xp, int xpMax, String family) {
        if (level > 0) mLevel = level;
        if (xp >= 0) mXp = xp;
        if (xpMax > 0) mXpMax = xpMax;
        if (family != null) mFamily = family.trim();
        updateProfileUi();
    }

    private void updateProfileUi() {
        mPlayerNick.setText(TextUtils.isEmpty(mNick) ? "Игрок" : mNick);
        if (!TextUtils.isEmpty(mFamily)) {
            mPlayerSub.setText("Семья: " + mFamily + "  ·  ID " + mPlayerId);
        } else {
            mPlayerSub.setText("ID: " + mPlayerId + "  ·  Сервер Москва");
        }
        mLevelTitle.setText("Уровень " + Math.max(1, mLevel));
        int maxVal = Math.max(1, mXpMax);
        int pct = Math.max(0, Math.min(100, Math.round((mXp * 100f) / maxVal)));
        mXpBar.setProgress(pct);
        mXpText.setText(mXp + " / " + maxVal);
    }

    private void renderNotifications() {
        mNotifList.removeAllViews();
        if (mNotifications.isEmpty()) {
            addNotifCard("GREEN CITY RP", "Добро пожаловать на сервер Москва! Здесь будут появляться уведомления.", mTimeFmt.format(new Date()), false);
            return;
        }
        for (NotifItem item : mNotifications) {
            addNotifCard(item.title, item.text, item.time, item.unread);
        }
    }

    private void addNotifCard(String title, String text, String time, boolean unread) {
        LinearLayout card = new LinearLayout(mActivity);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(7);
        card.setLayoutParams(clp);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(unread ? R.drawable.gc_tablet_notif_unread : R.drawable.gc_tablet_notif_read);
        card.setPadding(dp(12), dp(9), dp(12), dp(9));

        View dot = new View(mActivity);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(10);
        dot.setLayoutParams(dlp);
        dot.setBackgroundResource(unread ? R.drawable.gc_hud_online_dot : R.drawable.gc_tablet_dot_idle);

        LinearLayout body = new LinearLayout(mActivity);
        body.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.setOrientation(LinearLayout.VERTICAL);

        TextView tvTitle = new TextView(mActivity);
        tvTitle.setText(title);
        tvTitle.setTextColor(Color.WHITE);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        if (mFontBold != null) tvTitle.setTypeface(mFontBold);

        TextView tvText = new TextView(mActivity);
        tvText.setText(text);
        tvText.setTextColor(Color.parseColor("#FFB0C1C6"));
        tvText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        if (mFontMed != null) tvText.setTypeface(mFontMed);

        body.addView(tvTitle);
        if (!TextUtils.isEmpty(text)) body.addView(tvText);

        TextView tvTime = new TextView(mActivity);
        tvTime.setText(time);
        tvTime.setTextColor(Color.parseColor("#FF8FA3A8"));
        tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);

        card.addView(dot);
        card.addView(body);
        card.addView(tvTime);
        mNotifList.addView(card);
    }

    private void updateUnreadBadge() {
        boolean any = false;
        for (NotifItem item : mNotifications) {
            if (item.unread) { any = true; break; }
        }
        mDockNotifDot.setVisibility(any ? View.VISIBLE : View.GONE);
        if (mCallbacks != null) mCallbacks.onUnreadChanged(any);
    }

    public void show(String nick, int playerId) {
        mNick = TextUtils.isEmpty(nick) ? "Игрок" : nick;
        mPlayerId = playerId;
        mVisible = true;
        resetExitButton();
        updateClock();
        updateProfileUi();
        loadFromIni();
        syncUiFromState();
        selectDock(0);
        mTilesPager.setCurrentItem(mCurrentPage, false);
        updatePagerDots(mCurrentPage);
        renderNotifications();
        mRoot.setVisibility(View.VISIBLE);
        mHandler.removeCallbacks(mClockTick);
        mHandler.postDelayed(mClockTick, 15000L);
    }

    public void hide() {
        mVisible = false;
        resetExitButton();
        mHandler.removeCallbacks(mClockTick);
        mHandler.removeCallbacks(mResetExitTask);
        mHandler.removeCallbacks(mDeferredApplyTask);
        mRoot.setVisibility(View.GONE);
    }

    public boolean isVisible() {
        return mVisible;
    }

    public boolean handleBack() {
        if (!mVisible) return false;
        if (mCallbacks != null) mCallbacks.onCloseTablet();
        return true;
    }

    public void destroy() {
        mHandler.removeCallbacksAndMessages(null);
    }

    private void updateClock() {
        mClock.setText(mTimeFmt.format(new Date()));
    }

    private void resetExitButton() {
        mExitArmed = false;
        mExitBtn.setText("ВЫЙТИ");
        mExitBtn.setTextColor(Color.parseColor("#FFFFADB5"));
        mExitBtn.setBackgroundResource(R.drawable.gc_btn_danger);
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
            case 0: mRes = 60; mDd = 45; mShadows = 0; mCarRef = 0; mFx = 0; mBri = 60; mAtmo = 0; mBoost = 35; mFps = 60; break;
            case 1: mRes = 80; mDd = 65; mShadows = 1; mCarRef = 1; mFx = 1; mBri = 60; mAtmo = 2; mBoost = 45; mFps = 60; break;
            case 2: mRes = 90; mDd = 85; mShadows = 2; mCarRef = 2; mFx = 2; mBri = 62; mAtmo = 2; mBoost = 55; mFps = 60; break;
            case 3: mRes = 100; mDd = 100; mShadows = 2; mCarRef = 3; mFx = 3; mBri = 64; mAtmo = 1; mBoost = 75; mFps = 60; break;
        }
        syncUiFromState();
        applyAndSave();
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
            mCarRef = getInt(wini, "graphics", "car_reflections", 2);
            mFx = getInt(wini, "graphics", "fx_quality", 2);
            mBri = getInt(wini, "graphics", "brightness", 62);
            mAtmo = getInt(wini, "graphics", "atmosphere", 2);
            mBoost = getInt(wini, "graphics", "color_boost", 55);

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
}
