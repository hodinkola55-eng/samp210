package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.core.content.res.ResourcesCompat;

import com.samp.mobile.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Native Green City RP Admin & Helper Suite overlay (Packet 251: S->C 245, C->S 246).
 * Each command (/sp, /rep, /apanel) opens its own clean window — NO fake switcher bar.
 * Mode 0: hidden
 * Mode 1: compact edge-hugging /sp spectate (~90% screen open, camera & chat live)
 * Mode 2: modal /rep workspace or 6-tab /apanel (pad locked, chat hidden)
 */
public class AdminOverlayManager {
    private static final String TAG = "AdminOverlay";

    public static final int MODE_HIDDEN = 0;
    public static final int MODE_SPEC = 1;
    public static final int MODE_MODAL = 2;

    private static final int COL_BG_SCRIM = Color.parseColor("#BA050A0C");
    private static final int COL_GLASS = Color.parseColor("#D60B1114");
    private static final int COL_GLASS_SOLID = Color.parseColor("#F40C1215");
    private static final int COL_CARD = Color.parseColor("#12FFFFFF");
    private static final int COL_BORDER = Color.parseColor("#26FFFFFF");
    private static final int COL_BORDER_G = Color.parseColor("#781ED760");
    private static final int COL_GREEN = Color.parseColor("#1ED760");
    private static final int COL_GREEN_DIM = Color.parseColor("#281ED760");
    private static final int COL_GREEN_TXT = Color.parseColor("#6EFFAE");
    private static final int COL_AMBER = Color.parseColor("#F5B336");
    private static final int COL_AMBER_DIM = Color.parseColor("#2BF5B336");
    private static final int COL_AMBER_TXT = Color.parseColor("#FCD34D");
    private static final int COL_RED = Color.parseColor("#EF4444");
    private static final int COL_RED_DIM = Color.parseColor("#2EEF4444");
    private static final int COL_RED_TXT = Color.parseColor("#FCA5A5");
    private static final int COL_BLUE = Color.parseColor("#38BDF8");
    private static final int COL_BLUE_DIM = Color.parseColor("#2638BDF8");
    private static final int COL_BLUE_TXT = Color.parseColor("#7DD3FC");
    private static final int COL_TEXT = Color.parseColor("#F2F7F5");
    private static final int COL_MUTED = Color.parseColor("#93A7A2");

    private static final String[] REP_TEMPLATE_CATS = {"Жалобы", "Вопросы", "Отказ"};
    private static final String[][] REP_TEMPLATES = {
            {
                    "Принял вашу жалобу, начинаю наблюдение за игроком.",
                    "Нарушитель получил наказание. Приятной игры!",
                    "Указанный игрок не нарушает правил в данный момент.",
                    "Недостаточно доказательств. Оформите жалобу со скриншотами."
            },
            {
                    "Используйте /gps для быстрого маршрута к нужному месту.",
                    "Список команд и помощи доступен через /menu и /help.",
                    "Подробности по работе доступны в центре занятости (/gps).",
                    "Технические обращения принимаются в поддержке проекта."
            },
            {
                    "Укажите корректный ID игрока и суть жалобы.",
                    "Не спамьте в репорт — ваша заявка уже в очереди.",
                    "По данному вопросу администрация не вмешивается (RP-ситуация).",
                    "Обращение не по теме. Закрываю тикет."
            }
    };

    // Exact verified Atrium coordinates from multirium.pwn
    private static final String[][] TP_PRESETS = {
            {"Автовокзал МСК", "2217.58", "1769.91", "12.03", "0", "0"},
            {"Вокзал СПб", "-2046.05", "-1217.36", "10.73", "0", "0"},
            {"Правительство МСК", "1580.82", "807.13", "12.21", "0", "0"},
            {"МВД МСК", "1192.76", "722.48", "12.12", "0", "0"},
            {"ФСБ МСК", "1046.35", "673.74", "12.16", "0", "0"},
            {"Банк МСК", "1935.91", "1388.09", "12.02", "0", "0"},
            {"Больница СПб", "-2499.69", "-781.09", "12.04", "0", "0"},
            {"Автошкола МСК", "2098.60", "1420.36", "12.21", "0", "0"},
            {"Красная площадь", "1293.97", "1403.65", "36.88", "0", "0"},
            {"Москва-Сити", "528.95", "276.65", "12.09", "0", "0"},
            {"Автосалон 1", "-258.28", "1029.06", "12.16", "0", "0"},
            {"АЗС МСК (север)", "1438.79", "142.93", "12.12", "0", "0"}
    };

    // Verified REAL Atrium cars.img / gta3.img models & CRMP display names!
    private static final String[][] VEH_PRESETS = {
            {"BMW M5 F90", "596"},
            {"Audi RS5", "411"},
            {"Nissan GT-R R35", "541"},
            {"BMW X7 M50i", "579"},
            {"Mercedes G63", "546"},
            {"Camry XV70", "572"},
            {"BMW M1000RR", "522"},
            {"Faggio (мопед)", "510"}
    };

    private static final String[] FACTION_LIST = {
            "Правительство", "МВД", "ФСБ", "Армия (ВВС)",
            "Больница", "ВГТРК / СМИ", "Автошкола", "МЧС / Службы"
    };

    public interface Callbacks {
        void onAdminAction(JSONObject payload);
        void onModeChanged(int mode);
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final float mDensity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Typeface mFontBold;
    private final Typeface mFontMed;
    private final Bitmap mCrestBitmap;

    private final FrameLayout mRoot;
    private final FrameLayout mSpecView;
    private final FrameLayout mPanelShell;
    private final LinearLayout mPanelHeader;
    private final FrameLayout mPanelBody;
    private final FrameLayout mModalLayer;
    private final TextView mToastView;

    // Compact /sp views
    private TextView mSpTitle;
    private TextView mSpHp;
    private TextView mSpArm;
    private TextView mSpSpd;
    private TextView mSpPing;
    private final List<View> mSpHideable = new ArrayList<>();
    private LinearLayout mSpDrawer;
    private TextView mDrHpLbl, mDrArmLbl, mDrHunLbl, mDrIpBtn;
    private ProgressBar mDrHpBar, mDrArmBar, mDrHunBar;
    private LinearLayout mDrKvHost;
    private LinearLayout mSpChatPop;
    private LinearLayout mAChatList;
    private ScrollView mAChatScroll;
    private EditText mAChatInput;
    private boolean mCleanHud = false;
    private boolean mShowIp = false;

    // State
    private int mMode = MODE_HIDDEN;
    private String mActiveView = "spec";
    private int mMyRank = 1;

    private JSONObject mSpecTarget = new JSONObject();
    private final List<JSONObject> mAChatLines = new ArrayList<>();

    private int mRepFilter = 0;
    private int mRepOpen = 0, mRepWork = 0, mRepDone = 0;
    private JSONArray mRepItems = new JSONArray();
    private JSONArray mRepStaff = new JSONArray();
    private int mSelectedRepId = -1;
    private int mTplCat = 0;

    private int mApTab = 0;
    private String mApPlayerQuery = "";
    private int mApOnline = 0, mApMaxPlayers = 1000, mApBonus = 1;
    private int mApHour = 12, mApMinute = 0, mApWeather = 1, mApAutoWeather = 1, mApChatLocked = 0;
    private int mApWarnsTot = 0, mApBansTot = 0, mApMutesAct = 0, mApJailsAct = 0;
    private JSONArray mApPlayers = new JSONArray();
    private JSONArray mApActivePunish = new JSONArray();
    private JSONArray mApPunishLog = new JSONArray();

    private final Runnable mHideToastTask;

    public AdminOverlayManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
        mDensity = activity.getResources().getDisplayMetrics().density;
        mFontBold = safeFont(activity, R.font.montserrat_black, Typeface.DEFAULT_BOLD);
        mFontMed = safeFont(activity, R.font.muller_medium, Typeface.DEFAULT);
        mCrestBitmap = loadCrestBitmap(activity);

        mRoot = new FrameLayout(activity);
        mRoot.setVisibility(View.GONE);
        mRoot.setBackgroundColor(Color.TRANSPARENT);

        // /sp view
        mSpecView = new FrameLayout(activity);
        mSpecView.setVisibility(View.GONE);
        buildSpecView();
        mRoot.addView(mSpecView, new FrameLayout.LayoutParams(-1, -1));

        // Shared panel shell for /rep and /apanel (fills full screen with sleek 10dp inset — NO switcher bar!)
        LinearLayout panelCol = new LinearLayout(activity);
        panelCol.setOrientation(LinearLayout.VERTICAL);
        panelCol.setBackground(roundRect(COL_GLASS_SOLID, 14, COL_BORDER, 1));
        panelCol.setClickable(true);

        mPanelHeader = new LinearLayout(activity);
        mPanelHeader.setOrientation(LinearLayout.HORIZONTAL);
        mPanelHeader.setGravity(Gravity.CENTER_VERTICAL);
        mPanelHeader.setPadding(dp(12), dp(8), dp(10), dp(8));
        panelCol.addView(mPanelHeader, new LinearLayout.LayoutParams(-1, dp(48)));

        View hDiv = new View(activity);
        hDiv.setBackgroundColor(Color.parseColor("#1DFFFFFF"));
        panelCol.addView(hDiv, new LinearLayout.LayoutParams(-1, dp(1)));

        mPanelBody = new FrameLayout(activity);
        panelCol.addView(mPanelBody, new LinearLayout.LayoutParams(-1, 0, 1f));

        mPanelShell = new FrameLayout(activity);
        mPanelShell.setVisibility(View.GONE);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(-1, -1);
        panelLp.setMargins(dp(10), dp(10), dp(10), dp(10));
        mPanelShell.addView(panelCol, panelLp);
        mRoot.addView(mPanelShell, new FrameLayout.LayoutParams(-1, -1));

        // Modal layer
        mModalLayer = new FrameLayout(activity);
        mModalLayer.setVisibility(View.GONE);
        mModalLayer.setBackgroundColor(Color.parseColor("#BD030709"));
        mModalLayer.setClickable(true);
        mModalLayer.setOnClickListener(v -> closeModal());
        mRoot.addView(mModalLayer, new FrameLayout.LayoutParams(-1, -1));

        // Toast pill
        mToastView = new TextView(activity);
        mToastView.setVisibility(View.GONE);
        mToastView.setTypeface(mFontBold);
        mToastView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        mToastView.setTextColor(COL_TEXT);
        mToastView.setGravity(Gravity.CENTER);
        mToastView.setPadding(dp(14), dp(7), dp(14), dp(7));
        mToastView.setBackground(roundRect(Color.parseColor("#F2091013"), 99, COL_GREEN, 1));
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        toastLp.topMargin = dp(14);
        mRoot.addView(mToastView, toastLp);

        mHideToastTask = () -> mToastView.setVisibility(View.GONE);
        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));
    }

    public boolean isVisible() {
        return mMode != MODE_HIDDEN;
    }

    public boolean isModalOpen() {
        return mMode == MODE_MODAL;
    }

    public int getMode() {
        return mMode;
    }

    public boolean handleBack() {
        if (mMode == MODE_HIDDEN) return false;
        if (mModalLayer.getVisibility() == View.VISIBLE) {
            closeModal();
            return true;
        }
        if (mMode == MODE_SPEC && mSpDrawer.getVisibility() == View.VISIBLE) {
            mSpDrawer.setVisibility(View.GONE);
            return true;
        }
        if (mMode == MODE_SPEC && mSpChatPop.getVisibility() == View.VISIBLE) {
            mSpChatPop.setVisibility(View.GONE);
            return true;
        }
        onCloseClicked();
        return true;
    }

    public void destroy() {
        mHandler.removeCallbacksAndMessages(null);
        if (mCrestBitmap != null && !mCrestBitmap.isRecycled()) {
            mCrestBitmap.recycle();
        }
    }

    private void onCloseClicked() {
        if (mMode == MODE_SPEC) {
            sendAct("spec_exit");
        } else {
            sendAct("close");
        }
        setMode(MODE_HIDDEN, mActiveView);
    }

    public void handleServerJson(String json) {
        if (TextUtils.isEmpty(json)) return;
        try {
            JSONObject obj = new JSONObject(json);
            String mode = obj.optString("mode", "");
            if ("hide".equals(mode)) {
                closeModal();
                setMode(MODE_HIDDEN, mActiveView);
                return;
            }
            if ("toast".equals(mode)) {
                boolean ok = obj.optInt("ok", 1) != 0;
                showToast(obj.optString("text", ""), !ok);
                return;
            }
            if ("achat".equals(mode)) {
                JSONObject line = obj.optJSONObject("line");
                if (line != null) {
                    mAChatLines.add(line);
                    while (mAChatLines.size() > 16) mAChatLines.remove(0);
                    renderAChatLines();
                }
                return;
            }
            if (obj.has("myRank")) mMyRank = obj.optInt("myRank", mMyRank);

            if ("spec".equals(mode)) {
                JSONObject t = obj.optJSONObject("t");
                if (t != null) mSpecTarget = t;
                JSONArray ach = obj.optJSONArray("achat");
                if (ach != null) {
                    mAChatLines.clear();
                    for (int i = 0; i < ach.length(); i++) {
                        JSONObject l = ach.optJSONObject(i);
                        if (l != null) mAChatLines.add(l);
                    }
                }
                mCleanHud = false;
                mSpDrawer.setVisibility(View.GONE);
                mSpChatPop.setVisibility(View.GONE);
                closeModal();
                renderSpecData();
                renderAChatLines();
                setMode(MODE_SPEC, "spec");
                return;
            }
            if ("spec_tick".equals(mode)) {
                if (mMode != MODE_SPEC) return;
                JSONObject t = obj.optJSONObject("t");
                if (t != null) {
                    mSpecTarget = t;
                    renderSpecData();
                }
                return;
            }
            if ("reports".equals(mode)) {
                mRepFilter = obj.optInt("filter", mRepFilter);
                mRepOpen = obj.optInt("open", 0);
                mRepWork = obj.optInt("work", 0);
                mRepDone = obj.optInt("done", 0);
                JSONArray arr = obj.optJSONArray("items");
                mRepItems = arr != null ? arr : new JSONArray();
                JSONArray st = obj.optJSONArray("staff");
                mRepStaff = st != null ? st : new JSONArray();
                if (!containsRepId(mSelectedRepId)) {
                    mSelectedRepId = mRepItems.length() > 0 ? mRepItems.optJSONObject(0).optInt("id", -1) : -1;
                }
                setMode(MODE_MODAL, "reports");
                renderReportsPanel();
                return;
            }
            if ("apanel".equals(mode)) {
                mApOnline = obj.optInt("online", 0);
                mApMaxPlayers = obj.optInt("maxPlayers", 1000);
                mApBonus = obj.optInt("bonus", 1);
                mApHour = obj.optInt("hour", 12);
                mApMinute = obj.optInt("minute", 0);
                mApWeather = obj.optInt("weather", 1);
                mApAutoWeather = obj.optInt("autoWeather", 1);
                mApChatLocked = obj.optInt("chatLocked", 0);
                mApWarnsTot = obj.optInt("warnsTotal", 0);
                mApBansTot = obj.optInt("bansTotal", 0);
                mApMutesAct = obj.optInt("mutesActive", 0);
                mApJailsAct = obj.optInt("jailsActive", 0);
                JSONArray pls = obj.optJSONArray("players");
                mApPlayers = pls != null ? pls : new JSONArray();
                JSONArray actP = obj.optJSONArray("activePunish");
                mApActivePunish = actP != null ? actP : new JSONArray();
                JSONArray logP = obj.optJSONArray("punish");
                mApPunishLog = logP != null ? logP : new JSONArray();
                setMode(MODE_MODAL, "apanel");
                renderApanel();
            }
        } catch (Throwable t) {
            Log.w(TAG, "handleServerJson error", t);
        }
    }

    private void setMode(int newMode, String activeView) {
        int prev = mMode;
        mMode = newMode;
        mActiveView = activeView;
        if (newMode == MODE_HIDDEN) {
            mRoot.setVisibility(View.GONE);
            mSpecView.setVisibility(View.GONE);
            mPanelShell.setVisibility(View.GONE);
            closeModal();
        } else if (newMode == MODE_SPEC) {
            mRoot.setVisibility(View.VISIBLE);
            mRoot.setBackgroundColor(Color.TRANSPARENT);
            mRoot.setClickable(false);
            mSpecView.setVisibility(View.VISIBLE);
            mPanelShell.setVisibility(View.GONE);
        } else {
            mRoot.setVisibility(View.VISIBLE);
            mRoot.setBackgroundColor(COL_BG_SCRIM);
            mRoot.setClickable(true);
            mSpecView.setVisibility(View.GONE);
            mPanelShell.setVisibility(View.VISIBLE);
        }
        if (prev != newMode && mCallbacks != null) {
            mCallbacks.onModeChanged(newMode);
        }
    }

    // ==================== COMPACT /sp VIEW ====================

    private void buildSpecView() {
        // Slim top target capsule ONLY
        LinearLayout pill = makeRow();
        pill.setPadding(dp(10), 0, dp(10), 0);
        pill.setBackground(roundRect(COL_GLASS, 99, COL_BORDER_G, 1));
        pill.setClickable(true);

        View recDot = new View(mActivity);
        recDot.setBackground(roundRect(COL_RED, 99, 0, 0));
        pill.addView(recDot, fixedLp(7, 7, 0, 6));

        View prevBtn = makeIconBtn(R.drawable.gc_adm_ic_prev, COL_TEXT, 14, v -> sendSpecStep(-1));
        mSpHideable.add(prevBtn);
        pill.addView(prevBtn, fixedLp(24, 24, 0, 4));

        mSpTitle = makeText("[0] —", 10.5f, COL_TEXT, true);
        mSpTitle.setSingleLine(true);
        mSpTitle.setEllipsize(TextUtils.TruncateAt.END);
        mSpTitle.setMaxWidth(dp(170));
        pill.addView(mSpTitle, wrapLp(0, 8));

        mSpHp = makeText("HP 100", 9.5f, COL_RED_TXT, true);
        mSpArm = makeText("Бр 0", 9.5f, COL_BLUE_TXT, true);
        mSpSpd = makeText("0 км/ч", 9.5f, COL_MUTED, false);
        mSpPing = makeText("0 ms", 9.5f, COL_MUTED, false);
        mSpHp.setSingleLine(true);
        mSpArm.setSingleLine(true);
        mSpSpd.setSingleLine(true);
        mSpPing.setSingleLine(true);
        pill.addView(mSpHp, wrapLp(0, 7));
        pill.addView(mSpArm, wrapLp(0, 7));
        pill.addView(mSpSpd, wrapLp(0, 7));
        pill.addView(mSpPing, wrapLp(0, 6));
        mSpHideable.add(mSpSpd);
        mSpHideable.add(mSpPing);

        View nextBtn = makeIconBtn(R.drawable.gc_adm_ic_next, COL_TEXT, 14, v -> sendSpecStep(1));
        mSpHideable.add(nextBtn);
        pill.addView(nextBtn, fixedLp(24, 24, 0, 0));

        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(-2, dp(34), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pillLp.setMargins(dp(12), dp(8), dp(12), 0);
        mSpecView.addView(pill, pillLp);

        // Single slim bottom action dock with explicit Exit (X) button
        HorizontalScrollView dockScroll = new HorizontalScrollView(mActivity);
        dockScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout dock = makeRow();
        dock.setPadding(dp(7), dp(5), dp(7), dp(5));
        dock.setBackground(roundRect(COL_GLASS, 12, COL_BORDER, 1));
        dock.setClickable(true);

        View[] quickBtns = {
                makeDockBtn(R.drawable.gc_adm_ic_slap, "Слап", COL_TEXT, COL_CARD, COL_BORDER, v -> sendPidAct("slap")),
                makeDockBtn(R.drawable.gc_adm_ic_freeze, "Фриз", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendPidAct("freeze")),
                makeDockBtn(R.drawable.gc_adm_ic_heal, "Хилл", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendPidAct("heal")),
                makeDockBtn(R.drawable.gc_adm_ic_goto, "ТП", COL_TEXT, COL_CARD, COL_BORDER, v -> sendPidAct("goto")),
                makeDockBtn(R.drawable.gc_adm_ic_wrench, "Авто", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendPidAct("fixveh"))
        };
        for (View b : quickBtns) {
            mSpHideable.add(b);
            dock.addView(b, wrapHLp(dp(28), 0, 4));
        }
        View sep1 = makeSep();
        mSpHideable.add(sep1);
        dock.addView(sep1, sepLp());

        View[] pBtns = {
                makeBtn("Мут", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("mute", curSpecPid(), curSpecNick())),
                makeBtn("ДМГ", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("jail", curSpecPid(), curSpecNick())),
                makeBtn("Варн", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("warn", curSpecPid(), curSpecNick())),
                makeBtn("Кик", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("kick", curSpecPid(), curSpecNick())),
                makeBtn("Бан", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("ban", curSpecPid(), curSpecNick()))
        };
        for (View b : pBtns) {
            mSpHideable.add(b);
            dock.addView(b, wrapHLp(dp(28), 0, 4));
        }
        View sep2 = makeSep();
        mSpHideable.add(sep2);
        dock.addView(sep2, sepLp());

        View chatBtn = makeDockBtn(R.drawable.gc_adm_ic_chat, "/a", COL_TEXT, COL_CARD, COL_BORDER, v -> togglePopover(mSpChatPop));
        View infoBtn = makeDockBtn(R.drawable.gc_adm_ic_info, "Инфо", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> togglePopover(mSpDrawer));
        mSpHideable.add(chatBtn);
        mSpHideable.add(infoBtn);
        dock.addView(chatBtn, wrapHLp(dp(28), 0, 4));
        dock.addView(infoBtn, wrapHLp(dp(28), 0, 4));

        View eyeBtn = makeIconBtn(R.drawable.gc_adm_ic_eye, COL_TEXT, 14, v -> toggleCleanHud());
        eyeBtn.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
        dock.addView(eyeBtn, fixedLp(28, 28, 0, 4));

        View exitBtn = makeIconBtn(R.drawable.gc_adm_ic_close, COL_RED_TXT, 13, v -> onCloseClicked());
        exitBtn.setBackground(roundRect(COL_RED_DIM, 8, COL_RED, 1));
        dock.addView(exitBtn, fixedLp(28, 28, 0, 0));

        dockScroll.addView(dock);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dockLp.setMargins(dp(10), 0, dp(10), dp(8));
        mSpecView.addView(dockScroll, dockLp);

        // Collapsible right Info Drawer
        mSpDrawer = new LinearLayout(mActivity);
        mSpDrawer.setOrientation(LinearLayout.VERTICAL);
        mSpDrawer.setPadding(dp(11), dp(10), dp(11), dp(10));
        mSpDrawer.setBackground(roundRect(COL_GLASS_SOLID, 12, COL_BORDER, 1));
        mSpDrawer.setVisibility(View.GONE);
        mSpDrawer.setClickable(true);

        LinearLayout dHead = makeRow();
        dHead.addView(makeText("ИНФО ОБ ИГРОКЕ", 9f, COL_GREEN_TXT, true), weightLp(1f, -2, 0, 0));
        dHead.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 12, v -> mSpDrawer.setVisibility(View.GONE)), fixedLp(24, 24, 0, 0));
        mSpDrawer.addView(dHead, rowLp(0, 4));

        mDrHpLbl = makeText("HP: 100/100", 9f, COL_MUTED, true);
        mDrHpBar = makeBar(COL_RED);
        mDrArmLbl = makeText("Броня: 0/100", 9f, COL_MUTED, true);
        mDrArmBar = makeBar(COL_BLUE);
        mDrHunLbl = makeText("Сытость: 100/100", 9f, COL_MUTED, true);
        mDrHunBar = makeBar(COL_AMBER);
        mSpDrawer.addView(mDrHpLbl, rowLp(2, 2));
        mSpDrawer.addView(mDrHpBar, new LinearLayout.LayoutParams(-1, dp(5)));
        mSpDrawer.addView(mDrArmLbl, rowLp(5, 2));
        mSpDrawer.addView(mDrArmBar, new LinearLayout.LayoutParams(-1, dp(5)));
        mSpDrawer.addView(mDrHunLbl, rowLp(5, 2));
        mSpDrawer.addView(mDrHunBar, new LinearLayout.LayoutParams(-1, dp(5)));

        ScrollView kvScroll = new ScrollView(mActivity);
        mDrKvHost = new LinearLayout(mActivity);
        mDrKvHost.setOrientation(LinearLayout.VERTICAL);
        kvScroll.addView(mDrKvHost);
        LinearLayout.LayoutParams kvLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        kvLp.topMargin = dp(6);
        mSpDrawer.addView(kvScroll, kvLp);

        LinearLayout dFoot = makeRow();
        mDrIpBtn = makeBtn("Показать IP", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> {
            mShowIp = !mShowIp;
            renderSpecData();
        });
        TextView spnBtn = makeBtn("Спавн", COL_TEXT, COL_CARD, COL_BORDER, v -> sendPidAct("spawn"));
        dFoot.addView(mDrIpBtn, weightLp(1f, dp(30), 0, 3));
        dFoot.addView(spnBtn, weightLp(1f, dp(30), 3, 0));
        mSpDrawer.addView(dFoot, rowLp(7, 0));

        FrameLayout.LayoutParams drLp = new FrameLayout.LayoutParams(dp(236), -1, Gravity.END);
        drLp.setMargins(0, dp(48), dp(10), dp(54));
        mSpecView.addView(mSpDrawer, drLp);

        // Collapsible /a Admin Chat Popover
        mSpChatPop = new LinearLayout(mActivity);
        mSpChatPop.setOrientation(LinearLayout.VERTICAL);
        mSpChatPop.setPadding(dp(10), dp(8), dp(10), dp(8));
        mSpChatPop.setBackground(roundRect(COL_GLASS_SOLID, 12, COL_BORDER, 1));
        mSpChatPop.setVisibility(View.GONE);
        mSpChatPop.setClickable(true);

        LinearLayout cHead = makeRow();
        cHead.addView(makeText("АДМИН-ЧАТ (/a)", 9f, COL_GREEN_TXT, true), weightLp(1f, -2, 0, 0));
        cHead.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 12, v -> mSpChatPop.setVisibility(View.GONE)), fixedLp(24, 24, 0, 0));
        mSpChatPop.addView(cHead, rowLp(0, 4));

        mAChatScroll = new ScrollView(mActivity);
        mAChatList = new LinearLayout(mActivity);
        mAChatList.setOrientation(LinearLayout.VERTICAL);
        mAChatScroll.addView(mAChatList);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(-1, dp(96));
        csLp.bottomMargin = dp(6);
        mSpChatPop.addView(mAChatScroll, csLp);

        LinearLayout cRow = makeRow();
        mAChatInput = makeInput("Сообщение в /a...");
        mAChatInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        mAChatInput.setOnEditorActionListener((tv, id, ev) -> { sendAChat(); return true; });
        cRow.addView(mAChatInput, weightLp(1f, dp(32), 0, 5));
        View sendBtn = makeIconBtn(R.drawable.gc_adm_ic_send, Color.parseColor("#052010"), 14, v -> sendAChat());
        sendBtn.setBackground(roundRect(COL_GREEN, 8, 0, 0));
        cRow.addView(sendBtn, fixedLp(32, 32, 0, 0));
        mSpChatPop.addView(cRow, rowLp(0, 0));

        FrameLayout.LayoutParams cpLp = new FrameLayout.LayoutParams(dp(308), -2, Gravity.START | Gravity.BOTTOM);
        cpLp.setMargins(dp(10), 0, 0, dp(54));
        mSpecView.addView(mSpChatPop, cpLp);
    }

    private void renderSpecData() {
        int id = mSpecTarget.optInt("id", 0);
        String nick = mSpecTarget.optString("nick", "—");
        int hp = clamp(mSpecTarget.optInt("hp", 0), 0, 100);
        int arm = clamp(mSpecTarget.optInt("arm", 0), 0, 100);
        int hun = clamp(mSpecTarget.optInt("hun", 0), 0, 100);
        int spd = mSpecTarget.optInt("spd", 0);
        int ping = mSpecTarget.optInt("ping", 0);
        int lvl = mSpecTarget.optInt("lvl", 1);
        long cash = mSpecTarget.optLong("cash", 0L);
        long bank = mSpecTarget.optLong("bank", 0L);
        String role = mSpecTarget.optString("fac", "Гражданский");
        String veh = mSpecTarget.optString("veh", "Пешком");
        int vw = mSpecTarget.optInt("vw", 0);
        int intr = mSpecTarget.optInt("int", 0);
        int warns = mSpecTarget.optInt("warns", 0);
        String mute = mSpecTarget.optString("mute", "Нет");
        String jail = mSpecTarget.optString("jail", "Нет");
        String ip = mSpecTarget.optString("ip", "—");
        String pos = mSpecTarget.optString("pos", "—");

        mSpTitle.setText("[" + id + "] " + nick);
        mSpHp.setText("HP " + hp);
        mSpArm.setText("Бр " + arm);
        mSpSpd.setText(spd + " км/ч");
        mSpPing.setText(ping + " ms");

        mDrHpLbl.setText("HP: " + hp + "/100");
        mDrHpBar.setProgress(hp);
        mDrArmLbl.setText("Броня: " + arm + "/100");
        mDrArmBar.setProgress(arm);
        mDrHunLbl.setText("Сытость: " + hun + "/100");
        mDrHunBar.setProgress(hun);

        mDrKvHost.removeAllViews();
        addKv(mDrKvHost, "Уровень", String.valueOf(lvl));
        addKv(mDrKvHost, "Статус", role);
        addKv(mDrKvHost, "Наличные", formatRub(cash));
        addKv(mDrKvHost, "Банк", formatRub(bank));
        addKv(mDrKvHost, "Транспорт", veh);
        addKv(mDrKvHost, "Мир / Инт", vw + " / " + intr);
        addKv(mDrKvHost, "Варны", String.valueOf(warns));
        addKv(mDrKvHost, "Мут / ДМГ", mute + " / " + jail);
        addKv(mDrKvHost, "Позиция", pos);
        addKv(mDrKvHost, "IP", mShowIp ? ip : "•••.•••.•••.•••");
        mDrIpBtn.setText(mShowIp ? "Скрыть IP" : "Показать IP");
    }

    private void renderAChatLines() {
        mAChatList.removeAllViews();
        if (mAChatLines.isEmpty()) {
            mAChatList.addView(makeText("Сообщений в /a пока нет.", 9.5f, COL_MUTED, false));
            return;
        }
        for (JSONObject line : mAChatLines) {
            TextView tv = makeText("[A] " + line.optString("who", "") + ": " + line.optString("txt", ""),
                    9.5f, Color.parseColor("#C5F5DA"), false);
            tv.setPadding(0, dp(2), 0, dp(2));
            mAChatList.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        }
        mAChatScroll.post(() -> mAChatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void toggleCleanHud() {
        mCleanHud = !mCleanHud;
        int vis = mCleanHud ? View.GONE : View.VISIBLE;
        for (View v : mSpHideable) v.setVisibility(vis);
        if (mCleanHud) {
            mSpDrawer.setVisibility(View.GONE);
            mSpChatPop.setVisibility(View.GONE);
        }
    }

    private void togglePopover(View pop) {
        if (pop.getVisibility() == View.VISIBLE) {
            pop.setVisibility(View.GONE);
        } else {
            mSpDrawer.setVisibility(View.GONE);
            mSpChatPop.setVisibility(View.GONE);
            pop.setVisibility(View.VISIBLE);
        }
    }

    private void sendAChat() {
        String txt = mAChatInput.getText().toString().trim();
        if (txt.isEmpty()) return;
        try {
            JSONObject obj = new JSONObject();
            obj.put("act", "achat");
            obj.put("text", txt);
            sendPayload(obj);
            mAChatInput.setText("");
        } catch (Throwable ignored) {}
    }

    // ==================== /rep WORKSPACE ====================

    private void renderReportsPanel() {
        mPanelHeader.removeAllViews();
        addHeaderBrand(mPanelHeader, "Репорты");
        mPanelHeader.addView(makePill("Очередь: " + mRepOpen, COL_RED_TXT, COL_RED_DIM, COL_RED), wrapLp(8, 0));
        mPanelHeader.addView(makePill("В работе: " + mRepWork, COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), wrapLp(5, 0));
        mPanelHeader.addView(makePill("Закрыто: " + mRepDone, COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), wrapLp(5, 0));
        mPanelHeader.addView(new View(mActivity), weightLp(1f, 1, 0, 0));
        mPanelHeader.addView(makeBtn("Состав (" + mRepStaff.length() + ")", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> openStaffModal()), wrapHLp(dp(28), 0, 6));
        View refBtn = makeIconBtn(R.drawable.gc_adm_ic_next, COL_TEXT, 14, v -> sendRepRefresh(mRepFilter));
        refBtn.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
        mPanelHeader.addView(refBtn, fixedLp(28, 28, 0, 6));
        mPanelHeader.addView(makeHeaderCloseBtn());

        mPanelBody.removeAllViews();
        LinearLayout split = new LinearLayout(mActivity);
        split.setOrientation(LinearLayout.HORIZONTAL);

        // Left Queue (40%)
        LinearLayout left = new LinearLayout(mActivity);
        left.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView fScroll = new HorizontalScrollView(mActivity);
        fScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout fRow = makeRow();
        fRow.setPadding(dp(8), dp(7), dp(8), dp(7));
        String[] fNames = {"Все", "Жалобы", "Вопросы", "В работе"};
        for (int i = 0; i < fNames.length; i++) {
            final int fi = i;
            boolean act = (mRepFilter == fi);
            TextView b = makeBtn(fNames[i], act ? COL_GREEN_TXT : COL_MUTED,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> sendRepRefresh(fi));
            fRow.addView(b, wrapHLp(dp(27), 0, 5));
        }
        fScroll.addView(fRow);
        left.addView(fScroll, new LinearLayout.LayoutParams(-1, -2));

        View fDiv = new View(mActivity);
        fDiv.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        left.addView(fDiv, new LinearLayout.LayoutParams(-1, dp(1)));

        ScrollView qScroll = new ScrollView(mActivity);
        LinearLayout qList = new LinearLayout(mActivity);
        qList.setOrientation(LinearLayout.VERTICAL);
        qList.setPadding(dp(8), dp(8), dp(8), dp(8));
        if (mRepItems.length() == 0) {
            qList.addView(makeText("Очередь пуста. Новые обращения появятся здесь.", 10f, COL_MUTED, false));
        } else {
            for (int i = 0; i < mRepItems.length(); i++) {
                JSONObject it = mRepItems.optJSONObject(i);
                if (it == null) continue;
                qList.addView(buildRepQueueCard(it), rowLp(0, 6));
            }
        }
        qScroll.addView(qList);
        left.addView(qScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        split.addView(left, new LinearLayout.LayoutParams(0, -1, 0.40f));

        View vDiv = new View(mActivity);
        vDiv.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        split.addView(vDiv, new LinearLayout.LayoutParams(dp(1), -1));

        // Right Workspace (60%)
        LinearLayout right = new LinearLayout(mActivity);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(12), dp(9), dp(12), dp(9));
        JSONObject sel = findRepById(mSelectedRepId);
        if (sel == null) {
            right.setGravity(Gravity.CENTER);
            right.addView(makeText("Выберите обращение из очереди слева.", 11f, COL_MUTED, false));
        } else {
            buildRepDetail(right, sel);
        }
        split.addView(right, new LinearLayout.LayoutParams(0, -1, 0.60f));

        mPanelBody.addView(split, new FrameLayout.LayoutParams(-1, -1));
    }

    private View buildRepQueueCard(JSONObject it) {
        final int rid = it.optInt("id", 0);
        String type = it.optString("type", "question");
        String status = it.optString("status", "open");
        boolean selected = (rid == mSelectedRepId);
        int stripeCol = "urgent".equals(type) ? COL_RED : COL_BLUE;

        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(roundRect(selected ? COL_GREEN_DIM : COL_CARD, 9,
                selected ? COL_BORDER_G : Color.parseColor("#16FFFFFF"), 1));
        card.setClickable(true);
        card.setOnClickListener(v -> {
            mSelectedRepId = rid;
            renderReportsPanel();
        });

        View stripe = new View(mActivity);
        stripe.setBackgroundColor(stripeCol);
        card.addView(stripe, new LinearLayout.LayoutParams(dp(3), -1));

        LinearLayout inner = new LinearLayout(mActivity);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(8), dp(7), dp(8), dp(7));

        LinearLayout top = makeRow();
        TextView fromTv = makeText("#" + rid + " " + it.optString("from", ""), 9.8f, COL_TEXT, true);
        fromTv.setSingleLine(true);
        fromTv.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(fromTv, weightLp(1f, -2, 0, 4));
        if ("work".equals(status)) {
            top.addView(makePill("В работе", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), wrapLp(0, 4));
        }
        top.addView(makeText(it.optString("age", ""), 8.5f, COL_MUTED, false), wrapLp(0, 0));
        inner.addView(top, rowLp(0, 3));

        TextView msg = makeText(it.optString("text", ""), 9.5f, Color.parseColor("#D7E4E0"), false);
        msg.setMaxLines(2);
        msg.setEllipsize(TextUtils.TruncateAt.END);
        inner.addView(msg, new LinearLayout.LayoutParams(-1, -2));

        card.addView(inner, new LinearLayout.LayoutParams(0, -2, 1f));
        return card;
    }

    private void buildRepDetail(LinearLayout host, JSONObject sel) {
        final int rid = sel.optInt("id", 0);
        final int pid = sel.optInt("pid", -1);
        String claimed = sel.optString("claimed", "");

        // Clean title line
        TextView titleTv = makeText("Тикет #" + rid + " · " + sel.optString("from", ""), 11.5f, COL_TEXT, true);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        host.addView(titleTv, rowLp(0, 1));
        String sub = claimed.isEmpty() ? "Ожидает ответа · " + sel.optString("age", "") : "Ведёт: " + claimed;
        host.addView(makeText(sub, 9f, COL_MUTED, false), rowLp(0, 6));

        // Dedicated equal-width action strip (zero overlap!)
        LinearLayout acts = makeRow();
        acts.addView(makeBtn("Взять", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendRepIdAct("rep_claim", rid)), weightLp(1f, dp(29), 0, 4));
        acts.addView(makeBtn("Слежка", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("spec", pid)), weightLp(1f, dp(29), 0, 4));
        acts.addView(makeBtn("ТП", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendTargetAct("goto", pid)), weightLp(1f, dp(29), 0, 4));
        acts.addView(makeBtn("Закрыть", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> sendRepIdAct("rep_close", rid)), weightLp(1f, dp(29), 0, 0));
        host.addView(acts, rowLp(0, 6));

        // History
        ScrollView hScroll = new ScrollView(mActivity);
        LinearLayout hList = new LinearLayout(mActivity);
        hList.setOrientation(LinearLayout.VERTICAL);
        hList.setPadding(dp(2), dp(4), dp(2), dp(4));
        JSONArray hist = sel.optJSONArray("hist");
        if (hist != null) {
            for (int i = 0; i < hist.length(); i++) {
                JSONObject m = hist.optJSONObject(i);
                if (m == null) continue;
                boolean isIn = m.optInt("in", 1) != 0;
                LinearLayout bWrap = new LinearLayout(mActivity);
                bWrap.setGravity(isIn ? Gravity.START : Gravity.END);
                TextView bubble = makeText(m.optString("who", "") + ": " + m.optString("txt", ""), 9.8f, COL_TEXT, false);
                bubble.setPadding(dp(9), dp(6), dp(9), dp(6));
                bubble.setBackground(roundRect(isIn ? COL_CARD : COL_GREEN_DIM, 9,
                        isIn ? COL_BORDER : COL_BORDER_G, 1));
                bWrap.addView(bubble, new LinearLayout.LayoutParams(-2, -2));
                hList.addView(bWrap, rowLp(0, 4));
            }
        }
        hScroll.addView(hList);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        hsLp.bottomMargin = dp(6);
        host.addView(hScroll, hsLp);
        hScroll.post(() -> hScroll.fullScroll(View.FOCUS_DOWN));

        // Reply input row
        LinearLayout rRow = makeRow();
        final EditText replyInp = makeInput("Введите ответ игроку...");
        rRow.addView(replyInp, weightLp(1f, dp(34), 0, 6));
        rRow.addView(makeBtn("Отправить", Color.parseColor("#052010"), COL_GREEN, 0, v -> {
            String txt = replyInp.getText().toString().trim();
            if (txt.isEmpty()) return;
            sendRepReply(rid, txt);
            replyInp.setText("");
        }), wrapHLp(dp(34), 0, 0));
        host.addView(rRow, rowLp(0, 6));

        // Categories + neutral templates
        LinearLayout catRow = makeRow();
        catRow.addView(makeText("ШАБЛОНЫ:", 8.5f, COL_GREEN_TXT, true), wrapLp(0, 6));
        for (int c = 0; c < REP_TEMPLATE_CATS.length; c++) {
            final int ci = c;
            boolean act = (mTplCat == ci);
            catRow.addView(makeBtn(REP_TEMPLATE_CATS[c], act ? COL_GREEN_TXT : COL_MUTED,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> {
                        mTplCat = ci;
                        renderReportsPanel();
                    }), wrapHLp(dp(25), 0, 4));
        }
        host.addView(catRow, rowLp(0, 4));

        HorizontalScrollView tScroll = new HorizontalScrollView(mActivity);
        tScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tRow = makeRow();
        for (String tpl : REP_TEMPLATES[mTplCat]) {
            String shortLbl = tpl.length() > 30 ? tpl.substring(0, 29) + "…" : tpl;
            tRow.addView(makeBtn(shortLbl, COL_TEXT, COL_CARD, COL_BORDER, v -> replyInp.setText(tpl)), wrapHLp(dp(27), 0, 5));
        }
        tScroll.addView(tRow);
        host.addView(tScroll, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openStaffModal() {
        LinearLayout box = openModalBox("СОСТАВ ОНЛАЙН", 380);
        if (mRepStaff.length() == 0) {
            box.addView(makeText("Нет активных администраторов.", 10.5f, COL_MUTED, false), rowLp(0, 4));
        } else {
            for (int i = 0; i < mRepStaff.length(); i++) {
                JSONObject s = mRepStaff.optJSONObject(i);
                if (s == null) continue;
                LinearLayout row = makeRow();
                row.setPadding(dp(9), dp(7), dp(9), dp(7));
                row.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
                row.addView(makeText("[" + s.optInt("id", 0) + "] " + s.optString("nick", ""), 10f, COL_TEXT, true), weightLp(1f, -2, 0, 6));
                row.addView(makePill("Ур. " + s.optInt("rank", 1), COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), wrapLp(0, 6));
                row.addView(makeText(s.optString("status", "В игре"), 9.2f, COL_MUTED, false), wrapLp(0, 0));
                box.addView(row, rowLp(0, 4));
            }
        }
        box.addView(makeBtn("Закрыть", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()), rowHeightLp(dp(32), 6, 0));
    }

    // ==================== /apanel 6-TAB ADMIN PANEL ====================

    private void renderApanel() {
        mPanelHeader.removeAllViews();
        addHeaderBrand(mPanelHeader, "Панель администратора");
        mPanelHeader.addView(makePill("Онлайн: " + mApOnline + "/" + mApMaxPlayers, COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), wrapLp(8, 0));
        mPanelHeader.addView(makePill("PayDay x" + mApBonus, COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), wrapLp(5, 0));
        mPanelHeader.addView(new View(mActivity), weightLp(1f, 1, 0, 0));
        mPanelHeader.addView(makePill("Ур. " + mMyRank, COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE), wrapLp(0, 8));
        mPanelHeader.addView(makeHeaderCloseBtn());

        mPanelBody.removeAllViews();
        LinearLayout shell = new LinearLayout(mActivity);
        shell.setOrientation(LinearLayout.HORIZONTAL);

        // Left Nav Rail
        ScrollView navScroll = new ScrollView(mActivity);
        LinearLayout nav = new LinearLayout(mActivity);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(8), dp(8), dp(8), dp(8));

        String[] tNames = {"Игроки", "Наказания", "Транспорт", "Фракции", "Телепорты", "Сервер и мир"};
        int[] tIcons = {
                R.drawable.gc_adm_ic_players, R.drawable.gc_adm_ic_punish, R.drawable.gc_adm_ic_veh,
                R.drawable.gc_adm_ic_factions, R.drawable.gc_adm_ic_tp, R.drawable.gc_adm_ic_world
        };
        for (int i = 0; i < tNames.length; i++) {
            final int ti = i;
            boolean act = (mApTab == ti);
            LinearLayout tab = makeRow();
            tab.setPadding(dp(9), dp(8), dp(9), dp(8));
            tab.setBackground(act ? roundRect(COL_GREEN_DIM, 9, COL_BORDER_G, 1) : null);
            tab.setClickable(true);
            tab.setOnClickListener(v -> { mApTab = ti; renderApanel(); });
            tab.addView(makeIcon(tIcons[i], act ? COL_GREEN_TXT : COL_MUTED, 15), fixedLp(15, 15, 0, 7));
            TextView lbl = makeText(tNames[i], 10.2f, act ? COL_GREEN_TXT : COL_MUTED, true);
            lbl.setSingleLine(true);
            tab.addView(lbl, weightLp(1f, -2, 0, 0));
            nav.addView(tab, rowLp(0, 3));
        }
        navScroll.addView(nav);
        shell.addView(navScroll, new LinearLayout.LayoutParams(dp(146), -1));

        View vDiv = new View(mActivity);
        vDiv.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        shell.addView(vDiv, new LinearLayout.LayoutParams(dp(1), -1));

        // Right Content
        ScrollView mainScroll = new ScrollView(mActivity);
        LinearLayout main = new LinearLayout(mActivity);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(12), dp(10), dp(12), dp(12));
        switch (mApTab) {
            case 0: buildApPlayers(main); break;
            case 1: buildApPunish(main); break;
            case 2: buildApVehicles(main); break;
            case 3: buildApFactions(main); break;
            case 4: buildApTeleports(main); break;
            case 5: buildApWorld(main); break;
        }
        mainScroll.addView(main);
        shell.addView(mainScroll, new LinearLayout.LayoutParams(0, -1, 1f));

        mPanelBody.addView(shell, new FrameLayout.LayoutParams(-1, -1));
    }

    private void buildApPlayers(LinearLayout main) {
        LinearLayout sRow = makeRow();
        final EditText search = makeInput("Поиск по нику или ID...");
        search.setText(mApPlayerQuery);
        sRow.addView(search, weightLp(1f, dp(34), 0, 6));
        sRow.addView(makeBtn("Обновить", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("apanel", -1)), wrapHLp(dp(34), 0, 0));
        main.addView(sRow, rowLp(0, 8));

        final LinearLayout list = new LinearLayout(mActivity);
        list.setOrientation(LinearLayout.VERTICAL);
        main.addView(list, new LinearLayout.LayoutParams(-1, -2));
        fillApPlayers(list, mApPlayerQuery);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                mApPlayerQuery = s.toString().trim();
                fillApPlayers(list, mApPlayerQuery);
            }
        });
    }

    private void fillApPlayers(LinearLayout list, String query) {
        list.removeAllViews();
        String q = query.toLowerCase(Locale.ROOT);
        int shown = 0;
        for (int i = 0; i < mApPlayers.length(); i++) {
            JSONObject p = mApPlayers.optJSONObject(i);
            if (p == null) continue;
            final int pid = p.optInt("id", 0);
            final String nick = p.optString("nick", "");
            if (!q.isEmpty() && !nick.toLowerCase(Locale.ROOT).contains(q) && !String.valueOf(pid).equals(q)) continue;
            shown++;

            LinearLayout row = makeRow();
            row.setPadding(dp(10), dp(7), dp(10), dp(7));
            row.setBackground(roundRect(COL_CARD, 9, COL_BORDER, 1));

            LinearLayout info = new LinearLayout(mActivity);
            info.setOrientation(LinearLayout.VERTICAL);
            TextView nTv = makeText("[" + pid + "] " + nick, 10.5f, COL_TEXT, true);
            nTv.setSingleLine(true);
            nTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(nTv);
            TextView mTv = makeText("Ур. " + p.optInt("lvl", 1) + " · HP " + p.optInt("hp", 0)
                    + " · " + p.optInt("ping", 0) + " ms · " + p.optString("veh", "Пешком"), 9f, COL_MUTED, false);
            mTv.setSingleLine(true);
            mTv.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(mTv);
            row.addView(info, weightLp(1f, -2, 0, 8));

            row.addView(makeBtn("/sp", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("spec", pid)), fixedLp(46, 28, 0, 4));
            row.addView(makeBtn("ТП", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendTargetAct("goto", pid)), fixedLp(42, 28, 0, 4));
            row.addView(makeBtn("ДМГ", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("jail", pid, nick)), fixedLp(48, 28, 0, 4));
            row.addView(makeBtn("Бан", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("ban", pid, nick)), fixedLp(46, 28, 0, 0));

            list.addView(row, rowLp(0, 5));
        }
        if (shown == 0) list.addView(makeText("Игроки не найдены.", 10.5f, COL_MUTED, false));
    }

    private void buildApPunish(LinearLayout main) {
        // 4 equal-weight stat tiles
        LinearLayout stats = makeRow();
        stats.addView(makeStatBox("Варны", String.valueOf(mApWarnsTot)), weightLp(1f, -2, 0, 4));
        stats.addView(makeStatBox("Баны", String.valueOf(mApBansTot)), weightLp(1f, -2, 0, 4));
        stats.addView(makeStatBox("Муты", String.valueOf(mApMutesAct)), weightLp(1f, -2, 0, 4));
        stats.addView(makeStatBox("Деморган", String.valueOf(mApJailsAct)), weightLp(1f, -2, 0, 0));
        main.addView(stats, rowLp(0, 8));

        // Clean 2-row offline unpunish card (no button overflow!)
        LinearLayout offCard = new LinearLayout(mActivity);
        offCard.setOrientation(LinearLayout.VERTICAL);
        offCard.setPadding(dp(10), dp(8), dp(10), dp(8));
        offCard.setBackground(roundRect(COL_CARD, 9, COL_BORDER, 1));
        offCard.addView(makeText("СНЯТЬ НАКАЗАНИЕ ПО НИКНЕЙМУ", 8.5f, COL_GREEN_TXT, true), rowLp(0, 5));
        final EditText nickInp = makeInput("Введите никнейм игрока...");
        offCard.addView(nickInp, rowHeightLp(dp(34), 0, 5));
        LinearLayout offBtns = makeRow();
        offBtns.addView(makeBtn("Снять бан", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendOfflineUnpunish("unban", nickInp.getText().toString().trim())), weightLp(1f, dp(30), 0, 4));
        offBtns.addView(makeBtn("Снять варн", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendOfflineUnpunish("unwarn", nickInp.getText().toString().trim())), weightLp(1f, dp(30), 0, 4));
        offBtns.addView(makeBtn("Снять мут", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendOfflineUnpunish("unmute", nickInp.getText().toString().trim())), weightLp(1f, dp(30), 0, 4));
        offBtns.addView(makeBtn("Снять джаил", COL_TEXT, COL_CARD, COL_BORDER, v -> sendOfflineUnpunish("unjail", nickInp.getText().toString().trim())), weightLp(1f, dp(30), 0, 0));
        offCard.addView(offBtns, new LinearLayout.LayoutParams(-1, -2));
        main.addView(offCard, rowLp(0, 10));

        // SECTION 1: LIVE ACTIVE PUNISHMENTS ONLY (real DB rows — releasing removes the row immediately!)
        main.addView(makeText("АКТИВНЫЕ НАКАЗАНИЯ", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        if (mApActivePunish.length() == 0) {
            main.addView(makeText("Активных наказаний сейчас нет.", 9.8f, COL_MUTED, false), rowLp(0, 10));
        } else {
            for (int i = 0; i < mApActivePunish.length(); i++) {
                JSONObject it = mApActivePunish.optJSONObject(i);
                if (it == null) continue;
                final String kind = it.optString("kind", "");
                final String tgt = it.optString("target", "");
                String badge = kind.toUpperCase(Locale.ROOT);
                int bCol = COL_AMBER_TXT, bBg = COL_AMBER_DIM, bSt = COL_AMBER;
                if ("ban".equals(kind)) { badge = "БАН"; bCol = COL_RED_TXT; bBg = COL_RED_DIM; bSt = COL_RED; }
                else if ("jail".equals(kind)) { badge = "ДМГ"; }
                else if ("mute".equals(kind)) { badge = "МУТ"; bCol = COL_BLUE_TXT; bBg = COL_BLUE_DIM; bSt = COL_BLUE; }
                else if ("warn".equals(kind)) { badge = "ВАРН"; bCol = COL_RED_TXT; bBg = COL_RED_DIM; bSt = COL_RED; }

                LinearLayout row = makeRow();
                row.setPadding(dp(9), dp(7), dp(9), dp(7));
                row.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
                row.addView(makePill(badge, bCol, bBg, bSt), fixedLp(52, 22, 0, 8));
                LinearLayout mid = new LinearLayout(mActivity);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.addView(makeText(tgt, 10f, COL_TEXT, true));
                mid.addView(makeText(it.optString("detail", ""), 8.8f, COL_MUTED, false));
                row.addView(mid, weightLp(1f, -2, 0, 6));
                row.addView(makeBtn("Снять", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G,
                        v -> sendOfflineUnpunish("un" + kind, tgt)), fixedLp(64, 28, 0, 0));
                main.addView(row, rowLp(0, 4));
            }
            main.addView(new View(mActivity), new LinearLayout.LayoutParams(1, dp(8)));
        }

        // SECTION 2: READ-ONLY AUDIT HISTORY (NO stale "Снять" button!)
        main.addView(makeText("ИСТОРИЯ ДЕЙСТВИЙ (ТОЛЬКО ЧТЕНИЕ)", 9f, COL_MUTED, true), rowLp(0, 5));
        if (mApPunishLog.length() == 0) {
            main.addView(makeText("Записей пока нет.", 9.8f, COL_MUTED, false));
            return;
        }
        for (int i = 0; i < mApPunishLog.length(); i++) {
            JSONObject it = mApPunishLog.optJSONObject(i);
            if (it == null) continue;
            LinearLayout row = makeRow();
            row.setPadding(dp(9), dp(6), dp(9), dp(6));
            row.setBackground(roundRect(Color.parseColor("#0BFFFFFF"), 8, Color.parseColor("#14FFFFFF"), 1));
            row.addView(makeText(it.optString("action", "").toUpperCase(Locale.ROOT), 8.8f, COL_AMBER_TXT, true), fixedLp(68, -2, 0, 6));
            TextView mid = makeText(it.optString("target", "") + " ← " + it.optString("actor", ""), 9.5f, COL_TEXT, false);
            mid.setSingleLine(true);
            mid.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(mid, weightLp(1f, -2, 0, 6));
            row.addView(makeText(it.optString("age", ""), 8.5f, COL_MUTED, false), wrapLp(0, 0));
            main.addView(row, rowLp(0, 3));
        }
    }

    private void buildApVehicles(LinearLayout main) {
        LinearLayout spRow = makeRow();
        final EditText modelInp = makeInput("ID модели (400-611), напр. 596");
        modelInp.setInputType(InputType.TYPE_CLASS_NUMBER);
        spRow.addView(modelInp, weightLp(1f, dp(34), 0, 6));
        spRow.addView(makeBtn("Создать авто", Color.parseColor("#052010"), COL_GREEN, 0, v ->
                sendVehSpawn(parseIntSafe(modelInp.getText().toString().trim(), 596))), wrapHLp(dp(34), 0, 0));
        main.addView(spRow, rowLp(0, 9));

        main.addView(makeText("РЕАЛЬНЫЙ АВТОПАРК ATRIUM (ПРОВЕРЕНО ПО CARS.IMG)", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        for (int i = 0; i < VEH_PRESETS.length; i += 2) {
            LinearLayout r = makeRow();
            for (int j = 0; j < 2 && i + j < VEH_PRESETS.length; j++) {
                final int model = Integer.parseInt(VEH_PRESETS[i + j][1]);
                String label = VEH_PRESETS[i + j][0] + " · " + model;
                r.addView(makeBtn(label, COL_TEXT, COL_CARD, COL_BORDER, v -> sendVehSpawn(model)),
                        weightLp(1f, dp(34), 0, j == 0 ? 5 : 0));
            }
            main.addView(r, rowLp(0, 5));
        }
        main.addView(makeText("Отсутствуют в кэше (не спавнить): 481, 505, 531, 532, 544, 584, 604", 8.5f, COL_MUTED, false), rowLp(2, 10));

        main.addView(makeText("УПРАВЛЕНИЕ ТРАНСПОРТОМ", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        LinearLayout ops1 = makeRow();
        ops1.addView(makeBtn("Починить", COL_TEXT, COL_CARD, COL_BORDER, v -> sendVehOp("fix")), weightLp(1f, dp(32), 0, 5));
        ops1.addView(makeBtn("Топливо", COL_TEXT, COL_CARD, COL_BORDER, v -> sendVehOp("fuel")), weightLp(1f, dp(32), 0, 5));
        ops1.addView(makeBtn("Флип", COL_TEXT, COL_CARD, COL_BORDER, v -> sendVehOp("flip")), weightLp(1f, dp(32), 0, 0));
        main.addView(ops1, rowLp(0, 5));

        LinearLayout ops2 = makeRow();
        ops2.addView(makeBtn("Удалить текущее", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> sendVehOp("del")), weightLp(1f, dp(32), 0, 5));
        ops2.addView(makeBtn("Респавн пустых", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendVehOp("respawn_all")), weightLp(1f, dp(32), 0, 0));
        main.addView(ops2, rowLp(0, 0));
    }

    private void buildApFactions(LinearLayout main) {
        main.addView(makeText("МНОЖИТЕЛЬ PAYDAY", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        LinearLayout bRow = makeRow();
        for (int m = 1; m <= 3; m++) {
            final int mult = m;
            boolean act = (mApBonus == mult);
            bRow.addView(makeBtn("PayDay x" + mult, act ? Color.parseColor("#052010") : COL_TEXT,
                    act ? COL_GREEN : COL_CARD, act ? 0 : COL_BORDER, v -> sendSetBonus(mult)),
                    weightLp(1f, dp(34), 0, m < 3 ? 5 : 0));
        }
        main.addView(bRow, rowLp(0, 10));

        main.addView(makeText("ВЫДАТЬ / ЗАБРАТЬ ДЕНЬГИ И СКИН", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        LinearLayout mRow = makeRow();
        final EditText pidInp = makeInput("ID");
        pidInp.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText valInp = makeInput("Сумма (+/-) или скин");
        valInp.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        mRow.addView(pidInp, fixedLp(66, 34, 0, 5));
        mRow.addView(valInp, weightLp(1f, dp(34), 0, 5));
        mRow.addView(makeBtn("Деньги", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v ->
                sendSetMoney(parseIntSafe(pidInp.getText().toString().trim(), -1),
                        parseIntSafe(valInp.getText().toString().trim(), 0))), fixedLp(66, 34, 0, 4));
        mRow.addView(makeBtn("Скин", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v ->
                sendSetSkin(parseIntSafe(pidInp.getText().toString().trim(), -1),
                        parseIntSafe(valInp.getText().toString().trim(), -1))), fixedLp(58, 34, 0, 0));
        main.addView(mRow, rowLp(0, 10));

        main.addView(makeText("ОРГАНИЗАЦИИ СЕРВЕРА", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        for (int i = 0; i < FACTION_LIST.length; i += 2) {
            LinearLayout r = makeRow();
            for (int j = 0; j < 2 && i + j < FACTION_LIST.length; j++) {
                LinearLayout card = makeRow();
                card.setPadding(dp(10), dp(8), dp(10), dp(8));
                card.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
                card.addView(makeText((i + j + 1) + ". " + FACTION_LIST[i + j], 10f, COL_TEXT, true));
                r.addView(card, weightLp(1f, -2, 0, j == 0 ? 5 : 0));
            }
            main.addView(r, rowLp(0, 4));
        }
    }

    private void buildApTeleports(LinearLayout main) {
        LinearLayout coordRow = makeRow();
        final EditText xInp = makeInput("X");
        final EditText yInp = makeInput("Y");
        final EditText zInp = makeInput("Z");
        final EditText vwInp = makeInput("VW");
        final EditText intInp = makeInput("Int");
        vwInp.setText("0"); intInp.setText("0");
        coordRow.addView(xInp, weightLp(1f, dp(34), 0, 4));
        coordRow.addView(yInp, weightLp(1f, dp(34), 0, 4));
        coordRow.addView(zInp, weightLp(1f, dp(34), 0, 4));
        coordRow.addView(vwInp, weightLp(0.55f, dp(34), 0, 4));
        coordRow.addView(intInp, weightLp(0.55f, dp(34), 0, 5));
        coordRow.addView(makeBtn("ТП", Color.parseColor("#052010"), COL_GREEN, 0, v ->
                sendTp(xInp.getText().toString().trim(), yInp.getText().toString().trim(),
                        zInp.getText().toString().trim(),
                        parseIntSafe(vwInp.getText().toString().trim(), 0),
                        parseIntSafe(intInp.getText().toString().trim(), 0))), fixedLp(48, 34, 0, 0));
        main.addView(coordRow, rowLp(0, 10));

        main.addView(makeText("ТОЧКИ ГОРОДА (ATRIUM)", 9f, COL_GREEN_TXT, true), rowLp(0, 5));
        for (int i = 0; i < TP_PRESETS.length; i += 2) {
            LinearLayout row = makeRow();
            for (int j = 0; j < 2 && i + j < TP_PRESETS.length; j++) {
                final String[] p = TP_PRESETS[i + j];
                row.addView(makeBtn(p[0], COL_TEXT, COL_CARD, COL_BORDER,
                        v -> sendTp(p[1], p[2], p[3], Integer.parseInt(p[4]), Integer.parseInt(p[5]))),
                        weightLp(1f, dp(32), 0, j == 0 ? 5 : 0));
            }
            main.addView(row, rowLp(0, 5));
        }
    }

    private void buildApWorld(LinearLayout main) {
        LinearLayout timeCard = new LinearLayout(mActivity);
        timeCard.setOrientation(LinearLayout.VERTICAL);
        timeCard.setPadding(dp(11), dp(9), dp(11), dp(9));
        timeCard.setBackground(roundRect(COL_CARD, 10, COL_BORDER, 1));
        LinearLayout tHead = makeRow();
        final TextView tLbl = makeText(String.format(Locale.US, "Время сервера: %02d:%02d", mApHour, mApMinute), 10.5f, COL_TEXT, true);
        tHead.addView(tLbl, weightLp(1f, -2, 0, 8));
        tHead.addView(makeBtn("Авто-время", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendWorldTime(-1)), wrapHLp(dp(28), 0, 0));
        timeCard.addView(tHead, rowLp(0, 6));
        SeekBar tBar = new SeekBar(mActivity);
        tBar.setMax(23);
        tBar.setProgress(clamp(mApHour, 0, 23));
        tBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                tLbl.setText(String.format(Locale.US, "Время сервера: %02d:00", p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { sendWorldTime(s.getProgress()); }
        });
        timeCard.addView(tBar, new LinearLayout.LayoutParams(-1, -2));
        main.addView(timeCard, rowLp(0, 8));

        main.addView(makeText("ПОГОДА", 9f, COL_GREEN_TXT, true), rowLp(0, 4));
        LinearLayout wRow1 = makeRow();
        LinearLayout wRow2 = makeRow();
        String[][] wDefs = {{"Ясно", "1"}, {"Солнечно", "0"}, {"Облачно", "7"}, {"Дождь", "8"}, {"Туман", "9"}, {"Авто", "-1"}};
        for (int i = 0; i < wDefs.length; i++) {
            final int w = Integer.parseInt(wDefs[i][1]);
            boolean act = (w == -1 && mApAutoWeather == 1) || (w >= 0 && mApAutoWeather == 0 && mApWeather == w);
            LinearLayout targetRow = (i < 3) ? wRow1 : wRow2;
            targetRow.addView(makeBtn(wDefs[i][0], act ? COL_GREEN_TXT : COL_TEXT,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> sendWorldWeather(w)),
                    weightLp(1f, dp(31), 0, (i % 3) < 2 ? 5 : 0));
        }
        main.addView(wRow1, rowLp(0, 5));
        main.addView(wRow2, rowLp(0, 9));

        LinearLayout ctrlRow = makeRow();
        ctrlRow.addView(makeBtn(mApChatLocked != 0 ? "Открыть чат" : "Блок чата",
                mApChatLocked != 0 ? COL_GREEN_TXT : COL_AMBER_TXT,
                mApChatLocked != 0 ? COL_GREEN_DIM : COL_AMBER_DIM,
                mApChatLocked != 0 ? COL_BORDER_G : COL_AMBER, v -> sendAct("chat_lock")), weightLp(1f, dp(33), 0, 5));
        ctrlRow.addView(makeBtn("Очистить чат", COL_TEXT, COL_CARD, COL_BORDER, v -> sendAct("clear_chat")), weightLp(1f, dp(33), 0, 5));
        ctrlRow.addView(makeBtn("Рестарт (10с)", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openRestartConfirm()), weightLp(1f, dp(33), 0, 0));
        main.addView(ctrlRow, rowLp(0, 9));

        LinearLayout aoRow = makeRow();
        final EditText aoInp = makeInput("Объявление на весь сервер (/msg)...");
        aoRow.addView(aoInp, weightLp(1f, dp(34), 0, 6));
        aoRow.addView(makeBtn("Отправить /msg", Color.parseColor("#052010"), COL_GREEN, 0, v -> {
            String txt = aoInp.getText().toString().trim();
            if (txt.isEmpty()) return;
            try {
                JSONObject o = new JSONObject();
                o.put("act", "announce");
                o.put("text", txt);
                sendPayload(o);
                aoInp.setText("");
            } catch (Throwable ignored) {}
        }), wrapHLp(dp(34), 0, 0));
        main.addView(aoRow, new LinearLayout.LayoutParams(-1, -2));
    }

    // ==================== MODALS ====================

    private void openPunishModal(final String kind, final int pid, final String nick) {
        String title;
        String[] durs;
        int[] vals;
        String[] reasons;
        if ("mute".equals(kind)) {
            title = "Мут игроку"; durs = new String[]{"10 мин", "30 мин", "60 мин", "180 мин"};
            vals = new int[]{10, 30, 60, 180};
            reasons = new String[]{"Флуд", "Оскорбление", "Капс", "Реклама"};
        } else if ("jail".equals(kind)) {
            title = "Деморган игроку"; durs = new String[]{"15 мин", "30 мин", "60 мин", "120 мин"};
            vals = new int[]{15, 30, 60, 120};
            reasons = new String[]{"ДМ", "ДБ", "Помеха", "НонРП"};
        } else if ("warn".equals(kind)) {
            title = "Варн игроку"; durs = new String[]{"1 варн"}; vals = new int[]{1};
            reasons = new String[]{"Нарушение правил", "Срыв RP", "ТК"};
        } else if ("kick".equals(kind)) {
            title = "Кик игрока"; durs = new String[]{"Сейчас"}; vals = new int[]{1};
            reasons = new String[]{"Помеха", "AFK", "Перезаход"};
        } else {
            title = "Бан игроку"; durs = new String[]{"1 д", "7 д", "30 д", "90 д"};
            vals = new int[]{1, 7, 30, 90};
            reasons = new String[]{"Читы", "Обман", "Тяж. нарушение"};
        }

        final int[] selVal = {vals[0]};
        final String[] selReason = {reasons[0]};

        final LinearLayout box = openModalBox(title + " · [" + pid + "] " + nick, 410);
        final EditText rsnInp = makeInput("Причина...");
        rsnInp.setText(selReason[0]);

        final LinearLayout durRow = makeRow();
        final LinearLayout rsnRow = makeRow();
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            durRow.removeAllViews();
            for (int i = 0; i < durs.length; i++) {
                final int vNum = vals[i];
                boolean act = (selVal[0] == vNum);
                durRow.addView(makeBtn(durs[i], act ? COL_GREEN_TXT : COL_MUTED,
                        act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> {
                            selVal[0] = vNum; refresh[0].run();
                        }), wrapHLp(dp(29), 0, 5));
            }
            rsnRow.removeAllViews();
            for (final String r : reasons) {
                boolean act = r.equals(selReason[0]);
                rsnRow.addView(makeBtn(r, act ? COL_AMBER_TXT : COL_MUTED,
                        act ? COL_AMBER_DIM : COL_CARD, act ? COL_AMBER : COL_BORDER, v -> {
                            selReason[0] = r; rsnInp.setText(r); refresh[0].run();
                        }), wrapHLp(dp(29), 0, 5));
            }
        };
        refresh[0].run();

        box.addView(makeText("СРОК", 8.5f, COL_GREEN_TXT, true), rowLp(0, 3));
        HorizontalScrollView ds = new HorizontalScrollView(mActivity);
        ds.setHorizontalScrollBarEnabled(false);
        ds.addView(durRow);
        box.addView(ds, rowLp(0, 7));

        box.addView(makeText("ПРИЧИНА", 8.5f, COL_GREEN_TXT, true), rowLp(0, 3));
        HorizontalScrollView rs = new HorizontalScrollView(mActivity);
        rs.setHorizontalScrollBarEnabled(false);
        rs.addView(rsnRow);
        box.addView(rs, rowLp(0, 6));

        box.addView(rsnInp, rowHeightLp(dp(34), 0, 10));

        LinearLayout acts = makeRow();
        acts.addView(makeBtn("Отмена", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()), weightLp(1f, dp(33), 0, 4));
        acts.addView(makeBtn("Применить", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> {
            try {
                JSONObject o = new JSONObject();
                o.put("act", "punish");
                o.put("kind", kind);
                o.put("pid", pid);
                o.put("val", selVal[0]);
                o.put("reason", rsnInp.getText().toString().trim());
                sendPayload(o);
            } catch (Throwable ignored) {}
            closeModal();
        }), weightLp(1f, dp(33), 4, 0));
        box.addView(acts, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openRestartConfirm() {
        LinearLayout box = openModalBox("ПЕРЕЗАПУСК СЕРВЕРА", 340);
        box.addView(makeText("Запустить плановый перезапуск (GMX) с отсчётом 10 секунд для всех игроков?", 10.5f, COL_MUTED, false), rowLp(0, 10));
        LinearLayout acts = makeRow();
        acts.addView(makeBtn("Отмена", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()), weightLp(1f, dp(33), 0, 4));
        acts.addView(makeBtn("Запустить", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> { closeModal(); sendAct("restart"); }), weightLp(1f, dp(33), 4, 0));
        box.addView(acts, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout openModalBox(String title, int widthDp) {
        mModalLayer.removeAllViews();
        LinearLayout box = new LinearLayout(mActivity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.setBackground(roundRect(COL_GLASS_SOLID, 13, COL_BORDER_G, 1));
        box.setClickable(true);

        LinearLayout hdr = makeRow();
        TextView tTv = makeText(title, 11f, COL_TEXT, true);
        tTv.setSingleLine(true);
        tTv.setEllipsize(TextUtils.TruncateAt.END);
        hdr.addView(tTv, weightLp(1f, -2, 0, 6));
        hdr.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 13, v -> closeModal()), fixedLp(26, 26, 0, 0));
        box.addView(hdr, rowLp(0, 8));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(widthDp), -2, Gravity.CENTER);
        mModalLayer.addView(box, lp);
        mModalLayer.setVisibility(View.VISIBLE);
        return box;
    }

    private void closeModal() {
        mModalLayer.setVisibility(View.GONE);
        mModalLayer.removeAllViews();
    }

    // ==================== PACKET 251 HELPERS ====================

    private void sendAct(String act) {
        try { JSONObject o = new JSONObject(); o.put("act", act); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendSimpleOpen(String view, int target) {
        try { JSONObject o = new JSONObject(); o.put("act", "open"); o.put("view", view); o.put("target", target); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendSpecStep(int dir) {
        try { JSONObject o = new JSONObject(); o.put("act", "spec_step"); o.put("dir", dir); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendPidAct(String act) { sendTargetAct(act, curSpecPid()); }

    private void sendTargetAct(String act, int pid) {
        if (pid < 0) return;
        try { JSONObject o = new JSONObject(); o.put("act", act); o.put("pid", pid); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendRepRefresh(int filter) {
        try { JSONObject o = new JSONObject(); o.put("act", "rep_refresh"); o.put("filter", filter); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendRepIdAct(String act, int rid) {
        try { JSONObject o = new JSONObject(); o.put("act", act); o.put("id", rid); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendRepReply(int rid, String txt) {
        try { JSONObject o = new JSONObject(); o.put("act", "rep_reply"); o.put("id", rid); o.put("text", txt); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendOfflineUnpunish(String kind, String nick) {
        if (nick.isEmpty()) { showToast("Введите никнейм.", true); return; }
        try { JSONObject o = new JSONObject(); o.put("act", "offline_unpunish"); o.put("kind", kind); o.put("nick", nick); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendVehSpawn(int model) {
        try { JSONObject o = new JSONObject(); o.put("act", "veh_spawn"); o.put("model", model); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendVehOp(String op) {
        try { JSONObject o = new JSONObject(); o.put("act", "veh_op"); o.put("op", op); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendSetBonus(int mult) {
        try { JSONObject o = new JSONObject(); o.put("act", "set_bonus"); o.put("mult", mult); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendSetMoney(int pid, int amount) {
        try { JSONObject o = new JSONObject(); o.put("act", "set_money"); o.put("pid", pid); o.put("amount", amount); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendSetSkin(int pid, int skin) {
        try { JSONObject o = new JSONObject(); o.put("act", "set_skin"); o.put("pid", pid); o.put("skin", skin); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendTp(String x, String y, String z, int vw, int intr) {
        if (x.isEmpty() || y.isEmpty() || z.isEmpty()) { showToast("Заполните X / Y / Z.", true); return; }
        try { JSONObject o = new JSONObject(); o.put("act", "tp_pos"); o.put("x", x); o.put("y", y); o.put("z", z); o.put("vw", vw); o.put("int", intr); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendWorldTime(int hour) {
        try { JSONObject o = new JSONObject(); o.put("act", "world_time"); o.put("hour", hour); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendWorldWeather(int w) {
        try { JSONObject o = new JSONObject(); o.put("act", "world_weather"); o.put("weather", w); sendPayload(o); } catch (Throwable ignored) {}
    }

    private void sendPayload(JSONObject obj) {
        if (mCallbacks != null && obj != null) mCallbacks.onAdminAction(obj);
    }

    private void showToast(String msg, boolean isErr) {
        if (TextUtils.isEmpty(msg)) return;
        mToastView.setText(msg);
        mToastView.setBackground(roundRect(Color.parseColor("#F2091013"), 99, isErr ? COL_RED : COL_GREEN, 1));
        mToastView.setVisibility(View.VISIBLE);
        mHandler.removeCallbacks(mHideToastTask);
        mHandler.postDelayed(mHideToastTask, 2600);
    }

    // ==================== STRICT LAYOUT HELPERS (zero shifting!) ====================

    private LinearLayout makeRow() {
        LinearLayout ll = new LinearLayout(mActivity);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    private View makeHeaderCloseBtn() {
        View c = makeIconBtn(R.drawable.gc_adm_ic_close, COL_RED_TXT, 13, v -> onCloseClicked());
        c.setBackground(roundRect(COL_RED_DIM, 8, COL_RED, 1));
        c.setLayoutParams(fixedLp(28, 28, 0, 0));
        return c;
    }

    private void addHeaderBrand(LinearLayout parent, String title) {
        if (mCrestBitmap != null) {
            ImageView crest = new ImageView(mActivity);
            crest.setImageBitmap(mCrestBitmap);
            crest.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                crest.setOutlineProvider(new ViewOutlineProvider() {
                    @Override public void getOutline(View view, Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(7));
                    }
                });
                crest.setClipToOutline(true);
            }
            parent.addView(crest, fixedLp(26, 26, 0, 8));
        }
        TextView t = makeText(title, 13f, COL_TEXT, true);
        t.setSingleLine(true);
        parent.addView(t, wrapLp(0, 0));
    }

    private View makeDockBtn(int iconRes, String label, int txtColor, int bg, int stroke, View.OnClickListener l) {
        LinearLayout b = makeRow();
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), 0, dp(9), 0);
        b.setBackground(roundRect(bg, 8, stroke, stroke == 0 ? 0 : 1));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.addView(makeIcon(iconRes, txtColor, 13), fixedLp(13, 13, 0, 4));
        TextView tv = makeText(label, 9.5f, txtColor, true);
        tv.setSingleLine(true);
        b.addView(tv, wrapLp(0, 0));
        return b;
    }

    private TextView makeBtn(String label, int txtColor, int bg, int stroke, View.OnClickListener l) {
        TextView tv = makeText(label, 9.5f, txtColor, true);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), 0, dp(8), 0);
        tv.setBackground(roundRect(bg, 8, stroke, stroke == 0 ? 0 : 1));
        tv.setClickable(true);
        tv.setOnClickListener(l);
        return tv;
    }

    private FrameLayout makeIconBtn(int iconRes, int tint, int iconDp, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(mActivity);
        f.setClickable(true);
        f.setOnClickListener(l);
        ImageView iv = makeIcon(iconRes, tint, iconDp);
        f.addView(iv, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
        return f;
    }

    private ImageView makeIcon(int resId, int tint, int sizeDp) {
        ImageView iv = new ImageView(mActivity);
        iv.setImageResource(resId);
        iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    private TextView makePill(String label, int txtColor, int bg, int stroke) {
        TextView tv = makeText(label, 8.8f, txtColor, true);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(7), dp(2), dp(7), dp(2));
        tv.setBackground(roundRect(bg, 99, stroke, 1));
        return tv;
    }

    private View makeStatBox(String label, String val) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(10), dp(7), dp(10), dp(7));
        b.setBackground(roundRect(COL_CARD, 9, COL_BORDER, 1));
        b.addView(makeText(label.toUpperCase(Locale.ROOT), 8.2f, COL_MUTED, true));
        b.addView(makeText(val, 14f, COL_TEXT, true));
        return b;
    }

    private View makeSep() {
        View s = new View(mActivity);
        s.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        return s;
    }

    private ProgressBar makeBar(int color) {
        ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        pb.getProgressDrawable().setColorFilter(color, PorterDuff.Mode.SRC_IN);
        return pb;
    }

    private EditText makeInput(String hint) {
        EditText et = new EditText(mActivity);
        et.setHint(hint);
        et.setHintTextColor(COL_MUTED);
        et.setTextColor(COL_TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f);
        et.setSingleLine(true);
        et.setTypeface(mFontMed);
        et.setGravity(Gravity.CENTER_VERTICAL);
        et.setPadding(dp(9), 0, dp(9), 0);
        et.setBackground(roundRect(Color.parseColor("#D4050A0C"), 8, COL_BORDER, 1));
        return et;
    }

    private void addKv(LinearLayout host, String k, String v) {
        LinearLayout r = makeRow();
        r.setPadding(0, dp(3), 0, dp(3));
        r.addView(makeText(k, 9.2f, COL_MUTED, false), weightLp(1f, -2, 0, 6));
        TextView val = makeText(v, 9.2f, COL_TEXT, true);
        val.setGravity(Gravity.END);
        r.addView(val, wrapLp(0, 0));
        host.addView(r, new LinearLayout.LayoutParams(-1, -2));
        View line = new View(mActivity);
        line.setBackgroundColor(Color.parseColor("#10FFFFFF"));
        host.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private TextView makeText(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(mActivity);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? mFontBold : mFontMed);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private LinearLayout.LayoutParams fixedLp(int wDp, int hDp, int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(wDp), hDp < 0 ? hDp : dp(hDp));
        lp.leftMargin = dp(leftDp);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private LinearLayout.LayoutParams weightLp(float weight, int hPx, int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, hPx, weight);
        lp.leftMargin = dp(leftDp);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private LinearLayout.LayoutParams wrapLp(int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(leftDp);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private LinearLayout.LayoutParams wrapHLp(int hPx, int leftDp, int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, hPx);
        lp.leftMargin = dp(leftDp);
        lp.rightMargin = dp(rightDp);
        return lp;
    }

    private LinearLayout.LayoutParams rowLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams rowHeightLp(int hPx, int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, hPx);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams sepLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(18));
        lp.leftMargin = dp(2);
        lp.rightMargin = dp(6);
        return lp;
    }

    private GradientDrawable roundRect(int fill, int radiusDp, int stroke, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && stroke != 0) gd.setStroke(dp(strokeDp), stroke);
        return gd;
    }

    private int curSpecPid() { return mSpecTarget.optInt("id", -1); }
    private String curSpecNick() { return mSpecTarget.optString("nick", ""); }
    private boolean containsRepId(int id) { return findRepById(id) != null; }

    private JSONObject findRepById(int id) {
        for (int i = 0; i < mRepItems.length(); i++) {
            JSONObject it = mRepItems.optJSONObject(i);
            if (it != null && it.optInt("id", -2) == id) return it;
        }
        return null;
    }

    private int dp(int v) { return Math.round(v * mDensity); }
    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    private static int parseIntSafe(String s, int def) { try { return Integer.parseInt(s); } catch (Throwable ignored) { return def; } }

    private static String formatRub(long v) {
        DecimalFormatSymbols syms = new DecimalFormatSymbols(Locale.US);
        syms.setGroupingSeparator(' ');
        return new DecimalFormat("#,###", syms).format(v) + " ₽";
    }

    private static Typeface safeFont(Activity a, int resId, Typeface fallback) {
        try {
            Typeface tf = ResourcesCompat.getFont(a, resId);
            return tf != null ? tf : fallback;
        } catch (Throwable ignored) { return fallback; }
    }

    private static Bitmap loadCrestBitmap(Activity a) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 4;
            return BitmapFactory.decodeResource(a.getResources(), R.drawable.gc_admin_crest, opts);
        } catch (Throwable t) {
            Log.w(TAG, "Failed loading gc_admin_crest", t);
            return null;
        }
    }
}
