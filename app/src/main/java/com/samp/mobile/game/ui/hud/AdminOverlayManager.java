package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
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
import android.view.ViewGroup;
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
 * Mode 0: hidden
 * Mode 1: compact edge-hugging /sp spectate (~90% of viewport open, camera free, chat visible)
 * Mode 2: modal /rep workspace or 6-tab /apanel (pad locked, chat hidden)
 * Strictly neutral CRMP/RP content with zero coupling to the family system.
 */
public class AdminOverlayManager {
    private static final String TAG = "AdminOverlay";

    public static final int MODE_HIDDEN = 0;
    public static final int MODE_SPEC = 1;
    public static final int MODE_MODAL = 2;

    // Color palette matching approved v2 mockup
    private static final int COL_BG_SCRIM = Color.parseColor("#B8050A0C");
    private static final int COL_GLASS = Color.parseColor("#D10B1114");
    private static final int COL_GLASS_SOLID = Color.parseColor("#F00C1215");
    private static final int COL_CARD = Color.parseColor("#10FFFFFF");
    private static final int COL_BORDER = Color.parseColor("#24FFFFFF");
    private static final int COL_BORDER_G = Color.parseColor("#731ED760");
    private static final int COL_GREEN = Color.parseColor("#1ED760");
    private static final int COL_GREEN_DIM = Color.parseColor("#261ED760");
    private static final int COL_GREEN_TXT = Color.parseColor("#6EFFAE");
    private static final int COL_AMBER = Color.parseColor("#F5B336");
    private static final int COL_AMBER_DIM = Color.parseColor("#29F5B336");
    private static final int COL_AMBER_TXT = Color.parseColor("#FCD34D");
    private static final int COL_RED = Color.parseColor("#EF4444");
    private static final int COL_RED_DIM = Color.parseColor("#2BEF4444");
    private static final int COL_RED_TXT = Color.parseColor("#FCA5A5");
    private static final int COL_BLUE = Color.parseColor("#38BDF8");
    private static final int COL_BLUE_DIM = Color.parseColor("#2638BDF8");
    private static final int COL_BLUE_TXT = Color.parseColor("#7DD3FC");
    private static final int COL_TEXT = Color.parseColor("#F2F7F5");
    private static final int COL_MUTED = Color.parseColor("#93A7A2");

    private static final String[][] REP_TEMPLATE_CATS = {
            {"Жалобы", "Вопросы", "Отказ"},
    };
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
                    "Технические обращения принимаются в официальной поддержке."
            },
            {
                    "Укажите корректный ID игрока и суть жалобы.",
                    "Не спамьте в репорт — ваша заявка уже в очереди.",
                    "По данному вопросу администрация не вмешивается (RP-ситуация).",
                    "Обращение не по теме. Закрываю тикет."
            }
    };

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

    private static final String[][] VEH_PRESETS = {
            {"Sultan", "560"},
            {"Infernus", "411"},
            {"Huntley", "579"},
            {"Premier", "426"},
            {"Elegy", "562"},
            {"NRG-500", "522"},
            {"Faggio", "462"},
            {"Maverick", "487"}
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
    private final LinearLayout mTopLeftSw;
    private final TextView mSwSpec;
    private final TextView mSwRep;
    private final TextView mSwApanel;
    private final FrameLayout mTopRightClose;

    private final FrameLayout mSpecView;
    private final FrameLayout mPanelShell;
    private final LinearLayout mPanelHeader;
    private final FrameLayout mPanelBody;
    private final FrameLayout mModalLayer;
    private final TextView mToastView;

    // Compact /sp views
    private LinearLayout mSpPill;
    private TextView mSpTitle;
    private TextView mSpHp;
    private TextView mSpArm;
    private TextView mSpSpd;
    private TextView mSpPing;
    private final List<View> mSpHideable = new ArrayList<>();
    private LinearLayout mSpDrawer;
    private TextView mDrHpLbl;
    private ProgressBar mDrHpBar;
    private TextView mDrArmLbl;
    private ProgressBar mDrArmBar;
    private TextView mDrHunLbl;
    private ProgressBar mDrHunBar;
    private LinearLayout mDrKvHost;
    private TextView mDrIpBtn;
    private LinearLayout mSpChatPop;
    private LinearLayout mAChatList;
    private ScrollView mAChatScroll;
    private EditText mAChatInput;
    private boolean mCleanHud = false;
    private boolean mShowIp = false;

    // State
    private int mMode = MODE_HIDDEN;
    private String mActiveView = "spec"; // spec | reports | apanel
    private int mMyRank = 1;

    // /sp state
    private JSONObject mSpecTarget = new JSONObject();
    private final List<JSONObject> mAChatLines = new ArrayList<>();

    // /rep state
    private int mRepFilter = 0; // 0=all,1=urgent,2=question,3=work
    private int mRepOpen = 0, mRepWork = 0, mRepDone = 0;
    private JSONArray mRepItems = new JSONArray();
    private JSONArray mRepStaff = new JSONArray();
    private int mSelectedRepId = -1;
    private int mTplCat = 0;

    // /apanel state
    private int mApTab = 0; // 0=players,1=punish,2=veh,3=factions,4=tp,5=world
    private String mApPlayerQuery = "";
    private int mApOnline = 0, mApMaxPlayers = 1000, mApBonus = 1;
    private int mApHour = 12, mApMinute = 0, mApWeather = 1, mApAutoWeather = 1, mApChatLocked = 0;
    private int mApWarnsTot = 0, mApBansTot = 0, mApMutesAct = 0, mApJailsAct = 0;
    private JSONArray mApPlayers = new JSONArray();
    private JSONArray mApPunish = new JSONArray();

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

        // Build /sp compact edge-hugging view
        mSpecView = new FrameLayout(activity);
        mSpecView.setVisibility(View.GONE);
        buildSpecView();
        mRoot.addView(mSpecView, new FrameLayout.LayoutParams(-1, -1));

        // Build shared panel shell for /rep and /apanel
        LinearLayout panelCol = new LinearLayout(activity);
        panelCol.setOrientation(LinearLayout.VERTICAL);
        panelCol.setBackground(roundRect(COL_GLASS_SOLID, 14, COL_BORDER, 1));
        panelCol.setClickable(true);

        mPanelHeader = new LinearLayout(activity);
        mPanelHeader.setOrientation(LinearLayout.HORIZONTAL);
        mPanelHeader.setGravity(Gravity.CENTER_VERTICAL);
        mPanelHeader.setPadding(dp(12), dp(8), dp(12), dp(8));
        panelCol.addView(mPanelHeader, new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));

        View hDiv = new View(activity);
        hDiv.setBackgroundColor(Color.parseColor("#1AFFFFFF"));
        panelCol.addView(hDiv, new LinearLayout.LayoutParams(-1, dp(1)));

        mPanelBody = new FrameLayout(activity);
        panelCol.addView(mPanelBody, new LinearLayout.LayoutParams(-1, 0, 1f));

        mPanelShell = new FrameLayout(activity);
        mPanelShell.setVisibility(View.GONE);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(-1, -1);
        panelLp.setMargins(dp(10), dp(46), dp(10), dp(10));
        mPanelShell.addView(panelCol, panelLp);
        mRoot.addView(mPanelShell, new FrameLayout.LayoutParams(-1, -1));

        // Top-left slim pill switcher
        mTopLeftSw = new LinearLayout(activity);
        mTopLeftSw.setOrientation(LinearLayout.HORIZONTAL);
        mTopLeftSw.setGravity(Gravity.CENTER_VERTICAL);
        mTopLeftSw.setPadding(dp(3), dp(3), dp(3), dp(3));
        mTopLeftSw.setBackground(roundRect(COL_GLASS, 99, COL_BORDER, 1));
        mTopLeftSw.setClickable(true);

        mSwSpec = makeSwTab("/sp", v -> sendSimpleOpen("spec", -1));
        mSwRep = makeSwTab("/rep", v -> sendSimpleOpen("reports", -1));
        mSwApanel = makeSwTab("/apanel", v -> sendSimpleOpen("apanel", -1));
        mTopLeftSw.addView(mSwSpec);
        mTopLeftSw.addView(mSwRep);
        mTopLeftSw.addView(mSwApanel);

        FrameLayout.LayoutParams swLp = new FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP | Gravity.START);
        swLp.setMargins(dp(8), dp(8), 0, 0);
        mRoot.addView(mTopLeftSw, swLp);

        // Top-right slim close button
        mTopRightClose = new FrameLayout(activity);
        mTopRightClose.setBackground(roundRect(COL_RED_DIM, 99, COL_RED, 1));
        mTopRightClose.setClickable(true);
        ImageView closeIv = makeIcon(R.drawable.gc_adm_ic_close, COL_RED_TXT, 14);
        mTopRightClose.addView(closeIv, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        mTopRightClose.setOnClickListener(v -> onTopCloseClicked());
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.END);
        closeLp.setMargins(0, dp(8), dp(8), 0);
        mRoot.addView(mTopRightClose, closeLp);

        // Modal layer
        mModalLayer = new FrameLayout(activity);
        mModalLayer.setVisibility(View.GONE);
        mModalLayer.setBackgroundColor(Color.parseColor("#B5030709"));
        mModalLayer.setClickable(true);
        mModalLayer.setOnClickListener(v -> closeModal());
        mRoot.addView(mModalLayer, new FrameLayout.LayoutParams(-1, -1));

        // Toast pill
        mToastView = new TextView(activity);
        mToastView.setVisibility(View.GONE);
        mToastView.setTypeface(mFontBold);
        mToastView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        mToastView.setTextColor(COL_TEXT);
        mToastView.setPadding(dp(14), dp(7), dp(14), dp(7));
        mToastView.setBackground(roundRect(Color.parseColor("#F0091013"), 99, COL_GREEN, 1));
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        toastLp.topMargin = dp(48);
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
        onTopCloseClicked();
        return true;
    }

    public void destroy() {
        mHandler.removeCallbacksAndMessages(null);
        if (mCrestBitmap != null && !mCrestBitmap.isRecycled()) {
            mCrestBitmap.recycle();
        }
    }

    public void hideLocalOnly() {
        setMode(MODE_HIDDEN, "spec");
    }

    private void onTopCloseClicked() {
        if (mMode == MODE_SPEC) {
            sendAct("spec_exit");
        } else {
            sendAct("close");
        }
        setMode(MODE_HIDDEN, mActiveView);
    }

    /** Called on UI thread when Packet 251 rpcId=245 arrives from server. */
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
                JSONArray pun = obj.optJSONArray("punish");
                mApPunish = pun != null ? pun : new JSONArray();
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
        updateSwitcherHighlights();

        if (newMode == MODE_HIDDEN) {
            mRoot.setVisibility(View.GONE);
            mSpecView.setVisibility(View.GONE);
            mPanelShell.setVisibility(View.GONE);
            closeModal();
        } else if (newMode == MODE_SPEC) {
            mRoot.setVisibility(View.VISIBLE);
            mRoot.setBackgroundColor(Color.TRANSPARENT);
            mRoot.setClickable(false); // camera & touch pass through ~90% of screen!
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

    private void updateSwitcherHighlights() {
        styleSwTab(mSwSpec, "spec".equals(mActiveView));
        styleSwTab(mSwRep, "reports".equals(mActiveView));
        styleSwTab(mSwApanel, "apanel".equals(mActiveView));
        String repLbl = mRepOpen > 0 ? "/rep (" + mRepOpen + ")" : "/rep";
        mSwRep.setText(repLbl);
    }

    private void styleSwTab(TextView tv, boolean active) {
        tv.setTextColor(active ? COL_GREEN_TXT : COL_MUTED);
        tv.setBackground(active ? roundRect(COL_GREEN_DIM, 99, COL_BORDER_G, 1) : null);
    }

    // ==================== COMPACT /sp VIEW ====================

    private void buildSpecView() {
        // Slim top target capsule ONLY
        mSpPill = new LinearLayout(mActivity);
        mSpPill.setOrientation(LinearLayout.HORIZONTAL);
        mSpPill.setGravity(Gravity.CENTER_VERTICAL);
        mSpPill.setPadding(dp(8), 0, dp(8), 0);
        mSpPill.setBackground(roundRect(COL_GLASS, 99, COL_BORDER_G, 1));
        mSpPill.setClickable(true);

        View recDot = new View(mActivity);
        recDot.setBackground(roundRect(COL_RED, 99, 0, 0));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        mSpPill.addView(recDot, dotLp);

        View prevBtn = makeIconBtn(R.drawable.gc_adm_ic_prev, COL_TEXT, 22, v -> sendSpecStep(-1));
        mSpHideable.add(prevBtn);
        mSpPill.addView(prevBtn);

        mSpTitle = makeText("[0] —", 10.5f, COL_TEXT, true);
        mSpTitle.setSingleLine(true);
        mSpTitle.setEllipsize(TextUtils.TruncateAt.END);
        mSpTitle.setMaxWidth(dp(170));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-2, -2);
        titleLp.setMargins(dp(5), 0, dp(7), 0);
        mSpPill.addView(mSpTitle, titleLp);

        mSpHp = makeText("HP 100", 9.5f, COL_RED_TXT, true);
        mSpArm = makeText("Бр 0", 9.5f, COL_BLUE_TXT, true);
        mSpSpd = makeText("0 км/ч", 9.5f, COL_MUTED, false);
        mSpPing = makeText("0 ms", 9.5f, COL_MUTED, false);
        addMargin(mSpPill, mSpHp, 0, 0, 6, 0);
        addMargin(mSpPill, mSpArm, 0, 0, 6, 0);
        addMargin(mSpPill, mSpSpd, 0, 0, 6, 0);
        addMargin(mSpPill, mSpPing, 0, 0, 5, 0);
        mSpHideable.add(mSpSpd);
        mSpHideable.add(mSpPing);

        View nextBtn = makeIconBtn(R.drawable.gc_adm_ic_next, COL_TEXT, 22, v -> sendSpecStep(1));
        mSpHideable.add(nextBtn);
        mSpPill.addView(nextBtn);

        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        pillLp.topMargin = dp(8);
        mSpecView.addView(mSpPill, pillLp);

        // Single slim bottom action dock (no giant sidebars!)
        HorizontalScrollView dockScroll = new HorizontalScrollView(mActivity);
        dockScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout dock = new LinearLayout(mActivity);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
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
            addDockItem(dock, b);
        }
        View sep1 = makeSep();
        mSpHideable.add(sep1);
        addDockItem(dock, sep1);

        View[] pBtns = {
                makeChipBtn("Мут", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("mute", curSpecPid(), curSpecNick())),
                makeChipBtn("ДМГ", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("jail", curSpecPid(), curSpecNick())),
                makeChipBtn("Варн", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("warn", curSpecPid(), curSpecNick())),
                makeChipBtn("Кик", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("kick", curSpecPid(), curSpecNick())),
                makeChipBtn("Бан", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("ban", curSpecPid(), curSpecNick()))
        };
        for (View b : pBtns) {
            mSpHideable.add(b);
            addDockItem(dock, b);
        }
        View sep2 = makeSep();
        mSpHideable.add(sep2);
        addDockItem(dock, sep2);

        View chatBtn = makeDockBtn(R.drawable.gc_adm_ic_chat, "/a", COL_TEXT, COL_CARD, COL_BORDER, v -> togglePopover(mSpChatPop));
        View infoBtn = makeDockBtn(R.drawable.gc_adm_ic_info, "Инфо", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> togglePopover(mSpDrawer));
        mSpHideable.add(chatBtn);
        mSpHideable.add(infoBtn);
        addDockItem(dock, chatBtn);
        addDockItem(dock, infoBtn);

        View eyeBtn = makeIconBtn(R.drawable.gc_adm_ic_eye, COL_TEXT, 28, v -> toggleCleanHud());
        eyeBtn.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
        dock.addView(eyeBtn);

        dockScroll.addView(dock);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dockLp.setMargins(dp(10), 0, dp(10), dp(8));
        mSpecView.addView(dockScroll, dockLp);

        // Collapsible right Info Drawer (CLOSED by default!)
        mSpDrawer = new LinearLayout(mActivity);
        mSpDrawer.setOrientation(LinearLayout.VERTICAL);
        mSpDrawer.setPadding(dp(10), dp(10), dp(10), dp(10));
        mSpDrawer.setBackground(roundRect(COL_GLASS_SOLID, 12, COL_BORDER, 1));
        mSpDrawer.setVisibility(View.GONE);
        mSpDrawer.setClickable(true);

        LinearLayout dHead = new LinearLayout(mActivity);
        dHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView dTitle = makeText("ИНФО ОБ ИГРОКЕ", 9f, COL_GREEN_TXT, true);
        dHead.addView(dTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        dHead.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 20, v -> mSpDrawer.setVisibility(View.GONE)));
        mSpDrawer.addView(dHead);

        mDrHpLbl = makeText("HP: 100/100", 9f, COL_MUTED, true);
        mDrHpBar = makeBar(COL_RED);
        mDrArmLbl = makeText("Броня: 0/100", 9f, COL_MUTED, true);
        mDrArmBar = makeBar(COL_BLUE);
        mDrHunLbl = makeText("Сытость: 100/100", 9f, COL_MUTED, true);
        mDrHunBar = makeBar(COL_AMBER);
        addMargin(mSpDrawer, mDrHpLbl, 0, 5, 0, 2);
        mSpDrawer.addView(mDrHpBar, new LinearLayout.LayoutParams(-1, dp(4)));
        addMargin(mSpDrawer, mDrArmLbl, 0, 5, 0, 2);
        mSpDrawer.addView(mDrArmBar, new LinearLayout.LayoutParams(-1, dp(4)));
        addMargin(mSpDrawer, mDrHunLbl, 0, 5, 0, 2);
        mSpDrawer.addView(mDrHunBar, new LinearLayout.LayoutParams(-1, dp(4)));

        ScrollView kvScroll = new ScrollView(mActivity);
        mDrKvHost = new LinearLayout(mActivity);
        mDrKvHost.setOrientation(LinearLayout.VERTICAL);
        kvScroll.addView(mDrKvHost);
        LinearLayout.LayoutParams kvLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        kvLp.topMargin = dp(6);
        mSpDrawer.addView(kvScroll, kvLp);

        LinearLayout dFoot = new LinearLayout(mActivity);
        dFoot.setOrientation(LinearLayout.HORIZONTAL);
        mDrIpBtn = makeChipBtn("IP: скрыт", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> {
            mShowIp = !mShowIp;
            renderSpecData();
        });
        TextView spnBtn = makeChipBtn("Спавн", COL_TEXT, COL_CARD, COL_BORDER, v -> sendPidAct("spawn"));
        dFoot.addView(mDrIpBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        View spc = new View(mActivity);
        dFoot.addView(spc, new LinearLayout.LayoutParams(dp(4), 1));
        dFoot.addView(spnBtn, new LinearLayout.LayoutParams(0, -2, 1f));
        addMargin(mSpDrawer, dFoot, 0, 6, 0, 0);

        FrameLayout.LayoutParams drLp = new FrameLayout.LayoutParams(dp(224), -1, Gravity.END);
        drLp.setMargins(0, dp(46), dp(8), dp(54));
        mSpecView.addView(mSpDrawer, drLp);

        // Collapsible /a Admin Chat Popover (CLOSED by default!)
        mSpChatPop = new LinearLayout(mActivity);
        mSpChatPop.setOrientation(LinearLayout.VERTICAL);
        mSpChatPop.setPadding(dp(9), dp(8), dp(9), dp(8));
        mSpChatPop.setBackground(roundRect(COL_GLASS_SOLID, 12, COL_BORDER, 1));
        mSpChatPop.setVisibility(View.GONE);
        mSpChatPop.setClickable(true);

        LinearLayout cHead = new LinearLayout(mActivity);
        cHead.setGravity(Gravity.CENTER_VERTICAL);
        cHead.addView(makeText("АДМИН-ЧАТ (/a)", 9f, COL_GREEN_TXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        cHead.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 20, v -> mSpChatPop.setVisibility(View.GONE)));
        mSpChatPop.addView(cHead);

        mAChatScroll = new ScrollView(mActivity);
        mAChatList = new LinearLayout(mActivity);
        mAChatList.setOrientation(LinearLayout.VERTICAL);
        mAChatScroll.addView(mAChatList);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(-1, dp(96));
        csLp.setMargins(0, dp(4), 0, dp(5));
        mSpChatPop.addView(mAChatScroll, csLp);

        LinearLayout cRow = new LinearLayout(mActivity);
        cRow.setGravity(Gravity.CENTER_VERTICAL);
        mAChatInput = makeInput("Сообщение в /a...");
        mAChatInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        mAChatInput.setOnEditorActionListener((tv, id, ev) -> {
            sendAChat();
            return true;
        });
        cRow.addView(mAChatInput, new LinearLayout.LayoutParams(0, dp(32), 1f));
        View sendBtn = makeIconBtn(R.drawable.gc_adm_ic_send, Color.parseColor("#052010"), 32, v -> sendAChat());
        sendBtn.setBackground(roundRect(COL_GREEN, 8, 0, 0));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(dp(32), dp(32));
        sbLp.leftMargin = dp(5);
        cRow.addView(sendBtn, sbLp);
        mSpChatPop.addView(cRow);

        FrameLayout.LayoutParams cpLp = new FrameLayout.LayoutParams(dp(300), -2, Gravity.START | Gravity.BOTTOM);
        cpLp.setMargins(dp(8), 0, 0, dp(54));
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
            mAChatList.addView(tv);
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
        addHeaderBrand(mPanelHeader, "Репорты и обращения");
        addMargin(mPanelHeader, makePill("В очереди: " + mRepOpen, COL_RED_TXT, COL_RED_DIM, COL_RED), 8, 0, 0, 0);
        addMargin(mPanelHeader, makePill("В работе: " + mRepWork, COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), 5, 0, 0, 0);
        addMargin(mPanelHeader, makePill("Закрыто: " + mRepDone, COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), 5, 0, 0, 0);
        mPanelHeader.addView(new View(mActivity), new LinearLayout.LayoutParams(0, 1, 1f));
        mPanelHeader.addView(makeChipBtn("Состав (" + mRepStaff.length() + ")", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> openStaffModal()));
        addMargin(mPanelHeader, makeIconBtn(R.drawable.gc_adm_ic_next, COL_TEXT, 26, v -> sendRepRefresh(mRepFilter)), 6, 0, 0, 0);

        mPanelBody.removeAllViews();
        LinearLayout split = new LinearLayout(mActivity);
        split.setOrientation(LinearLayout.HORIZONTAL);

        // Left Queue (42%)
        LinearLayout left = new LinearLayout(mActivity);
        left.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView fScroll = new HorizontalScrollView(mActivity);
        fScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout fRow = new LinearLayout(mActivity);
        fRow.setPadding(dp(8), dp(7), dp(8), dp(7));
        String[] fNames = {"Все", "Жалобы", "Вопросы", "В работе"};
        for (int i = 0; i < fNames.length; i++) {
            final int fi = i;
            boolean act = (mRepFilter == fi);
            TextView b = makeChipBtn(fNames[i], act ? COL_GREEN_TXT : COL_MUTED,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> sendRepRefresh(fi));
            addMargin(fRow, b, 0, 0, 5, 0);
        }
        fScroll.addView(fRow);
        left.addView(fScroll);

        View fDiv = new View(mActivity);
        fDiv.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        left.addView(fDiv, new LinearLayout.LayoutParams(-1, dp(1)));

        ScrollView qScroll = new ScrollView(mActivity);
        LinearLayout qList = new LinearLayout(mActivity);
        qList.setOrientation(LinearLayout.VERTICAL);
        qList.setPadding(dp(7), dp(7), dp(7), dp(7));
        if (mRepItems.length() == 0) {
            qList.addView(makeText("Очередь пуста. Новые обращения появятся здесь.", 10.5f, COL_MUTED, false));
        } else {
            for (int i = 0; i < mRepItems.length(); i++) {
                JSONObject it = mRepItems.optJSONObject(i);
                if (it == null) continue;
                qList.addView(buildRepQueueCard(it));
            }
        }
        qScroll.addView(qList);
        left.addView(qScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        split.addView(left, new LinearLayout.LayoutParams(0, -1, 0.43f));

        View vDiv = new View(mActivity);
        vDiv.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        split.addView(vDiv, new LinearLayout.LayoutParams(dp(1), -1));

        // Right Workspace (57%)
        LinearLayout right = new LinearLayout(mActivity);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(11), dp(9), dp(11), dp(9));
        JSONObject sel = findRepById(mSelectedRepId);
        if (sel == null) {
            right.setGravity(Gravity.CENTER);
            right.addView(makeText("Выберите обращение из очереди слева.", 11f, COL_MUTED, false));
        } else {
            buildRepDetail(right, sel);
        }
        split.addView(right, new LinearLayout.LayoutParams(0, -1, 0.57f));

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
                selected ? COL_BORDER_G : Color.parseColor("#14FFFFFF"), 1));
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

        LinearLayout top = new LinearLayout(mActivity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(makeText("#" + rid + " " + it.optString("from", ""), 10f, COL_TEXT, true),
                new LinearLayout.LayoutParams(0, -2, 1f));
        if ("work".equals(status)) {
            addMargin(top, makePill("В работе", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), 0, 0, 4, 0);
        }
        top.addView(makeText(it.optString("age", ""), 8.8f, COL_MUTED, false));
        inner.addView(top);

        TextView msg = makeText(it.optString("text", ""), 9.6f, Color.parseColor("#D7E4E0"), false);
        msg.setMaxLines(2);
        msg.setEllipsize(TextUtils.TruncateAt.END);
        addMargin(inner, msg, 0, 3, 0, 0);

        card.addView(inner, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(5);
        card.setLayoutParams(lp);
        return card;
    }

    private void buildRepDetail(LinearLayout host, JSONObject sel) {
        final int rid = sel.optInt("id", 0);
        final int pid = sel.optInt("pid", -1);
        String claimed = sel.optString("claimed", "");

        // Top action strip
        LinearLayout top = new LinearLayout(mActivity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout meta = new LinearLayout(mActivity);
        meta.setOrientation(LinearLayout.VERTICAL);
        meta.addView(makeText("Тикет #" + rid + " · " + sel.optString("from", ""), 11.5f, COL_TEXT, true));
        String sub = claimed.isEmpty() ? "Ожидает ответа · " + sel.optString("age", "") : "Ведёт: " + claimed;
        meta.addView(makeText(sub, 9f, COL_MUTED, false));
        top.addView(meta, new LinearLayout.LayoutParams(0, -2, 1f));

        addMargin(top, makeChipBtn("Взять", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendRepIdAct("rep_claim", rid)), 0, 0, 4, 0);
        addMargin(top, makeChipBtn("/sp", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("spec", pid)), 0, 0, 4, 0);
        addMargin(top, makeChipBtn("ТП", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendTargetAct("goto", pid)), 0, 0, 4, 0);
        top.addView(makeChipBtn("Закрыть", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> sendRepIdAct("rep_close", rid)));
        host.addView(top);

        // Message history
        ScrollView hScroll = new ScrollView(mActivity);
        LinearLayout hList = new LinearLayout(mActivity);
        hList.setOrientation(LinearLayout.VERTICAL);
        hList.setPadding(dp(2), dp(6), dp(2), dp(6));
        JSONArray hist = sel.optJSONArray("hist");
        if (hist != null) {
            for (int i = 0; i < hist.length(); i++) {
                JSONObject m = hist.optJSONObject(i);
                if (m == null) continue;
                boolean isIn = m.optInt("in", 1) != 0;
                LinearLayout bWrap = new LinearLayout(mActivity);
                bWrap.setGravity(isIn ? Gravity.START : Gravity.END);
                TextView bubble = makeText(m.optString("who", "") + ": " + m.optString("txt", ""),
                        9.8f, COL_TEXT, false);
                bubble.setPadding(dp(9), dp(6), dp(9), dp(6));
                bubble.setBackground(roundRect(isIn ? COL_CARD : COL_GREEN_DIM, 9,
                        isIn ? COL_BORDER : COL_BORDER_G, 1));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
                blp.bottomMargin = dp(4);
                bWrap.addView(bubble, blp);
                hList.addView(bWrap, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        hScroll.addView(hList);
        LinearLayout.LayoutParams hsLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        hsLp.setMargins(0, dp(5), 0, dp(5));
        host.addView(hScroll, hsLp);
        hScroll.post(() -> hScroll.fullScroll(View.FOCUS_DOWN));

        // Reply input
        LinearLayout rRow = new LinearLayout(mActivity);
        rRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText replyInp = makeInput("Введите ответ игроку...");
        rRow.addView(replyInp, new LinearLayout.LayoutParams(0, dp(34), 1f));
        TextView sendBtn = makeChipBtn("Отправить", Color.parseColor("#052010"), COL_GREEN, 0, v -> {
            String txt = replyInp.getText().toString().trim();
            if (txt.isEmpty()) return;
            sendRepReply(rid, txt);
            replyInp.setText("");
        });
        addMargin(rRow, sendBtn, 6, 0, 0, 0);
        host.addView(rRow);

        // Neutral categorized templates
        LinearLayout catRow = new LinearLayout(mActivity);
        catRow.setGravity(Gravity.CENTER_VERTICAL);
        addMargin(catRow, makeText("ШАБЛОНЫ:", 8.5f, COL_GREEN_TXT, true), 0, 0, 6, 0);
        for (int c = 0; c < REP_TEMPLATE_CATS[0].length; c++) {
            final int ci = c;
            boolean act = (mTplCat == ci);
            addMargin(catRow, makeChipBtn(REP_TEMPLATE_CATS[0][c], act ? COL_GREEN_TXT : COL_MUTED,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> {
                        mTplCat = ci;
                        renderReportsPanel();
                    }), 0, 0, 4, 0);
        }
        addMargin(host, catRow, 0, 6, 0, 4);

        HorizontalScrollView tScroll = new HorizontalScrollView(mActivity);
        tScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout tRow = new LinearLayout(mActivity);
        for (String tpl : REP_TEMPLATES[mTplCat]) {
            String shortLbl = tpl.length() > 30 ? tpl.substring(0, 29) + "…" : tpl;
            TextView chip = makeChipBtn(shortLbl, COL_TEXT, COL_CARD, COL_BORDER, v -> replyInp.setText(tpl));
            addMargin(tRow, chip, 0, 0, 5, 0);
        }
        tScroll.addView(tRow);
        host.addView(tScroll);
    }

    private void openStaffModal() {
        LinearLayout box = openModalBox("СОСТАВ ОНЛАЙН", 360);
        if (mRepStaff.length() == 0) {
            box.addView(makeText("Нет активных администраторов.", 10.5f, COL_MUTED, false));
        } else {
            for (int i = 0; i < mRepStaff.length(); i++) {
                JSONObject s = mRepStaff.optJSONObject(i);
                if (s == null) continue;
                LinearLayout row = new LinearLayout(mActivity);
                row.setPadding(dp(8), dp(6), dp(8), dp(6));
                row.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
                row.addView(makeText("[" + s.optInt("id", 0) + "] " + s.optString("nick", ""), 10.5f, COL_TEXT, true),
                        new LinearLayout.LayoutParams(0, -2, 1f));
                addMargin(row, makePill("Ур. " + s.optInt("rank", 1), COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), 0, 0, 5, 0);
                row.addView(makeText(s.optString("status", "В игре"), 9.5f, COL_MUTED, false));
                addMargin(box, row, 0, 0, 0, 4);
            }
        }
        addMargin(box, makeChipBtn("Закрыть", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()), 0, 6, 0, 0);
    }

    // ==================== /apanel 6-TAB ADMIN PANEL ====================

    private void renderApanel() {
        mPanelHeader.removeAllViews();
        addHeaderBrand(mPanelHeader, "Панель администратора");
        addMargin(mPanelHeader, makePill("Онлайн: " + mApOnline + " / " + mApMaxPlayers, COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G), 8, 0, 0, 0);
        addMargin(mPanelHeader, makePill("PayDay: x" + mApBonus, COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER), 5, 0, 0, 0);
        mPanelHeader.addView(new View(mActivity), new LinearLayout.LayoutParams(0, 1, 1f));
        mPanelHeader.addView(makePill("Доступ: Ур. " + mMyRank, COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE));

        mPanelBody.removeAllViews();
        LinearLayout shell = new LinearLayout(mActivity);
        shell.setOrientation(LinearLayout.HORIZONTAL);

        // Left Nav Rail with crisp vector icons
        ScrollView navScroll = new ScrollView(mActivity);
        LinearLayout nav = new LinearLayout(mActivity);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(7), dp(8), dp(7), dp(8));

        String[] tNames = {"Игроки", "Наказания", "Транспорт", "Фракции", "Телепорты", "Сервер и мир"};
        int[] tIcons = {
                R.drawable.gc_adm_ic_players, R.drawable.gc_adm_ic_punish, R.drawable.gc_adm_ic_veh,
                R.drawable.gc_adm_ic_factions, R.drawable.gc_adm_ic_tp, R.drawable.gc_adm_ic_world
        };
        for (int i = 0; i < tNames.length; i++) {
            final int ti = i;
            boolean act = (mApTab == ti);
            LinearLayout tab = new LinearLayout(mActivity);
            tab.setOrientation(LinearLayout.HORIZONTAL);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setPadding(dp(9), dp(8), dp(9), dp(8));
            tab.setBackground(act ? roundRect(COL_GREEN_DIM, 9, COL_BORDER_G, 1) : null);
            tab.setClickable(true);
            tab.setOnClickListener(v -> {
                mApTab = ti;
                renderApanel();
            });
            ImageView ic = makeIcon(tIcons[i], act ? COL_GREEN_TXT : COL_MUTED, 15);
            tab.addView(ic);
            addMargin(tab, makeText(tNames[i], 10.5f, act ? COL_GREEN_TXT : COL_MUTED, true), 7, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(3);
            nav.addView(tab, lp);
        }
        navScroll.addView(nav);
        shell.addView(navScroll, new LinearLayout.LayoutParams(dp(142), -1));

        View vDiv = new View(mActivity);
        vDiv.setBackgroundColor(Color.parseColor("#14FFFFFF"));
        shell.addView(vDiv, new LinearLayout.LayoutParams(dp(1), -1));

        // Right tab body
        ScrollView mainScroll = new ScrollView(mActivity);
        LinearLayout main = new LinearLayout(mActivity);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dp(11), dp(10), dp(11), dp(10));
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
        LinearLayout sRow = new LinearLayout(mActivity);
        sRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText search = makeInput("Поиск по нику или ID...");
        search.setText(mApPlayerQuery);
        sRow.addView(search, new LinearLayout.LayoutParams(0, dp(34), 1f));
        addMargin(sRow, makeChipBtn("Обновить", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("apanel", -1)), 6, 0, 0, 0);
        main.addView(sRow);

        final LinearLayout list = new LinearLayout(mActivity);
        list.setOrientation(LinearLayout.VERTICAL);
        addMargin(main, list, 0, 7, 0, 0);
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

            LinearLayout row = new LinearLayout(mActivity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(9), dp(7), dp(9), dp(7));
            row.setBackground(roundRect(COL_CARD, 9, COL_BORDER, 1));

            LinearLayout info = new LinearLayout(mActivity);
            info.setOrientation(LinearLayout.VERTICAL);
            info.addView(makeText("[" + pid + "] " + nick, 10.5f, COL_TEXT, true));
            info.addView(makeText("Ур. " + p.optInt("lvl", 1) + " · HP " + p.optInt("hp", 0)
                    + " · " + p.optInt("ping", 0) + " ms · " + p.optString("veh", "Пешком"),
                    9f, COL_MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

            addMargin(row, makeChipBtn("/sp", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendSimpleOpen("spec", pid)), 0, 0, 4, 0);
            addMargin(row, makeChipBtn("ТП", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendTargetAct("goto", pid)), 0, 0, 4, 0);
            addMargin(row, makeChipBtn("ДМГ", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> openPunishModal("jail", pid, nick)), 0, 0, 4, 0);
            row.addView(makeChipBtn("Бан", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openPunishModal("ban", pid, nick)));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(4);
            list.addView(row, lp);
        }
        if (shown == 0) list.addView(makeText("Игроки не найдены.", 10.5f, COL_MUTED, false));
    }

    private void buildApPunish(LinearLayout main) {
        LinearLayout stats = new LinearLayout(mActivity);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(makeStatBox("Варнов", String.valueOf(mApWarnsTot)), new LinearLayout.LayoutParams(0, -2, 1f));
        View b2 = makeStatBox("Банов", String.valueOf(mApBansTot));
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, -2, 1f); l2.leftMargin = dp(5);
        stats.addView(b2, l2);
        View b3 = makeStatBox("Мутов", String.valueOf(mApMutesAct));
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(0, -2, 1f); l3.leftMargin = dp(5);
        stats.addView(b3, l3);
        View b4 = makeStatBox("Деморган", String.valueOf(mApJailsAct));
        LinearLayout.LayoutParams l4 = new LinearLayout.LayoutParams(0, -2, 1f); l4.leftMargin = dp(5);
        stats.addView(b4, l4);
        main.addView(stats);

        // Offline unpunish bar
        LinearLayout off = new LinearLayout(mActivity);
        off.setGravity(Gravity.CENTER_VERTICAL);
        final EditText nickInp = makeInput("Никнейм для снятия...");
        off.addView(nickInp, new LinearLayout.LayoutParams(0, dp(34), 1f));
        addMargin(off, makeChipBtn("Снять бан", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> sendOfflineUnpunish("unban", nickInp.getText().toString().trim())), 5, 0, 4, 0);
        addMargin(off, makeChipBtn("Снять варн", COL_AMBER_TXT, COL_AMBER_DIM, COL_AMBER, v -> sendOfflineUnpunish("unwarn", nickInp.getText().toString().trim())), 0, 0, 4, 0);
        off.addView(makeChipBtn("Снять мут", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendOfflineUnpunish("unmute", nickInp.getText().toString().trim())));
        addMargin(main, off, 0, 8, 0, 8);

        main.addView(makeText("ЖУРНАЛ НАКАЗАНИЙ", 9f, COL_GREEN_TXT, true));
        if (mApPunish.length() == 0) {
            addMargin(main, makeText("Записей пока нет.", 10f, COL_MUTED, false), 0, 4, 0, 0);
            return;
        }
        for (int i = 0; i < mApPunish.length(); i++) {
            JSONObject it = mApPunish.optJSONObject(i);
            if (it == null) continue;
            final String act = it.optString("action", "");
            final String tgt = it.optString("target", "");
            LinearLayout row = new LinearLayout(mActivity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            row.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
            row.addView(makeText(act.toUpperCase(Locale.ROOT), 9f, COL_AMBER_TXT, true), new LinearLayout.LayoutParams(dp(64), -2));
            row.addView(makeText(tgt + " ← " + it.optString("actor", ""), 9.8f, COL_TEXT, false),
                    new LinearLayout.LayoutParams(0, -2, 1f));
            addMargin(row, makeText(it.optString("age", ""), 8.8f, COL_MUTED, false), 0, 0, 6, 0);
            if ("ban".equals(act) || "warn".equals(act) || "mute".equals(act) || "jail".equals(act)) {
                row.addView(makeChipBtn("Снять", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G,
                        v -> sendOfflineUnpunish("un" + act, tgt)));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(4);
            main.addView(row, lp);
        }
    }

    private void buildApVehicles(LinearLayout main) {
        LinearLayout spRow = new LinearLayout(mActivity);
        spRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText modelInp = makeInput("ID модели (400-611), напр. 560");
        modelInp.setInputType(InputType.TYPE_CLASS_NUMBER);
        spRow.addView(modelInp, new LinearLayout.LayoutParams(0, dp(34), 1f));
        addMargin(spRow, makeChipBtn("Создать авто", Color.parseColor("#052010"), COL_GREEN, 0, v -> {
            int m = parseIntSafe(modelInp.getText().toString().trim(), 560);
            sendVehSpawn(m);
        }), 6, 0, 0, 0);
        main.addView(spRow);

        addMargin(main, makeText("БЫСТРЫЙ СПАВН", 9f, COL_GREEN_TXT, true), 0, 9, 0, 4);
        LinearLayout g1 = new LinearLayout(mActivity);
        LinearLayout g2 = new LinearLayout(mActivity);
        for (int i = 0; i < VEH_PRESETS.length; i++) {
            final int model = Integer.parseInt(VEH_PRESETS[i][1]);
            View btn = makeChipBtn(VEH_PRESETS[i][0] + " (" + model + ")", COL_TEXT, COL_CARD, COL_BORDER, v -> sendVehSpawn(model));
            LinearLayout row = (i < 4) ? g1 : g2;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.rightMargin = dp(4);
            row.addView(btn, lp);
        }
        main.addView(g1);
        addMargin(main, g2, 0, 5, 0, 0);

        addMargin(main, makeText("УПРАВЛЕНИЕ ТРАНСПОРТОМ", 9f, COL_GREEN_TXT, true), 0, 10, 0, 5);
        LinearLayout ops = new LinearLayout(mActivity);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        String[][] opDefs = {
                {"Починить", "fix"}, {"Топливо", "fuel"}, {"Флип", "flip"},
                {"Удалить", "del"}, {"Респавн пустых", "respawn_all"}
        };
        for (int i = 0; i < opDefs.length; i++) {
            final String op = opDefs[i][1];
            boolean danger = "del".equals(op);
            View b = makeChipBtn(opDefs[i][0], danger ? COL_RED_TXT : COL_TEXT,
                    danger ? COL_RED_DIM : COL_CARD, danger ? COL_RED : COL_BORDER, v -> sendVehOp(op));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i < opDefs.length - 1) lp.rightMargin = dp(4);
            ops.addView(b, lp);
        }
        main.addView(ops);
    }

    private void buildApFactions(LinearLayout main) {
        main.addView(makeText("МНОЖИТЕЛЬ PAYDAY", 9f, COL_GREEN_TXT, true));
        LinearLayout bRow = new LinearLayout(mActivity);
        for (int m = 1; m <= 3; m++) {
            final int mult = m;
            boolean act = (mApBonus == mult);
            View btn = makeChipBtn("PayDay x" + mult, act ? Color.parseColor("#052010") : COL_TEXT,
                    act ? COL_GREEN : COL_CARD, act ? 0 : COL_BORDER, v -> sendSetBonus(mult));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (m < 3) lp.rightMargin = dp(5);
            bRow.addView(btn, lp);
        }
        addMargin(main, bRow, 0, 5, 0, 10);

        main.addView(makeText("ВЫДАТЬ / ЗАБРАТЬ ДЕНЬГИ И СКИН", 9f, COL_GREEN_TXT, true));
        LinearLayout mRow = new LinearLayout(mActivity);
        final EditText pidInp = makeInput("ID игрока");
        pidInp.setInputType(InputType.TYPE_CLASS_NUMBER);
        final EditText valInp = makeInput("Сумма (+/-)");
        valInp.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        mRow.addView(pidInp, new LinearLayout.LayoutParams(dp(84), dp(34)));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, dp(34), 1f); vlp.leftMargin = dp(5);
        mRow.addView(valInp, vlp);
        addMargin(mRow, makeChipBtn("Деньги", COL_GREEN_TXT, COL_GREEN_DIM, COL_BORDER_G, v -> {
            int p = parseIntSafe(pidInp.getText().toString().trim(), -1);
            int a = parseIntSafe(valInp.getText().toString().trim(), 0);
            sendSetMoney(p, a);
        }), 5, 0, 0, 0);
        addMargin(mRow, makeChipBtn("Скин ID", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> {
            int p = parseIntSafe(pidInp.getText().toString().trim(), -1);
            int s = parseIntSafe(valInp.getText().toString().trim(), -1);
            sendSetSkin(p, s);
        }), 4, 0, 0, 0);
        addMargin(main, mRow, 0, 5, 0, 10);

        main.addView(makeText("ОРГАНИЗАЦИИ СЕРВЕРА", 9f, COL_GREEN_TXT, true));
        for (int i = 0; i < FACTION_LIST.length; i += 2) {
            LinearLayout r = new LinearLayout(mActivity);
            for (int j = 0; j < 2 && i + j < FACTION_LIST.length; j++) {
                LinearLayout card = new LinearLayout(mActivity);
                card.setPadding(dp(9), dp(7), dp(9), dp(7));
                card.setBackground(roundRect(COL_CARD, 8, COL_BORDER, 1));
                card.addView(makeText((i + j + 1) + ". " + FACTION_LIST[i + j], 10f, COL_TEXT, true));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (j == 0) lp.rightMargin = dp(5);
                r.addView(card, lp);
            }
            addMargin(main, r, 0, 4, 0, 0);
        }
    }

    private void buildApTeleports(LinearLayout main) {
        LinearLayout coordRow = new LinearLayout(mActivity);
        final EditText xInp = makeInput("X");
        final EditText yInp = makeInput("Y");
        final EditText zInp = makeInput("Z");
        final EditText vwInp = makeInput("VW");
        final EditText intInp = makeInput("Int");
        vwInp.setText("0"); intInp.setText("0");
        EditText[] eds = {xInp, yInp, zInp, vwInp, intInp};
        float[] ws = {1f, 1f, 1f, 0.55f, 0.55f};
        for (int i = 0; i < eds.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), ws[i]);
            lp.rightMargin = dp(4);
            coordRow.addView(eds[i], lp);
        }
        coordRow.addView(makeChipBtn("ТП", Color.parseColor("#052010"), COL_GREEN, 0, v ->
                sendTp(xInp.getText().toString().trim(), yInp.getText().toString().trim(),
                        zInp.getText().toString().trim(),
                        parseIntSafe(vwInp.getText().toString().trim(), 0),
                        parseIntSafe(intInp.getText().toString().trim(), 0))));
        main.addView(coordRow);

        addMargin(main, makeText("ТОЧКИ ГОРОДА (ATRIUM)", 9f, COL_GREEN_TXT, true), 0, 9, 0, 4);
        for (int i = 0; i < TP_PRESETS.length; i += 2) {
            LinearLayout row = new LinearLayout(mActivity);
            for (int j = 0; j < 2 && i + j < TP_PRESETS.length; j++) {
                final String[] p = TP_PRESETS[i + j];
                View btn = makeChipBtn(p[0], COL_TEXT, COL_CARD, COL_BORDER,
                        v -> sendTp(p[1], p[2], p[3], Integer.parseInt(p[4]), Integer.parseInt(p[5])));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (j == 0) lp.rightMargin = dp(5);
                row.addView(btn, lp);
            }
            addMargin(main, row, 0, 4, 0, 0);
        }
    }

    private void buildApWorld(LinearLayout main) {
        LinearLayout timeCard = new LinearLayout(mActivity);
        timeCard.setOrientation(LinearLayout.VERTICAL);
        timeCard.setPadding(dp(10), dp(9), dp(10), dp(9));
        timeCard.setBackground(roundRect(COL_CARD, 10, COL_BORDER, 1));
        final TextView tLbl = makeText(String.format(Locale.US, "Время сервера: %02d:%02d", mApHour, mApMinute), 10.5f, COL_TEXT, true);
        timeCard.addView(tLbl);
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
        addMargin(timeCard, tBar, 0, 4, 0, 2);
        timeCard.addView(makeChipBtn("Авто-время", COL_BLUE_TXT, COL_BLUE_DIM, COL_BLUE, v -> sendWorldTime(-1)));
        main.addView(timeCard);

        LinearLayout wRow = new LinearLayout(mActivity);
        String[][] wDefs = {{"Ясно", "1"}, {"Солнечно", "0"}, {"Облачно", "7"}, {"Дождь", "8"}, {"Туман", "9"}, {"Авто", "-1"}};
        for (int i = 0; i < wDefs.length; i++) {
            final int w = Integer.parseInt(wDefs[i][1]);
            boolean act = (w == -1 && mApAutoWeather == 1) || (w >= 0 && mApAutoWeather == 0 && mApWeather == w);
            View b = makeChipBtn(wDefs[i][0], act ? COL_GREEN_TXT : COL_TEXT,
                    act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> sendWorldWeather(w));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i < wDefs.length - 1) lp.rightMargin = dp(4);
            wRow.addView(b, lp);
        }
        addMargin(main, wRow, 0, 7, 0, 7);

        LinearLayout ctrlRow = new LinearLayout(mActivity);
        View lockBtn = makeChipBtn(mApChatLocked != 0 ? "Открыть чат" : "Блок чата",
                mApChatLocked != 0 ? COL_GREEN_TXT : COL_AMBER_TXT,
                mApChatLocked != 0 ? COL_GREEN_DIM : COL_AMBER_DIM,
                mApChatLocked != 0 ? COL_BORDER_G : COL_AMBER, v -> sendAct("chat_lock"));
        View ccBtn = makeChipBtn("Очистить чат", COL_TEXT, COL_CARD, COL_BORDER, v -> sendAct("clear_chat"));
        View rstBtn = makeChipBtn("Рестарт (10с)", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> openRestartConfirm());
        View[] ctrls = {lockBtn, ccBtn, rstBtn};
        for (int i = 0; i < ctrls.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i < ctrls.length - 1) lp.rightMargin = dp(5);
            ctrlRow.addView(ctrls[i], lp);
        }
        main.addView(ctrlRow);

        LinearLayout aoRow = new LinearLayout(mActivity);
        aoRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText aoInp = makeInput("Объявление на весь сервер (/msg)...");
        aoRow.addView(aoInp, new LinearLayout.LayoutParams(0, dp(34), 1f));
        addMargin(aoRow, makeChipBtn("Отправить /msg", Color.parseColor("#052010"), COL_GREEN, 0, v -> {
            String txt = aoInp.getText().toString().trim();
            if (txt.isEmpty()) return;
            try {
                JSONObject o = new JSONObject();
                o.put("act", "announce");
                o.put("text", txt);
                sendPayload(o);
                aoInp.setText("");
            } catch (Throwable ignored) {}
        }), 6, 0, 0, 0);
        addMargin(main, aoRow, 0, 8, 0, 0);
    }

    // ==================== MODALS ====================

    private void openPunishModal(final String kind, final int pid, final String nick) {
        String title = "Наказание";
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

        final LinearLayout box = openModalBox(title + " · [" + pid + "] " + nick, 390);
        final EditText rsnInp = makeInput("Причина...");
        rsnInp.setText(selReason[0]);

        final LinearLayout durRow = new LinearLayout(mActivity);
        final LinearLayout rsnRow = new LinearLayout(mActivity);
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            durRow.removeAllViews();
            for (int i = 0; i < durs.length; i++) {
                final int vNum = vals[i];
                boolean act = (selVal[0] == vNum);
                addMargin(durRow, makeChipBtn(durs[i], act ? COL_GREEN_TXT : COL_MUTED,
                        act ? COL_GREEN_DIM : COL_CARD, act ? COL_BORDER_G : COL_BORDER, v -> {
                            selVal[0] = vNum; refresh[0].run();
                        }), 0, 0, 4, 0);
            }
            rsnRow.removeAllViews();
            for (final String r : reasons) {
                boolean act = r.equals(selReason[0]);
                addMargin(rsnRow, makeChipBtn(r, act ? COL_AMBER_TXT : COL_MUTED,
                        act ? COL_AMBER_DIM : COL_CARD, act ? COL_AMBER : COL_BORDER, v -> {
                            selReason[0] = r; rsnInp.setText(r); refresh[0].run();
                        }), 0, 0, 4, 0);
            }
        };
        refresh[0].run();

        box.addView(makeText("СРОК", 8.5f, COL_GREEN_TXT, true));
        addMargin(box, durRow, 0, 3, 0, 7);
        box.addView(makeText("ПРИЧИНА", 8.5f, COL_GREEN_TXT, true));
        addMargin(box, rsnRow, 0, 3, 0, 5);
        box.addView(rsnInp, new LinearLayout.LayoutParams(-1, dp(34)));

        LinearLayout acts = new LinearLayout(mActivity);
        acts.addView(makeChipBtn("Отмена", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()),
                new LinearLayout.LayoutParams(0, -2, 1f));
        View applyBtn = makeChipBtn("Применить", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> {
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
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, -2, 1f);
        alp.leftMargin = dp(6);
        acts.addView(applyBtn, alp);
        addMargin(box, acts, 0, 9, 0, 0);
    }

    private void openRestartConfirm() {
        LinearLayout box = openModalBox("ПЕРЕЗАПУСК СЕРВЕРА", 330);
        box.addView(makeText("Запустить плановый перезапуск (GMX) с отсчётом 10 секунд для всех игроков?", 10.5f, COL_MUTED, false));
        LinearLayout acts = new LinearLayout(mActivity);
        acts.addView(makeChipBtn("Отмена", COL_TEXT, COL_CARD, COL_BORDER, v -> closeModal()),
                new LinearLayout.LayoutParams(0, -2, 1f));
        View go = makeChipBtn("Запустить", COL_RED_TXT, COL_RED_DIM, COL_RED, v -> {
            closeModal();
            sendAct("restart");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.leftMargin = dp(6);
        acts.addView(go, lp);
        addMargin(box, acts, 0, 10, 0, 0);
    }

    private LinearLayout openModalBox(String title, int widthDp) {
        mModalLayer.removeAllViews();
        LinearLayout box = new LinearLayout(mActivity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.setBackground(roundRect(COL_GLASS_SOLID, 13, COL_BORDER_G, 1));
        box.setClickable(true);

        LinearLayout hdr = new LinearLayout(mActivity);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(makeText(title, 11f, COL_TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
        hdr.addView(makeIconBtn(R.drawable.gc_adm_ic_close, COL_MUTED, 22, v -> closeModal()));
        addMargin(box, hdr, 0, 0, 0, 7);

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
        try {
            JSONObject o = new JSONObject();
            o.put("act", act);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendSimpleOpen(String view, int target) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "open");
            o.put("view", view);
            o.put("target", target);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendSpecStep(int dir) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "spec_step");
            o.put("dir", dir);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendPidAct(String act) {
        sendTargetAct(act, curSpecPid());
    }

    private void sendTargetAct(String act, int pid) {
        if (pid < 0) return;
        try {
            JSONObject o = new JSONObject();
            o.put("act", act);
            o.put("pid", pid);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendRepRefresh(int filter) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "rep_refresh");
            o.put("filter", filter);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendRepIdAct(String act, int rid) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", act);
            o.put("id", rid);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendRepReply(int rid, String txt) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "rep_reply");
            o.put("id", rid);
            o.put("text", txt);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendOfflineUnpunish(String kind, String nick) {
        if (nick.isEmpty()) {
            showToast("Введите никнейм.", true);
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("act", "offline_unpunish");
            o.put("kind", kind);
            o.put("nick", nick);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendVehSpawn(int model) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "veh_spawn");
            o.put("model", model);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendVehOp(String op) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "veh_op");
            o.put("op", op);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendSetBonus(int mult) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "set_bonus");
            o.put("mult", mult);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendSetMoney(int pid, int amount) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "set_money");
            o.put("pid", pid);
            o.put("amount", amount);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendSetSkin(int pid, int skin) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "set_skin");
            o.put("pid", pid);
            o.put("skin", skin);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendTp(String x, String y, String z, int vw, int intr) {
        if (x.isEmpty() || y.isEmpty() || z.isEmpty()) {
            showToast("Заполните X / Y / Z.", true);
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("act", "tp_pos");
            o.put("x", x);
            o.put("y", y);
            o.put("z", z);
            o.put("vw", vw);
            o.put("int", intr);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendWorldTime(int hour) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "world_time");
            o.put("hour", hour);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendWorldWeather(int w) {
        try {
            JSONObject o = new JSONObject();
            o.put("act", "world_weather");
            o.put("weather", w);
            sendPayload(o);
        } catch (Throwable ignored) {}
    }

    private void sendPayload(JSONObject obj) {
        if (mCallbacks != null && obj != null) {
            mCallbacks.onAdminAction(obj);
        }
    }

    private void showToast(String msg, boolean isErr) {
        if (TextUtils.isEmpty(msg)) return;
        mToastView.setText(msg);
        mToastView.setBackground(roundRect(Color.parseColor("#F0091013"), 99, isErr ? COL_RED : COL_GREEN, 1));
        mToastView.setVisibility(View.VISIBLE);
        mHandler.removeCallbacks(mHideToastTask);
        mHandler.postDelayed(mHideToastTask, 2600);
    }

    // ==================== UI PRIMITIVES ====================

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
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(26), dp(26));
            clp.rightMargin = dp(8);
            parent.addView(crest, clp);
        }
        parent.addView(makeText(title, 13f, COL_TEXT, true));
    }

    private TextView makeSwTab(String label, View.OnClickListener l) {
        TextView tv = makeText(label, 10f, COL_MUTED, true);
        tv.setPadding(dp(9), dp(4), dp(9), dp(4));
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setOnClickListener(l);
        return tv;
    }

    private View makeDockBtn(int iconRes, String label, int txtColor, int bg, int stroke, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(7), dp(5), dp(8), dp(5));
        b.setBackground(roundRect(bg, 8, stroke, stroke == 0 ? 0 : 1));
        b.setClickable(true);
        b.setOnClickListener(l);
        b.addView(makeIcon(iconRes, txtColor, 13));
        addMargin(b, makeText(label, 9.5f, txtColor, true), 4, 0, 0, 0);
        return b;
    }

    private TextView makeChipBtn(String label, int txtColor, int bg, int stroke, View.OnClickListener l) {
        TextView tv = makeText(label, 9.5f, txtColor, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(8), dp(5), dp(8), dp(5));
        tv.setBackground(roundRect(bg, 8, stroke, stroke == 0 ? 0 : 1));
        tv.setClickable(true);
        tv.setOnClickListener(l);
        return tv;
    }

    private View makeIconBtn(int iconRes, int tint, int sizeDp, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(mActivity);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        f.setClickable(true);
        f.setOnClickListener(l);
        f.addView(makeIcon(iconRes, tint, Math.max(12, sizeDp - 12)),
                new FrameLayout.LayoutParams(dp(Math.max(12, sizeDp - 12)), dp(Math.max(12, sizeDp - 12)), Gravity.CENTER));
        return f;
    }

    private ImageView makeIcon(int resId, int tint, int sizeDp) {
        ImageView iv = new ImageView(mActivity);
        iv.setImageResource(resId);
        iv.setColorFilter(tint);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    private TextView makePill(String label, int txtColor, int bg, int stroke) {
        TextView tv = makeText(label, 9f, txtColor, true);
        tv.setPadding(dp(7), dp(2), dp(7), dp(2));
        tv.setBackground(roundRect(bg, 99, stroke, 1));
        return tv;
    }

    private View makeStatBox(String label, String val) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(9), dp(7), dp(9), dp(7));
        b.setBackground(roundRect(COL_CARD, 9, COL_BORDER, 1));
        b.addView(makeText(label.toUpperCase(Locale.ROOT), 8.2f, COL_MUTED, true));
        b.addView(makeText(val, 14f, COL_TEXT, true));
        return b;
    }

    private View makeSep() {
        View s = new View(mActivity);
        s.setBackgroundColor(Color.parseColor("#24FFFFFF"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(18));
        lp.setMargins(dp(2), 0, dp(2), 0);
        s.setLayoutParams(lp);
        return s;
    }

    private ProgressBar makeBar(int color) {
        ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(0);
        pb.getProgressDrawable().setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
        return pb;
    }

    private EditText makeInput(String hint) {
        EditText et = new EditText(mActivity);
        et.setHint(hint);
        et.setHintTextColor(COL_MUTED);
        et.setTextColor(COL_TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        et.setSingleLine(true);
        et.setTypeface(mFontMed);
        et.setPadding(dp(9), dp(5), dp(9), dp(5));
        et.setBackground(roundRect(Color.parseColor("#D1050A0C"), 8, COL_BORDER, 1));
        return et;
    }

    private void addKv(LinearLayout host, String k, String v) {
        LinearLayout r = new LinearLayout(mActivity);
        r.setPadding(0, dp(3), 0, dp(3));
        r.addView(makeText(k, 9.5f, COL_MUTED, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = makeText(v, 9.5f, COL_TEXT, true);
        val.setGravity(Gravity.END);
        r.addView(val);
        host.addView(r);
        View line = new View(mActivity);
        line.setBackgroundColor(Color.parseColor("#0FFFFFFF"));
        host.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    private void addDockItem(LinearLayout dock, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(4);
        dock.addView(v, lp);
    }

    private View addMargin(ViewGroup parent, View v, int l, int t, int r, int b) {
        ViewGroup.MarginLayoutParams lp = v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams
                ? (ViewGroup.MarginLayoutParams) v.getLayoutParams()
                : new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(l), dp(t), dp(r), dp(b));
        parent.addView(v, lp);
        return v;
    }

    private TextView makeText(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(mActivity);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? mFontBold : mFontMed);
        return tv;
    }

    private GradientDrawable roundRect(int fill, int radiusDp, int stroke, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0 && stroke != 0) gd.setStroke(dp(strokeDp), stroke);
        return gd;
    }

    private int curSpecPid() {
        return mSpecTarget.optInt("id", -1);
    }

    private String curSpecNick() {
        return mSpecTarget.optString("nick", "");
    }

    private boolean containsRepId(int id) {
        return findRepById(id) != null;
    }

    private JSONObject findRepById(int id) {
        for (int i = 0; i < mRepItems.length(); i++) {
            JSONObject it = mRepItems.optJSONObject(i);
            if (it != null && it.optInt("id", -2) == id) return it;
        }
        return null;
    }

    private int dp(int v) {
        return Math.round(v * mDensity);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static int parseIntSafe(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static String formatRub(long v) {
        DecimalFormatSymbols syms = new DecimalFormatSymbols(Locale.US);
        syms.setGroupingSeparator(' ');
        return new DecimalFormat("#,###", syms).format(v) + " ₽";
    }

    private static Typeface safeFont(Activity a, int resId, Typeface fallback) {
        try {
            Typeface tf = ResourcesCompat.getFont(a, resId);
            return tf != null ? tf : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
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
