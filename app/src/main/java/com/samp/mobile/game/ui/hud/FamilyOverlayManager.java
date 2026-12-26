package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.res.ResourcesCompat;

import com.samp.mobile.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native Green City RP Family overlay (Packet 251: server->client rpcId=243, client->server rpcId=244).
 * Zero hardcoded family names or custom rank slang: defaults are stock "Ранг 1".."Ранг 6",
 * and both family name & rank names support SA-MP/CRMP {RRGGBB} color codes.
 */
public class FamilyOverlayManager {
    private static final String TAG = "FamilyOverlay";
    private static final Pattern COLOR_TAG_PATTERN = Pattern.compile("\\{([0-9A-Fa-f]{6})\\}");
    private static final String[] QUICK_COLORS = {
        "1ED760", "38BDF8", "F5B336", "EF4444", "A78BFA", "F472B6", "FFFFFF"
    };
    private static final String[] PERM_KEYS = {
        "invite", "kick", "stock", "safe", "capt", "board", "cars"
    };
    private static final String[] PERM_LABELS = {
        "Инвайт", "Кик", "Склад", "Сейф", "Капт", "Доска", "Авто"
    };

    public interface Callbacks {
        void onFamilyAction(JSONObject payload);
        void onClose();
        void onVisibilityChanged(boolean visible);
    }

    private static class RankData {
        int id;
        String name;
        int salary;
        boolean[] perms = new boolean[PERM_KEYS.length];
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final float mDensity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Typeface mFontBold;
    private final Typeface mFontMed;

    private final FrameLayout mRoot;
    private final FrameLayout mMainView;
    private final FrameLayout mCreateView;
    private final FrameLayout mModalLayer;
    private final TextView mToastView;

    // Header refs
    private final TextView mHdrFamilyName;
    private final TextView mHdrPlayerNick;
    private final TextView mHdrPlayerRank;

    // Nav tiles
    private final LinearLayout[] mNavTiles = new LinearLayout[6];
    private final FrameLayout mContentHost;

    // Create screen refs
    private EditText mCreateNameInput;
    private TextView mCreatePreview;
    private TextView mCreateCostLabel;

    // State synced from server (rpcId 243)
    private boolean mVisible = false;
    private boolean mCreateMode = false;
    private String mFamilyName = "";
    private String mMyNick = "";
    private int mMyRank = 1;
    private int mLevel = 1;
    private int mXp = 0;
    private int mXpMax = 1000;
    private int mSlotsMax = 15;
    private int mOnlineCount = 0;
    private int mMembersTotal = 0;
    private long mSafeBalance = 0L;
    private long mSafeLimit = 15000000L;
    private long mWithdrawLimit = 0L;
    private long mWithdrawUsed = 0L;
    private int mTerrOwned = 0;
    private int mTerrTotal = 12;
    private long mCreateCost = 2000000L;
    private boolean mStockOpen = true;
    private String mStockLimitText = "";
    private String mWarRules = "Прайм 12:00–22:00 МСК · Щит 2.5ч · Без РК · MVP +25 000 ₽ · Выплата от 3 онлайн";
    private String mHouseText = "";
    private String mHouseMeta = "";

    private final RankData[] mRanks = new RankData[6];
    private JSONArray mBoardArr = new JSONArray();
    private JSONArray mMembersArr = new JSONArray();
    private JSONArray mSafeLogsArr = new JSONArray();
    private JSONArray mVehiclesArr = new JSONArray();
    private JSONArray mUpgradesArr = new JSONArray();
    private JSONObject mQuestsObj = new JSONObject();
    private JSONArray mStockArr = new JSONArray();
    private JSONArray mStockLogsArr = new JSONArray();
    private JSONArray mTerritoriesArr = new JSONArray();

    private int mActiveTab = 0;       // 0..5
    private int mManageSub = 0;       // 0=ranks, 1=salary, 2=upgrades, 3=garage
    private int mMemberFilter = 0;    // 0=all, 1=online, 2=rank
    private String mMemberQuery = "";

    private final Runnable mHideToastTask;

    public FamilyOverlayManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
        mDensity = activity.getResources().getDisplayMetrics().density;
        mFontBold = safeFont(activity, R.font.montserrat_black, Typeface.DEFAULT_BOLD);
        mFontMed = safeFont(activity, R.font.muller_medium, Typeface.DEFAULT);

        initDefaultRanks();

        mRoot = new FrameLayout(activity);
        mRoot.setBackgroundResource(R.drawable.gc_fam_bg);
        mRoot.setClickable(true);
        mRoot.setFocusable(true);
        mRoot.setVisibility(View.GONE);

        // Subtle centered GC watermark behind cards
        ImageView wm = new ImageView(activity);
        wm.setImageResource(R.drawable.gc_auth_logo);
        wm.setAlpha(0.08f);
        wm.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams wmLp = new FrameLayout.LayoutParams(dp(190), dp(190));
        wmLp.gravity = Gravity.CENTER;
        mRoot.addView(wm, wmLp);

        mMainView = new FrameLayout(activity);
        mRoot.addView(mMainView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout shell = new LinearLayout(activity);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setPadding(dp(14), dp(8), dp(14), dp(8));
        mMainView.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        // ---- HEADER ----
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(-1, dp(42));
        hLp.bottomMargin = dp(8);
        shell.addView(header, hLp);

        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.drawable.gc_auth_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        header.addView(logo, new LinearLayout.LayoutParams(dp(34), dp(34)));

        ImageView houseIco = new ImageView(activity);
        houseIco.setImageResource(R.drawable.gc_tab_v_house);
        houseIco.setColorFilter(Color.parseColor("#FF2BE47A"));
        LinearLayout.LayoutParams hiLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        hiLp.leftMargin = dp(8);
        header.addView(houseIco, hiLp);

        mHdrFamilyName = text("", 19, Color.WHITE, true);
        mHdrFamilyName.setSingleLine(true);
        mHdrFamilyName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams fnLp = new LinearLayout.LayoutParams(0, -2, 1f);
        fnLp.leftMargin = dp(6);
        fnLp.rightMargin = dp(8);
        header.addView(mHdrFamilyName, fnLp);

        TextView btnWar = text("Война за бизнес", 11, Color.parseColor("#FF4EF293"), true);
        btnWar.setBackgroundResource(R.drawable.gc_fam_btn_war);
        btnWar.setGravity(Gravity.CENTER);
        btnWar.setPadding(dp(14), dp(6), dp(14), dp(6));
        btnWar.setOnClickListener(v -> {
            sendAction(makeAction("tab").putOptSafe("tab", "war"));
            openWarModal();
        });
        header.addView(btnWar, new LinearLayout.LayoutParams(-2, dp(32)));

        TextView btnLeave = text("Покинуть семью", 11, Color.parseColor("#FFE98686"), true);
        btnLeave.setBackgroundResource(R.drawable.gc_fam_btn_leave);
        btnLeave.setGravity(Gravity.CENTER);
        btnLeave.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams lvLp = new LinearLayout.LayoutParams(-2, dp(32));
        lvLp.leftMargin = dp(8);
        btnLeave.setOnClickListener(v -> openLeaveModal());
        header.addView(btnLeave, lvLp);

        LinearLayout pBadge = new LinearLayout(activity);
        pBadge.setOrientation(LinearLayout.VERTICAL);
        pBadge.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(-2, -2);
        pbLp.leftMargin = dp(12);
        pbLp.rightMargin = dp(10);
        mHdrPlayerNick = text("", 10, Color.parseColor("#B8C8C4"), false);
        mHdrPlayerNick.setSingleLine(true);
        mHdrPlayerRank = text(defaultRankName(1), 11.5f, Color.WHITE, true);
        mHdrPlayerRank.setSingleLine(true);
        pBadge.addView(mHdrPlayerNick);
        pBadge.addView(mHdrPlayerRank);
        header.addView(pBadge, pbLp);

        header.addView(makeCloseBtn(this::hideAndNotify), new LinearLayout.LayoutParams(dp(34), dp(34)));

        // ---- BODY: LEFT 2x3 GRID + RIGHT CONTENT ----
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.HORIZONTAL);
        shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout navCol = new LinearLayout(activity);
        navCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ncLp = new LinearLayout.LayoutParams(dp(196), -1);
        ncLp.rightMargin = dp(12);
        body.addView(navCol, ncLp);

        String[] labels = {"Информация", "Состав", "В сейф Семьи", "Управление", "Задания", "Склад"};
        int[] icons = {
            R.drawable.gc_tab_v_info,
            R.drawable.gc_tab_v_family,
            R.drawable.gc_tab_v_bank,
            R.drawable.gc_tab_v_settings,
            R.drawable.gc_tab_v_rules,
            R.drawable.gc_tab_v_inventory
        };

        for (int r = 0; r < 3; r++) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, 0, 1f);
            if (r > 0) rLp.topMargin = dp(8);
            navCol.addView(row, rLp);
            for (int c = 0; c < 2; c++) {
                final int idx = r * 2 + c;
                LinearLayout tile = new LinearLayout(activity);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(4), dp(6), dp(4), dp(6));
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) tLp.leftMargin = dp(8);

                ImageView iv = new ImageView(activity);
                iv.setImageResource(icons[idx]);
                iv.setColorFilter(Color.parseColor("#FFF2F5F4"));
                tile.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));

                TextView tv = text(labels[idx], 9.8f, Color.parseColor("#FFF2F5F4"), true);
                tv.setGravity(Gravity.CENTER);
                tv.setMaxLines(2);
                LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(-1, -2);
                tvLp.topMargin = dp(5);
                tile.addView(tv, tvLp);

                tile.setOnClickListener(v -> selectTab(idx, true));
                mNavTiles[idx] = tile;
                row.addView(tile, tLp);
            }
        }

        mContentHost = new FrameLayout(activity);
        body.addView(mContentHost, new LinearLayout.LayoutParams(0, -1, 1f));

        // ---- CREATE FAMILY VIEW (shown when player has no family) ----
        mCreateView = buildCreateFamilyView();
        mCreateView.setVisibility(View.GONE);
        mRoot.addView(mCreateView, new FrameLayout.LayoutParams(-1, -1));

        // ---- MODAL LAYER ----
        mModalLayer = new FrameLayout(activity);
        mModalLayer.setBackgroundColor(Color.parseColor("#B5050A0D"));
        mModalLayer.setClickable(true);
        mModalLayer.setVisibility(View.GONE);
        mModalLayer.setOnClickListener(v -> closeModal());
        mRoot.addView(mModalLayer, new FrameLayout.LayoutParams(-1, -1));

        // ---- TOAST ----
        mToastView = text("", 11, Color.WHITE, true);
        mToastView.setBackground(roundRect(Color.parseColor("#EE0C1518"), Color.parseColor("#FF1ED760"), 1, 999));
        mToastView.setPadding(dp(16), dp(7), dp(16), dp(7));
        mToastView.setVisibility(View.GONE);
        FrameLayout.LayoutParams toastLp = new FrameLayout.LayoutParams(-2, -2);
        toastLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        toastLp.topMargin = dp(12);
        mRoot.addView(mToastView, toastLp);

        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));
        mHideToastTask = () -> mToastView.setVisibility(View.GONE);
        updateNavHighlights();
    }

    private void initDefaultRanks() {
        for (int i = 0; i < 6; i++) {
            RankData r = new RankData();
            r.id = i + 1;
            r.name = defaultRankName(i + 1);
            r.salary = (i == 0 ? 1000 : i == 1 ? 1500 : i == 2 ? 2500 : i == 3 ? 4000 : i == 4 ? 6000 : 8000);
            for (int p = 0; p < PERM_KEYS.length; p++) {
                r.perms[p] = (i == 5) || (i == 4) || (p == 6 && i >= 0);
            }
            mRanks[i] = r;
        }
    }

    private static String defaultRankName(int id) {
        return "Ранг " + id;
    }

    /** Public helper for Tablet/HUD to strip SA-MP {RRGGBB} tags cleanly. */
    public static String stripColorCodes(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        return COLOR_TAG_PATTERN.matcher(raw).replaceAll("");
    }

    /** Parses {RRGGBB} color codes into colored Android SpannableStringBuilder. */
    public static CharSequence parseColorCodes(String raw, int defaultColor) {
        if (raw == null || raw.isEmpty()) return "";
        Matcher m = COLOR_TAG_PATTERN.matcher(raw);
        if (!m.find()) return raw;
        m.reset();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int curColor = defaultColor;
        int lastEnd = 0;
        while (m.find()) {
            if (m.start() > lastEnd) {
                int s = sb.length();
                sb.append(raw, lastEnd, m.start());
                sb.setSpan(new ForegroundColorSpan(curColor), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            try {
                curColor = Color.parseColor("#FF" + m.group(1));
            } catch (Throwable ignored) {
                curColor = defaultColor;
            }
            lastEnd = m.end();
        }
        if (lastEnd < raw.length()) {
            int s = sb.length();
            sb.append(raw, lastEnd, raw.length());
            sb.setSpan(new ForegroundColorSpan(curColor), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    private FrameLayout buildCreateFamilyView() {
        FrameLayout wrap = new FrameLayout(mActivity);

        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.gc_fam_glass);
        card.setPadding(dp(20), dp(16), dp(20), dp(16));
        card.setClickable(true);

        LinearLayout top = new LinearLayout(mActivity);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ico = new ImageView(mActivity);
        ico.setImageResource(R.drawable.gc_auth_logo);
        top.addView(ico, new LinearLayout.LayoutParams(dp(34), dp(34)));
        TextView ttl = text("Создать семью", 17, Color.WHITE, true);
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlLp.leftMargin = dp(10);
        top.addView(ttl, tlLp);
        top.addView(makeCloseBtn(this::hideAndNotify), new LinearLayout.LayoutParams(dp(32), dp(32)));
        card.addView(top);

        TextView hint = text("Можно использовать цветовые коды {RRGGBB} для названия. Стоковые ранги: «Ранг 1» – «Ранг 6» (переименовываются в Управлении). Приглашение приходит всплывающим окном или по /family accept.", 10.2f, Color.parseColor("#B8C8C4"), false);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(-1, -2);
        hLp.topMargin = dp(8);
        card.addView(hint, hLp);

        mCreateNameInput = makeInput("Например: {1ED760}Green {FFFFFF}Squad", 48);
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(-1, dp(38));
        inLp.topMargin = dp(10);
        card.addView(mCreateNameInput, inLp);

        card.addView(buildColorChipRow(mCreateNameInput));

        mCreatePreview = text("Предпросмотр: —", 14, Color.WHITE, true);
        mCreatePreview.setBackground(roundRect(Color.parseColor("#66090F12"), Color.parseColor("#24FFFFFF"), 1, 10));
        mCreatePreview.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(-1, -2);
        prLp.topMargin = dp(8);
        card.addView(mCreatePreview, prLp);

        mCreateNameInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String v = s == null ? "" : s.toString().trim();
                mCreatePreview.setText(v.isEmpty() ? "Предпросмотр: —" : parseColorCodes(v, Color.WHITE));
            }
        });

        LinearLayout foot = new LinearLayout(mActivity);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(-1, -2);
        fLp.topMargin = dp(12);
        mCreateCostLabel = text("Стоимость: " + fmtMoney(mCreateCost), 11, Color.parseColor("#FCD34D"), true);
        foot.addView(mCreateCostLabel, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView btnCreate = text("Создать семью", 12, Color.parseColor("#FF062111"), true);
        btnCreate.setBackgroundResource(R.drawable.gc_fam_btn_invite);
        btnCreate.setGravity(Gravity.CENTER);
        btnCreate.setPadding(dp(20), dp(8), dp(20), dp(8));
        btnCreate.setOnClickListener(v -> {
            String rawName = mCreateNameInput.getText().toString().trim();
            String clean = stripColorCodes(rawName).trim();
            if (clean.length() < 3 || clean.length() > 24) {
                showToast("Название семьи: от 3 до 24 видимых символов", true);
                return;
            }
            sendAction(makeAction("create_family").putOptSafe("name", rawName));
        });
        foot.addView(btnCreate, new LinearLayout.LayoutParams(-2, dp(36)));
        card.addView(foot, fLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(dp(460), -2);
        cardLp.gravity = Gravity.CENTER;
        wrap.addView(card, cardLp);
        return wrap;
    }

    private LinearLayout buildColorChipRow(EditText target) {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(-1, -2);
        rLp.topMargin = dp(6);
        row.setLayoutParams(rLp);

        TextView lbl = text("Цвет:", 9.5f, Color.parseColor("#9DB0AC"), true);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.rightMargin = dp(6);
        row.addView(lbl, llp);

        for (String hex : QUICK_COLORS) {
            View dot = new View(mActivity);
            dot.setBackground(roundRect(Color.parseColor("#FF" + hex), Color.parseColor("#55FFFFFF"), 1, 999));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(22), dp(22));
            dlp.rightMargin = dp(6);
            dot.setOnClickListener(v -> {
                int pos = Math.max(0, target.getSelectionStart());
                target.getText().insert(pos, "{" + hex + "}");
            });
            row.addView(dot, dlp);
        }
        return row;
    }

    /** Called on UI thread when Packet 251 rpcId=243 arrives from server. */
    public void handleServerJson(String jsonStr) {
        if (TextUtils.isEmpty(jsonStr)) return;
        try {
            JSONObject obj = new JSONObject(jsonStr);
            String mode = obj.optString("mode", "update");

            if ("hide".equals(mode)) {
                hideInternal();
                return;
            }
            if ("toast".equals(mode) || "error".equals(mode)) {
                String msg = obj.optString("message", obj.optString("error", ""));
                boolean isErr = "error".equals(mode) || obj.optInt("type", 0) == 3;
                if (!TextUtils.isEmpty(msg)) showToast(msg, isErr);
                return;
            }

            if (obj.has("name")) mFamilyName = obj.optString("name", "");
            else if (obj.has("family")) mFamilyName = obj.optString("family", "");
            if (obj.has("myNick")) mMyNick = obj.optString("myNick", "");
            if (obj.has("myRank")) mMyRank = clamp(obj.optInt("myRank", 1), 1, 6);
            if (obj.has("level")) mLevel = Math.max(1, obj.optInt("level", 1));
            if (obj.has("xp")) mXp = Math.max(0, obj.optInt("xp", 0));
            if (obj.has("xpMax")) mXpMax = Math.max(1, obj.optInt("xpMax", 1000));
            if (obj.has("slotsMax")) mSlotsMax = Math.max(1, obj.optInt("slotsMax", 15));
            if (obj.has("onlineCount")) mOnlineCount = Math.max(0, obj.optInt("onlineCount", 0));
            if (obj.has("membersTotal")) mMembersTotal = Math.max(0, obj.optInt("membersTotal", 0));
            if (obj.has("safeBalance")) mSafeBalance = Math.max(0L, obj.optLong("safeBalance", 0L));
            if (obj.has("safeLimit")) mSafeLimit = Math.max(1L, obj.optLong("safeLimit", 15000000L));
            if (obj.has("withdrawLimit")) mWithdrawLimit = Math.max(0L, obj.optLong("withdrawLimit", 0L));
            if (obj.has("withdrawUsed")) mWithdrawUsed = Math.max(0L, obj.optLong("withdrawUsed", 0L));
            if (obj.has("terrOwned")) mTerrOwned = Math.max(0, obj.optInt("terrOwned", 0));
            if (obj.has("terrTotal")) mTerrTotal = Math.max(1, obj.optInt("terrTotal", 12));
            if (obj.has("createCost")) mCreateCost = Math.max(0L, obj.optLong("createCost", 2000000L));
            if (obj.has("stockOpen")) mStockOpen = obj.optBoolean("stockOpen", true);
            if (obj.has("stockLimitText")) mStockLimitText = obj.optString("stockLimitText", "");
            if (obj.has("warRules")) mWarRules = obj.optString("warRules", mWarRules);
            if (obj.has("house")) {
                JSONObject h = obj.optJSONObject("house");
                if (h != null) {
                    mHouseText = h.optString("title", "");
                    mHouseMeta = h.optString("meta", "");
                }
            }
            if (obj.has("ranks")) parseRanks(obj.optJSONArray("ranks"));
            if (obj.has("board")) mBoardArr = safeArr(obj.optJSONArray("board"));
            if (obj.has("members")) {
                mMembersArr = safeArr(obj.optJSONArray("members"));
                if (!obj.has("membersTotal")) mMembersTotal = mMembersArr.length();
                if (!obj.has("onlineCount")) {
                    int on = 0;
                    for (int i = 0; i < mMembersArr.length(); i++) {
                        JSONObject m = mMembersArr.optJSONObject(i);
                        if (m != null && m.optBoolean("online", false)) on++;
                    }
                    mOnlineCount = on;
                }
            }
            if (obj.has("safeLogs")) mSafeLogsArr = safeArr(obj.optJSONArray("safeLogs"));
            if (obj.has("vehicles")) mVehiclesArr = safeArr(obj.optJSONArray("vehicles"));
            if (obj.has("upgrades")) mUpgradesArr = safeArr(obj.optJSONArray("upgrades"));
            if (obj.has("quests")) {
                JSONObject q = obj.optJSONObject("quests");
                if (q != null) mQuestsObj = q;
            }
            if (obj.has("stock")) mStockArr = safeArr(obj.optJSONArray("stock"));
            if (obj.has("stockLogs")) mStockLogsArr = safeArr(obj.optJSONArray("stockLogs"));
            if (obj.has("territories")) mTerritoriesArr = safeArr(obj.optJSONArray("territories"));

            if (obj.has("toast")) {
                String t = obj.optString("toast", "");
                if (!t.isEmpty()) showToast(t, obj.optBoolean("toastErr", false));
            }

            if ("create".equals(mode)) {
                boolean wasHidden = !mVisible || !mCreateMode;
                mCreateMode = true;
                if (wasHidden && mCreateNameInput != null) {
                    mCreateNameInput.setText("");
                }
                mCreateCostLabel.setText("Стоимость: " + fmtMoney(mCreateCost));
                mMainView.setVisibility(View.GONE);
                mCreateView.setVisibility(View.VISIBLE);
                showInternal();
            } else {
                mCreateMode = false;
                mCreateView.setVisibility(View.GONE);
                mMainView.setVisibility(View.VISIBLE);
                updateHeader();
                if ("show".equals(mode)) {
                    showInternal();
                }
                String section = obj.optString("section", "").trim().toLowerCase(Locale.ROOT);
                if (!section.isEmpty()) {
                    if ("info".equals(section)) mActiveTab = 0;
                    else if ("members".equals(section)) mActiveTab = 1;
                    else if ("safe".equals(section)) mActiveTab = 2;
                    else if ("manage".equals(section)) mActiveTab = 3;
                    else if ("quests".equals(section) || "contracts".equals(section)) mActiveTab = 4;
                    else if ("stock".equals(section) || "sklad".equals(section)) mActiveTab = 5;
                } else if ("show".equals(mode)) {
                    mActiveTab = 0;
                }
                updateNavHighlights();
                if ("war".equals(section)) {
                    openWarModal();
                } else {
                    renderActiveTab();
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "handleServerJson failed", t);
        }
    }

    private void parseRanks(JSONArray arr) {
        if (arr == null) return;
        for (int i = 0; i < arr.length() && i < 6; i++) {
            JSONObject r = arr.optJSONObject(i);
            if (r == null) continue;
            int id = clamp(r.optInt("id", i + 1), 1, 6);
            RankData dst = mRanks[id - 1];
            String n = r.optString("name", "").trim();
            dst.name = n.isEmpty() ? defaultRankName(id) : n;
            if (r.has("salary")) dst.salary = Math.max(0, r.optInt("salary", dst.salary));
            JSONObject p = r.optJSONObject("perms");
            if (p != null) {
                for (int k = 0; k < PERM_KEYS.length; k++) {
                    if (p.has(PERM_KEYS[k])) dst.perms[k] = p.optBoolean(PERM_KEYS[k], dst.perms[k]);
                }
            }
        }
    }

    private void showInternal() {
        boolean wasVisible = mVisible;
        mVisible = true;
        mRoot.setVisibility(View.VISIBLE);
        mRoot.bringToFront();
        if (!wasVisible && mCallbacks != null) mCallbacks.onVisibilityChanged(true);
    }

    private void hideInternal() {
        closeModal();
        boolean wasVisible = mVisible;
        mVisible = false;
        mRoot.setVisibility(View.GONE);
        if (wasVisible && mCallbacks != null) mCallbacks.onVisibilityChanged(false);
    }

    private void hideAndNotify() {
        hideInternal();
        if (mCallbacks != null) mCallbacks.onClose();
    }

    public boolean isVisible() {
        return mVisible;
    }

    public boolean handleBack() {
        if (!mVisible) return false;
        if (mModalLayer.getVisibility() == View.VISIBLE) {
            closeModal();
            return true;
        }
        hideAndNotify();
        return true;
    }

    public void destroy() {
        mHandler.removeCallbacks(mHideToastTask);
    }

    private void updateHeader() {
        String fname = mFamilyName.isEmpty() ? "Семья" : mFamilyName;
        mHdrFamilyName.setText(parseColorCodes(fname, Color.WHITE));
        mHdrPlayerNick.setText(mMyNick);
        mHdrPlayerRank.setText(parseColorCodes(getRankName(mMyRank), Color.WHITE));
    }

    private String getRankName(int id) {
        if (id >= 1 && id <= 6 && mRanks[id - 1] != null && !TextUtils.isEmpty(mRanks[id - 1].name)) {
            return mRanks[id - 1].name;
        }
        return defaultRankName(id);
    }

    private void selectTab(int idx, boolean notifyServer) {
        mActiveTab = idx;
        updateNavHighlights();
        renderActiveTab();
        if (notifyServer) {
            String[] names = {"info", "members", "safe", "manage", "quests", "stock"};
            sendAction(makeAction("tab").putOptSafe("tab", names[idx]));
        }
    }

    private void updateNavHighlights() {
        for (int i = 0; i < mNavTiles.length; i++) {
            if (mNavTiles[i] != null) {
                mNavTiles[i].setBackgroundResource(i == mActiveTab ? R.drawable.gc_fam_tile_active : R.drawable.gc_fam_tile_idle);
            }
        }
    }

    private void renderActiveTab() {
        if (mCreateMode) return;
        mContentHost.removeAllViews();
        switch (mActiveTab) {
            case 0: mContentHost.addView(buildInfoTab(), new FrameLayout.LayoutParams(-1, -1)); break;
            case 1: mContentHost.addView(buildMembersTab(), new FrameLayout.LayoutParams(-1, -1)); break;
            case 2: mContentHost.addView(buildSafeTab(), new FrameLayout.LayoutParams(-1, -1)); break;
            case 3: mContentHost.addView(buildManageTab(), new FrameLayout.LayoutParams(-1, -1)); break;
            case 4: mContentHost.addView(buildQuestsTab(), new FrameLayout.LayoutParams(-1, -1)); break;
            case 5: mContentHost.addView(buildStockTab(), new FrameLayout.LayoutParams(-1, -1)); break;
        }
    }

    /* ==================== TAB 1: INFO ==================== */
    private View buildInfoTab() {
        LinearLayout root = col();
        LinearLayout top = row();
        top.addView(text("Доска объявлений", 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(miniStat("Уровень", mLevel + " lvl", true));
        top.addView(spaceX(5));
        top.addView(miniStat("Онлайн", mOnlineCount + " / " + mSlotsMax, false));
        top.addView(spaceX(5));
        top.addView(miniStat("Сейф", fmtMoney(mSafeBalance), true));
        top.addView(spaceX(5));
        top.addView(miniStat("Терр.", mTerrOwned + " / " + mTerrTotal, false));
        root.addView(top);

        ScrollView sv = new ScrollView(mActivity);
        sv.setScrollbarFadingEnabled(true);
        LinearLayout list = col();
        list.setPadding(0, dp(6), 0, dp(10));
        if (mBoardArr.length() == 0) {
            TextView empty = text("На доске пока нет объявлений.", 11.5f, Color.parseColor("#9EB0AC"), false);
            empty.setBackgroundResource(R.drawable.gc_fam_glass);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            list.addView(empty);
        } else {
            for (int i = 0; i < mBoardArr.length(); i++) {
                JSONObject b = mBoardArr.optJSONObject(i);
                if (b == null) continue;
                LinearLayout card = col();
                card.setBackgroundResource(R.drawable.gc_fam_card_board);
                card.setPadding(dp(16), dp(9), dp(14), dp(9));
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) cLp.topMargin = dp(7);
                card.setLayoutParams(cLp);

                LinearLayout head = row();
                TextView author = text("", 11.5f, Color.parseColor("#FF2EE87B"), true);
                author.setText(parseColorCodes(b.optString("author", ""), Color.parseColor("#FF2EE87B")));
                head.addView(author, new LinearLayout.LayoutParams(0, -2, 1f));
                head.addView(text(b.optString("time", ""), 9.5f, Color.parseColor("#AAB9B5"), false));
                card.addView(head);

                TextView msg = text("", 11, Color.parseColor("#F0F5F3"), false);
                msg.setText(parseColorCodes("• " + b.optString("text", "") + " •", Color.parseColor("#F0F5F3")));
                LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(-1, -2);
                mLp.topMargin = dp(3);
                card.addView(msg, mLp);
                list.addView(card);
            }
        }
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout footer = row();
        footer.setPadding(0, dp(4), 0, 0);
        TextView btnMsg = text("Написать сообщение", 11.5f, Color.WHITE, true);
        btnMsg.setBackground(roundRect(Color.parseColor("#A81C2426"), Color.parseColor("#33FFFFFF"), 1, 999));
        btnMsg.setGravity(Gravity.CENTER);
        btnMsg.setOnClickListener(v -> openPostModal());
        footer.addView(btnMsg, new LinearLayout.LayoutParams(0, dp(38), 0.95f));

        footer.addView(spaceX(10));

        TextView btnInv = text("+  Пригласить в Семью", 11.5f, Color.parseColor("#FF072213"), true);
        btnInv.setBackgroundResource(R.drawable.gc_fam_btn_invite);
        btnInv.setGravity(Gravity.CENTER);
        btnInv.setOnClickListener(v -> openInviteModal());
        footer.addView(btnInv, new LinearLayout.LayoutParams(0, dp(38), 1.05f));
        root.addView(footer);
        return root;
    }

    /* ==================== TAB 2: MEMBERS ==================== */
    private View buildMembersTab() {
        LinearLayout root = col();
        LinearLayout top = row();
        top.addView(text("Состав семьи", 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(miniStat("Всего", mMembersTotal + " / " + mSlotsMax, false));
        root.addView(top);

        LinearLayout tools = row();
        LinearLayout.LayoutParams tlLp = new LinearLayout.LayoutParams(-1, -2);
        tlLp.topMargin = dp(6);
        tlLp.bottomMargin = dp(6);
        tools.setLayoutParams(tlLp);

        EditText search = makeInput("Поиск по нику...", 32);
        search.setText(mMemberQuery);
        tools.addView(search, new LinearLayout.LayoutParams(0, dp(32), 1f));
        tools.addView(spaceX(6));
        String[] flts = {"Все", "В сети", "По рангу"};
        for (int i = 0; i < 3; i++) {
            final int fIdx = i;
            TextView chip = makeChip(flts[i], mMemberFilter == i);
            chip.setOnClickListener(v -> { mMemberFilter = fIdx; renderActiveTab(); });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(30));
            if (i > 0) clp.leftMargin = dp(5);
            tools.addView(chip, clp);
        }
        root.addView(tools);

        ScrollView sv = new ScrollView(mActivity);
        LinearLayout list = col();
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        Runnable fill = () -> {
            list.removeAllViews();
            String q = mMemberQuery.trim().toLowerCase(Locale.ROOT);
            List<JSONObject> items = new ArrayList<>();
            for (int i = 0; i < mMembersArr.length(); i++) {
                JSONObject m = mMembersArr.optJSONObject(i);
                if (m == null) continue;
                if (!q.isEmpty() && !m.optString("nick", "").toLowerCase(Locale.ROOT).contains(q)) continue;
                if (mMemberFilter == 1 && !m.optBoolean("online", false)) continue;
                items.add(m);
            }
            if (mMemberFilter == 2) {
                items.sort((a, b) -> Integer.compare(b.optInt("rank", 1), a.optInt("rank", 1)));
            }
            if (items.isEmpty()) {
                TextView empty = text("Нет участников по фильтру.", 11, Color.parseColor("#9EB0AC"), false);
                empty.setPadding(dp(12), dp(12), dp(12), dp(12));
                empty.setBackgroundResource(R.drawable.gc_fam_glass);
                list.addView(empty);
                return;
            }
            for (int i = 0; i < items.size(); i++) {
                JSONObject m = items.get(i);
                LinearLayout r = row();
                r.setBackgroundResource(R.drawable.gc_fam_glass);
                r.setPadding(dp(12), dp(8), dp(12), dp(8));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) rlp.topMargin = dp(5);
                r.setLayoutParams(rlp);

                View dot = new View(mActivity);
                dot.setBackground(roundRect(Color.parseColor(m.optBoolean("online", false) ? "#FF1ED760" : "#669AA5A5"), 0, 0, 999));
                r.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));

                LinearLayout info = col();
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
                ilp.leftMargin = dp(8);
                info.addView(text(m.optString("nick", ""), 11.5f, Color.WHITE, true));
                info.addView(text(m.optString("lastSeen", m.optBoolean("online", false) ? "Онлайн" : "Офлайн"), 9.2f, Color.parseColor("#9EB0AC"), false));
                r.addView(info, ilp);

                int rk = clamp(m.optInt("rank", 1), 1, 6);
                TextView rkBadge = text("", 9.5f, Color.parseColor("#FF79F4B0"), true);
                rkBadge.setText(parseColorCodes(rk + " · " + getRankName(rk), Color.parseColor("#FF79F4B0")));
                rkBadge.setBackground(roundRect(Color.parseColor("#241ED760"), Color.parseColor("#5C1ED760"), 1, 999));
                rkBadge.setPadding(dp(8), dp(3), dp(8), dp(3));
                r.addView(rkBadge);

                TextView w = text(m.optInt("warns", 0) + "/3", 9.5f,
                        m.optInt("warns", 0) > 0 ? Color.parseColor("#FFFCA5A5") : Color.parseColor("#CBD5E1"), true);
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-2, -2);
                wlp.leftMargin = dp(8);
                r.addView(w, wlp);

                r.setOnClickListener(v -> openMemberModal(m));
                list.addView(r);
            }
        };
        fill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                mMemberQuery = s == null ? "" : s.toString();
                fill.run();
            }
        });
        return root;
    }

    /* ==================== TAB 3: SAFE ==================== */
    private View buildSafeTab() {
        LinearLayout root = col();
        root.addView(text("В сейф Семьи", 15, Color.WHITE, true));

        LinearLayout hero = col();
        hero.setBackgroundResource(R.drawable.gc_fam_glass);
        hero.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(6);
        hero.setLayoutParams(hlp);
        LinearLayout ht = row();
        ht.addView(text(fmtMoney(mSafeBalance), 20, Color.parseColor("#FF4EF293"), true), new LinearLayout.LayoutParams(0, -2, 1f));
        ht.addView(text("из " + fmtMoney(mSafeLimit), 10, Color.parseColor("#9EB0AC"), false));
        hero.addView(ht);
        ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress((int) Math.min(100L, (mSafeBalance * 100L) / Math.max(1L, mSafeLimit)));
        pb.setProgressDrawable(mActivity.getDrawable(R.drawable.hud_progress_carhp));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(5));
        plp.topMargin = dp(6);
        hero.addView(pb, plp);
        root.addView(hero);

        LinearLayout cols = row();
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(7);
        cols.setLayoutParams(clp);

        // Deposit
        LinearLayout dep = col();
        dep.setBackgroundResource(R.drawable.gc_fam_glass);
        dep.setPadding(dp(10), dp(8), dp(10), dp(8));
        dep.addView(text("Пополнить", 11, Color.WHITE, true));
        LinearLayout qRow = row();
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
        qlp.topMargin = dp(5);
        int[] amts = {10000, 50000, 100000};
        for (int a : amts) {
            TextView b = makeBtn("+" + (a / 1000) + "k", true, false);
            b.setOnClickListener(v -> sendAction(makeAction("safe_deposit").putIntSafe("amount", a)));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(26), 1f);
            blp.rightMargin = dp(4);
            qRow.addView(b, blp);
        }
        dep.addView(qRow, qlp);
        LinearLayout dInpRow = row();
        LinearLayout.LayoutParams dilp = new LinearLayout.LayoutParams(-1, -2);
        dilp.topMargin = dp(5);
        EditText dInp = makeNumInput("Сумма ₽");
        dInpRow.addView(dInp, new LinearLayout.LayoutParams(0, dp(30), 1f));
        TextView dBtn = makeBtn("Внести", true, false);
        dBtn.setOnClickListener(v -> {
            int val = parsePositiveInt(dInp.getText().toString());
            if (val <= 0) { showToast("Введите корректную сумму", true); return; }
            sendAction(makeAction("safe_deposit").putIntSafe("amount", val));
            dInp.setText("");
        });
        LinearLayout.LayoutParams dblp = new LinearLayout.LayoutParams(-2, dp(30));
        dblp.leftMargin = dp(5);
        dInpRow.addView(dBtn, dblp);
        dep.addView(dInpRow, dilp);
        cols.addView(dep, new LinearLayout.LayoutParams(0, -1, 1f));

        cols.addView(spaceX(7));

        // Withdraw
        LinearLayout wd = col();
        wd.setBackgroundResource(R.drawable.gc_fam_glass);
        wd.setPadding(dp(10), dp(8), dp(10), dp(8));
        wd.addView(text("Снять", 11, Color.WHITE, true));
        wd.addView(text("Лимит: " + fmtMoney(mWithdrawLimit) + " · Исп.: " + fmtMoney(mWithdrawUsed), 9.2f, Color.parseColor("#9EB0AC"), false));
        LinearLayout wInpRow = row();
        LinearLayout.LayoutParams wilp = new LinearLayout.LayoutParams(-1, -2);
        wilp.topMargin = dp(10);
        EditText wInp = makeNumInput("Сумма снятия ₽");
        wInpRow.addView(wInp, new LinearLayout.LayoutParams(0, dp(30), 1f));
        TextView wBtn = makeBtn("Снять", false, true);
        wBtn.setOnClickListener(v -> {
            int val = parsePositiveInt(wInp.getText().toString());
            if (val <= 0) { showToast("Введите корректную сумму", true); return; }
            sendAction(makeAction("safe_withdraw").putIntSafe("amount", val));
            wInp.setText("");
        });
        LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(-2, dp(30));
        wblp.leftMargin = dp(5);
        wInpRow.addView(wBtn, wblp);
        wd.addView(wInpRow, wilp);
        cols.addView(wd, new LinearLayout.LayoutParams(0, -1, 1f));
        root.addView(cols);

        TextView logLbl = sectionLabel("Лог операций");
        root.addView(logLbl);
        ScrollView sv = new ScrollView(mActivity);
        LinearLayout logList = col();
        for (int i = 0; i < mSafeLogsArr.length(); i++) {
            JSONObject l = mSafeLogsArr.optJSONObject(i);
            if (l == null) continue;
            long amt = l.optLong("amount", 0);
            LinearLayout lr = row();
            lr.setBackgroundResource(R.drawable.gc_fam_glass);
            lr.setPadding(dp(10), dp(6), dp(10), dp(6));
            LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lrp.topMargin = dp(4);
            lr.setLayoutParams(lrp);
            LinearLayout left = col();
            left.addView(text(l.optString("who", "") + " · " + l.optString("time", ""), 10, Color.WHITE, true));
            left.addView(text(l.optString("reason", ""), 9, Color.parseColor("#9EB0AC"), false));
            lr.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
            lr.addView(text((amt >= 0 ? "+" : "-") + fmtMoney(Math.abs(amt)), 10.5f,
                    Color.parseColor(amt >= 0 ? "#FF3EF087" : "#FFF87171"), true));
            logList.addView(lr);
        }
        sv.addView(logList);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    /* ==================== TAB 4: MANAGE ==================== */
    private View buildManageTab() {
        LinearLayout root = col();
        root.addView(text("Управление", 15, Color.WHITE, true));

        LinearLayout sub = row();
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = dp(6);
        slp.bottomMargin = dp(6);
        sub.setLayoutParams(slp);
        String[] sNames = {"Ранги и права", "Зарплаты", "Улучшения", "Автопарк и дом"};
        for (int i = 0; i < sNames.length; i++) {
            final int sIdx = i;
            TextView c = makeChip(sNames[i], mManageSub == i);
            c.setOnClickListener(v -> { mManageSub = sIdx; renderActiveTab(); });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(29));
            if (i > 0) clp.leftMargin = dp(5);
            sub.addView(c, clp);
        }
        root.addView(sub);

        ScrollView sv = new ScrollView(mActivity);
        LinearLayout body = col();
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        if (mManageSub == 0) {
            body.addView(text("Поддерживаются цветовые коды {RRGGBB} (напр. {1ED760}Зам). Стоковые названия: Ранг 1–6.", 9.5f, Color.parseColor("#9EB0AC"), false));
            for (int i = 0; i < 6; i++) {
                final RankData rk = mRanks[i];
                LinearLayout card = col();
                card.setBackgroundResource(R.drawable.gc_fam_glass);
                card.setPadding(dp(10), dp(7), dp(10), dp(7));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.topMargin = dp(5);
                card.setLayoutParams(clp);

                LinearLayout head = row();
                head.addView(text(rk.id + ".", 11, Color.parseColor("#FF4EF293"), true));
                EditText nameInp = makeInput("Ранг " + rk.id, 60);
                nameInp.setText(rk.name);
                LinearLayout.LayoutParams nilp = new LinearLayout.LayoutParams(0, dp(29), 1f);
                nilp.leftMargin = dp(6);
                head.addView(nameInp, nilp);

                TextView btnSave = makeBtn("Сохранить", true, false);
                btnSave.setOnClickListener(v -> {
                    String nv = nameInp.getText().toString().trim();
                    if (nv.isEmpty()) nv = defaultRankName(rk.id);
                    rk.name = nv;
                    JSONObject permsObj = new JSONObject();
                    try {
                        for (int k = 0; k < PERM_KEYS.length; k++) permsObj.put(PERM_KEYS[k], rk.perms[k]);
                    } catch (Throwable ignored) {}
                    sendAction(makeAction("rank_update")
                            .putIntSafe("rank", rk.id)
                            .putOptSafe("name", nv)
                            .putObjSafe("perms", permsObj));
                    updateHeader();
                });
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, dp(29));
                blp.leftMargin = dp(6);
                head.addView(btnSave, blp);
                card.addView(head);
                TextView rkPreview = text("", 9.6f, Color.WHITE, true);
                rkPreview.setText(parseColorCodes("Вид: " + rk.name, Color.WHITE));
                LinearLayout.LayoutParams rvp = new LinearLayout.LayoutParams(-1, -2);
                rvp.topMargin = dp(3);
                card.addView(rkPreview, rvp);
                nameInp.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override public void afterTextChanged(Editable s) {
                        String cur = s == null ? "" : s.toString().trim();
                        rkPreview.setText(parseColorCodes("Вид: " + (cur.isEmpty() ? defaultRankName(rk.id) : cur), Color.WHITE));
                    }
                });
                card.addView(buildColorChipRow(nameInp));

                LinearLayout pRow = row();
                LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(-1, -2);
                prlp.topMargin = dp(5);
                for (int k = 0; k < PERM_KEYS.length; k++) {
                    final int pIdx = k;
                    TextView pt = makeChip(PERM_LABELS[k], rk.perms[k]);
                    pt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.0f);
                    pt.setSingleLine(true);
                    pt.setEllipsize(TextUtils.TruncateAt.END);
                    pt.setPadding(dp(3), dp(2), dp(3), dp(2));
                    pt.setOnClickListener(v -> {
                        rk.perms[pIdx] = !rk.perms[pIdx];
                        styleChip(pt, rk.perms[pIdx]);
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(24), 1f);
                    if (k > 0) plp.leftMargin = dp(3);
                    pRow.addView(pt, plp);
                }
                card.addView(pRow, prlp);
                body.addView(card);
            }
        } else if (mManageSub == 1) {
            for (int i = 0; i < 6; i++) {
                final RankData rk = mRanks[i];
                LinearLayout sr = row();
                sr.setBackgroundResource(R.drawable.gc_fam_glass);
                sr.setPadding(dp(10), dp(7), dp(10), dp(7));
                LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) srlp.topMargin = dp(5);
                sr.setLayoutParams(srlp);

                TextView nm = text("", 10.5f, Color.WHITE, true);
                nm.setText(parseColorCodes(rk.id + " · " + rk.name, Color.WHITE));
                sr.addView(nm, new LinearLayout.LayoutParams(dp(116), -2));

                SeekBar sb = new SeekBar(mActivity);
                sb.setMax(40); // 0..20000 step 500
                sb.setProgress(Math.min(40, rk.salary / 500));
                sr.addView(sb, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView val = text(fmtMoney(rk.salary), 10.5f, Color.parseColor("#FF4EF293"), true);
                val.setGravity(Gravity.END);
                sr.addView(val, new LinearLayout.LayoutParams(dp(72), -2));

                sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                        rk.salary = p * 500;
                        val.setText(fmtMoney(rk.salary));
                    }
                    @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                    @Override public void onStopTrackingTouch(SeekBar seekBar) {
                        sendAction(makeAction("salary_update")
                                .putIntSafe("rank", rk.id)
                                .putIntSafe("salary", rk.salary));
                    }
                });
                body.addView(sr);
            }
        } else if (mManageSub == 2) {
            LinearLayout xpBox = col();
            xpBox.setBackgroundResource(R.drawable.gc_fam_glass);
            xpBox.setPadding(dp(12), dp(8), dp(12), dp(8));
            xpBox.addView(text("Уровень " + mLevel + " lvl · XP " + mXp + " / " + mXpMax, 11.5f, Color.WHITE, true));
            ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress((int) Math.min(100, (mXp * 100L) / Math.max(1, mXpMax)));
            pb.setProgressDrawable(mActivity.getDrawable(R.drawable.hud_progress_carhp));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(5));
            plp.topMargin = dp(5);
            xpBox.addView(pb, plp);
            body.addView(xpBox);

            for (int i = 0; i < mUpgradesArr.length(); i++) {
                JSONObject u = mUpgradesArr.optJSONObject(i);
                if (u == null) continue;
                int lvl = u.optInt("lvl", i + 1);
                boolean done = lvl <= mLevel;
                boolean next = lvl == mLevel + 1;
                LinearLayout uc = row();
                uc.setBackgroundResource(R.drawable.gc_fam_glass);
                uc.setPadding(dp(12), dp(8), dp(12), dp(8));
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-1, -2);
                ulp.topMargin = dp(5);
                uc.setLayoutParams(ulp);
                LinearLayout left = col();
                left.addView(text(lvl + " lvl" + (done ? " ✓" : ""), 11.5f, Color.WHITE, true));
                left.addView(text(u.optString("desc", ""), 9.5f, Color.parseColor("#B8C8C4"), false));
                uc.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
                if (next) {
                    TextView b = makeBtn("Улучшить", true, false);
                    b.setOnClickListener(v -> sendAction(makeAction("upgrade")));
                    uc.addView(b, new LinearLayout.LayoutParams(-2, dp(30)));
                } else {
                    uc.addView(text(done ? "Открыто" : fmtMoney(u.optLong("price", 0)), 9.5f,
                            Color.parseColor(done ? "#FF4EF293" : "#FFFCD34D"), true));
                }
                body.addView(uc);
            }
            LinearLayout lock = col();
            lock.setBackgroundResource(R.drawable.gc_fam_glass);
            lock.setAlpha(0.68f);
            lock.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams lkp = new LinearLayout.LayoutParams(-1, -2);
            lkp.topMargin = dp(5);
            lock.addView(text("Дополнительные слоты — скоро в донате", 10.5f, Color.parseColor("#CBD5E1"), true));
            body.addView(lock, lkp);
        } else {
            if (!mHouseText.isEmpty()) {
                LinearLayout hb = col();
                hb.setBackgroundResource(R.drawable.gc_fam_glass);
                hb.setPadding(dp(12), dp(9), dp(12), dp(9));
                hb.addView(text(mHouseText, 12, Color.WHITE, true));
                hb.addView(text(mHouseMeta, 9.5f, Color.parseColor("#9EB0AC"), false));
                body.addView(hb);
            }
            for (int i = 0; i < mVehiclesArr.length(); i++) {
                JSONObject v = mVehiclesArr.optJSONObject(i);
                if (v == null) continue;
                LinearLayout vc = row();
                vc.setBackgroundResource(R.drawable.gc_fam_glass);
                vc.setPadding(dp(12), dp(8), dp(12), dp(8));
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
                vlp.topMargin = dp(5);
                vc.setLayoutParams(vlp);
                LinearLayout left = col();
                left.addView(text(v.optString("name", "Авто"), 11.5f, Color.WHITE, true));
                left.addView(text(v.optString("status", "На парковке") + " · от ранга " + v.optInt("minRank", 1),
                        9.2f, Color.parseColor("#9EB0AC"), false));
                vc.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
                final int vid = v.optInt("id", i + 1);
                TextView rb = makeBtn("Респавн", false, false);
                rb.setOnClickListener(x -> sendAction(makeAction("veh_respawn").putIntSafe("vehId", vid)));
                vc.addView(rb, new LinearLayout.LayoutParams(-2, dp(28)));
                body.addView(vc);
            }
        }
        return root;
    }

    /* ==================== TAB 5: QUESTS ==================== */
    private View buildQuestsTab() {
        LinearLayout root = col();
        LinearLayout top = row();
        top.addView(text("Задания и контракты", 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(miniStat("XP семьи", mXp + " XP", true));
        root.addView(top);

        ScrollView sv = new ScrollView(mActivity);
        LinearLayout list = col();
        addQuestGroup(list, "Личные ежедневные", mQuestsObj.optJSONArray("daily"));
        addQuestGroup(list, "Общие еженедельные", mQuestsObj.optJSONArray("weekly"));

        JSONArray contracts = mQuestsObj.optJSONArray("contracts");
        if (contracts != null && contracts.length() > 0) {
            list.addView(sectionLabel("Семейные контракты"));
            for (int i = 0; i < contracts.length(); i++) {
                JSONObject c = contracts.optJSONObject(i);
                if (c == null) continue;
                LinearLayout card = row();
                card.setBackgroundResource(R.drawable.gc_fam_glass);
                card.setPadding(dp(12), dp(8), dp(12), dp(8));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
                clp.topMargin = dp(5);
                card.setLayoutParams(clp);
                LinearLayout left = col();
                left.addView(text(c.optString("name", ""), 11.5f, Color.WHITE, true));
                left.addView(text(c.optString("desc", "70% игроку · 30% в сейф + 40 XP"), 9.2f, Color.parseColor("#7CEBB0"), false));
                card.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
                final String cid = c.optString("id", "");
                TextView b = makeBtn("GPS", true, false);
                b.setOnClickListener(v -> sendAction(makeAction("contract_gps").putOptSafe("id", cid)));
                card.addView(b, new LinearLayout.LayoutParams(-2, dp(28)));
                list.addView(card);
            }
        }
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    private void addQuestGroup(LinearLayout host, String title, JSONArray arr) {
        if (arr == null || arr.length() == 0) return;
        host.addView(sectionLabel(title));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject q = arr.optJSONObject(i);
            if (q == null) continue;
            int prog = q.optInt("prog", 0);
            int max = Math.max(1, q.optInt("max", 1));
            boolean done = prog >= max;
            boolean claimed = q.optBoolean("claimed", false);
            LinearLayout card = row();
            card.setBackgroundResource(R.drawable.gc_fam_glass);
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = dp(5);
            card.setLayoutParams(clp);
            LinearLayout left = col();
            left.addView(text(q.optString("title", ""), 11.2f, Color.WHITE, true));
            ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(Math.min(100, (prog * 100) / max));
            pb.setProgressDrawable(mActivity.getDrawable(R.drawable.hud_progress_carhp));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(4));
            plp.topMargin = dp(4);
            left.addView(pb, plp);
            left.addView(text(prog + " / " + max + " · +" + fmtMoney(q.optLong("cash", 0)) + " · +" + q.optInt("xp", 0) + " XP",
                    9, Color.parseColor("#9EB0AC"), false));
            card.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
            final String qid = q.optString("id", "");
            TextView b = makeBtn(claimed ? "Получено" : (done ? "Забрать" : "В процессе"), done && !claimed, false);
            b.setEnabled(done && !claimed);
            b.setAlpha(done && !claimed ? 1f : 0.45f);
            b.setOnClickListener(v -> sendAction(makeAction("quest_claim").putOptSafe("id", qid)));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, dp(28));
            blp.leftMargin = dp(8);
            card.addView(b, blp);
            host.addView(card);
        }
    }

    /* ==================== TAB 6: STOCK ==================== */
    private View buildStockTab() {
        LinearLayout root = col();
        LinearLayout top = row();
        top.addView(text("Склад семьи", 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        if (!mStockLimitText.isEmpty()) {
            top.addView(miniStat("Лимит", mStockLimitText, false));
            top.addView(spaceX(6));
        }
        SwitchCompat sw = new SwitchCompat(mActivity);
        sw.setChecked(mStockOpen);
        sw.setText(mStockOpen ? "Открыт " : "Закрыт ");
        sw.setTextColor(Color.parseColor(mStockOpen ? "#FF4EF293" : "#FFFCA5A5"));
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        sw.setOnCheckedChangeListener((btn, checked) -> {
            mStockOpen = checked;
            sw.setText(checked ? "Открыт " : "Закрыт ");
            sw.setTextColor(Color.parseColor(checked ? "#FF4EF293" : "#FFFCA5A5"));
            sendAction(makeAction("stock_toggle").putBoolSafe("open", checked));
        });
        top.addView(sw);
        root.addView(top);

        ScrollView sv = new ScrollView(mActivity);
        LinearLayout list = col();
        for (int i = 0; i < mStockArr.length(); i++) {
            JSONObject s = mStockArr.optJSONObject(i);
            if (s == null) continue;
            int val = s.optInt("val", 0);
            int max = Math.max(1, s.optInt("max", 1));
            String key = s.optString("key", "");
            String nm = s.optString("name", key);
            LinearLayout card = col();
            card.setBackgroundResource(R.drawable.gc_fam_glass);
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) clp.topMargin = dp(5);
            card.setLayoutParams(clp);
            LinearLayout ht = row();
            ht.addView(text(nm, 11.2f, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
            ht.addView(text(val + " / " + max, 10.5f, Color.parseColor("#FF79F4B0"), true));
            card.addView(ht);
            ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(100);
            pb.setProgress(Math.min(100, (val * 100) / max));
            pb.setProgressDrawable(mActivity.getDrawable(R.drawable.hud_progress_carhp));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(4));
            plp.topMargin = dp(4);
            card.addView(pb, plp);
            LinearLayout bt = row();
            LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(-1, -2);
            btlp.topMargin = dp(6);
            TextView take = makeBtn("Взять", false, false);
            take.setEnabled(mStockOpen);
            take.setAlpha(mStockOpen ? 1f : 0.45f);
            take.setOnClickListener(v -> openStockOpModal(key, nm, "take"));
            TextView put = makeBtn("Положить", true, false);
            put.setOnClickListener(v -> openStockOpModal(key, nm, "put"));
            bt.addView(take, new LinearLayout.LayoutParams(0, dp(28), 1f));
            bt.addView(spaceX(6));
            bt.addView(put, new LinearLayout.LayoutParams(0, dp(28), 1f));
            card.addView(bt, btlp);
            list.addView(card);
        }
        if (mStockLogsArr.length() > 0) {
            list.addView(sectionLabel("Лог склада"));
            for (int i = 0; i < mStockLogsArr.length(); i++) {
                JSONObject l = mStockLogsArr.optJSONObject(i);
                if (l == null) continue;
                boolean isPut = "put".equals(l.optString("action", "put"));
                LinearLayout lr = row();
                lr.setBackgroundResource(R.drawable.gc_fam_glass);
                lr.setPadding(dp(10), dp(6), dp(10), dp(6));
                LinearLayout.LayoutParams lrp = new LinearLayout.LayoutParams(-1, -2);
                lrp.topMargin = dp(4);
                lr.setLayoutParams(lrp);
                lr.addView(text(l.optString("who", "") + " · " + l.optString("item", "") + " · " + l.optString("time", ""),
                        9.5f, Color.WHITE, false), new LinearLayout.LayoutParams(0, -2, 1f));
                lr.addView(text((isPut ? "+" : "-") + l.optInt("qty", 0), 10.5f,
                        Color.parseColor(isPut ? "#FF3EF087" : "#FFF87171"), true));
                list.addView(lr);
            }
        }
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return root;
    }

    /* ==================== MODALS ==================== */
    private void openPostModal() {
        LinearLayout box = makeModalBox("Новое объявление", 410);
        EditText et = makeInput("Текст объявления (поддерживаются {RRGGBB})...", 180);
        et.setSingleLine(false);
        et.setMaxLines(4);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        box.addView(et, new LinearLayout.LayoutParams(-1, dp(68)));
        box.addView(buildColorChipRow(et));
        LinearLayout foot = modalFooter();
        foot.addView(makeBtn("Отмена", false, false), new LinearLayout.LayoutParams(-2, dp(32)));
        foot.getChildAt(0).setOnClickListener(v -> closeModal());
        foot.addView(spaceX(6));
        TextView send = makeBtn("Опубликовать", true, false);
        send.setOnClickListener(v -> {
            String t = et.getText().toString().trim();
            if (t.isEmpty()) { showToast("Введите текст объявления", true); return; }
            sendAction(makeAction("board_post").putOptSafe("text", t));
            closeModal();
        });
        foot.addView(send, new LinearLayout.LayoutParams(-2, dp(32)));
        box.addView(foot);
        showModal(box, 410);
    }

    private void openInviteModal() {
        LinearLayout box = makeModalBox("Пригласить в Семью", 380);
        EditText et = makeInput("ID или Nick_Name игрока", 24);
        box.addView(et, new LinearLayout.LayoutParams(-1, dp(38)));
        LinearLayout foot = modalFooter();
        TextView cancel = makeBtn("Отмена", false, false);
        cancel.setOnClickListener(v -> closeModal());
        foot.addView(cancel, new LinearLayout.LayoutParams(-2, dp(32)));
        foot.addView(spaceX(6));
        TextView ok = makeBtn("Пригласить", true, false);
        ok.setOnClickListener(v -> {
            String target = et.getText().toString().trim();
            if (target.isEmpty()) { showToast("Введите ID или ник", true); return; }
            sendAction(makeAction("invite").putOptSafe("target", target));
            closeModal();
        });
        foot.addView(ok, new LinearLayout.LayoutParams(-2, dp(32)));
        box.addView(foot);
        showModal(box, 380);
    }

    private void openLeaveModal() {
        LinearLayout box = makeModalBox("Покинуть Семью", 380);
        TextView t = text("", 11.5f, Color.parseColor("#D5E2DF"), false);
        t.setText(parseColorCodes("Покинуть семью " + mFamilyName + "? Доступ к рангу, сейфу и складу будет утерян.", Color.parseColor("#D5E2DF")));
        box.addView(t);
        LinearLayout foot = modalFooter();
        TextView cancel = makeBtn("Отмена", false, false);
        cancel.setOnClickListener(v -> closeModal());
        foot.addView(cancel, new LinearLayout.LayoutParams(-2, dp(32)));
        foot.addView(spaceX(6));
        TextView leave = makeBtn("Выйти из семьи", false, true);
        leave.setOnClickListener(v -> {
            sendAction(makeAction("leave_family"));
            closeModal();
        });
        foot.addView(leave, new LinearLayout.LayoutParams(-2, dp(32)));
        box.addView(foot);
        showModal(box, 380);
    }

    private void openMemberModal(JSONObject m) {
        String nick = m.optString("nick", "");
        int mid = m.optInt("id", -1);
        LinearLayout box = makeModalBox(nick, 390);
        int rk = clamp(m.optInt("rank", 1), 1, 6);
        TextView meta = text("", 10.5f, Color.parseColor("#B8C8C4"), false);
        meta.setText(parseColorCodes("Ранг " + rk + " · " + getRankName(rk) + " · Выговоры: " + m.optInt("warns", 0) + "/3", Color.parseColor("#B8C8C4")));
        box.addView(meta);

        LinearLayout r1 = row();
        LinearLayout.LayoutParams r1lp = new LinearLayout.LayoutParams(-1, -2);
        r1lp.topMargin = dp(8);
        TextView bProm = makeBtn("Повысить", true, false);
        bProm.setOnClickListener(v -> { sendMemberAction(mid, nick, "promote"); closeModal(); });
        TextView bDem = makeBtn("Понизить", false, false);
        bDem.setOnClickListener(v -> { sendMemberAction(mid, nick, "demote"); closeModal(); });
        r1.addView(bProm, new LinearLayout.LayoutParams(0, dp(32), 1f));
        r1.addView(spaceX(6));
        r1.addView(bDem, new LinearLayout.LayoutParams(0, dp(32), 1f));
        box.addView(r1, r1lp);

        LinearLayout r2 = row();
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(-1, -2);
        r2lp.topMargin = dp(6);
        TextView bWarn = makeBtn("Выговор", false, false);
        bWarn.setOnClickListener(v -> openMemberReasonModal(mid, nick, "warn"));
        TextView bUnwarn = makeBtn("Снять выг.", false, false);
        bUnwarn.setOnClickListener(v -> { sendMemberAction(mid, nick, "unwarn"); closeModal(); });
        TextView bBon = makeBtn("Премия +10k", true, false);
        bBon.setOnClickListener(v -> { sendMemberAction(mid, nick, "bonus"); closeModal(); });
        r2.addView(bWarn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        r2.addView(spaceX(5));
        r2.addView(bUnwarn, new LinearLayout.LayoutParams(0, dp(32), 1f));
        r2.addView(spaceX(5));
        r2.addView(bBon, new LinearLayout.LayoutParams(0, dp(32), 1.05f));
        box.addView(r2, r2lp);

        TextView bKick = makeBtn("Исключить из семьи", false, true);
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-1, dp(32));
        klp.topMargin = dp(6);
        bKick.setOnClickListener(v -> openMemberReasonModal(mid, nick, "kick"));
        box.addView(bKick, klp);
        showModal(box, 390);
    }

    private void openMemberReasonModal(int id, String nick, String sub) {
        boolean isKick = "kick".equals(sub);
        String title = isKick ? "Исключить: " + nick : "Выговор: " + nick;
        LinearLayout box = makeModalBox(title, 390);
        box.addView(text("Укажите причину (увидят все участники в /fam):", 10f, Color.parseColor("#B8C8C4"), false));

        EditText reasonInput = makeInput(isKick ? "Причина исключения..." : "Причина выговора...", 64);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, dp(36));
        ilp.topMargin = dp(6);
        box.addView(reasonInput, ilp);

        String[] quickReasons = isKick
                ? new String[]{"Нар. устава", "Неактив", "По решению", "ПСЖ"}
                : new String[]{"Нар. устава", "Неявка", "Флуд / конфликт", "Игнор"};
        LinearLayout qRow = row();
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-1, -2);
        qlp.topMargin = dp(6);
        for (int i = 0; i < quickReasons.length; i++) {
            final String rText = quickReasons[i];
            TextView qBtn = makeBtn(rText, false, false);
            qBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
            qBtn.setOnClickListener(v -> reasonInput.setText(rText));
            qRow.addView(qBtn, new LinearLayout.LayoutParams(0, dp(28), 1f));
            if (i < quickReasons.length - 1) qRow.addView(spaceX(4));
        }
        box.addView(qRow, qlp);

        LinearLayout foot = modalFooter();
        TextView cancel = makeBtn("Отмена", false, false);
        cancel.setOnClickListener(v -> closeModal());
        foot.addView(cancel, new LinearLayout.LayoutParams(-2, dp(32)));
        foot.addView(spaceX(6));
        TextView ok = makeBtn(isKick ? "Исключить" : "Выдать выговор", !isKick, isKick);
        ok.setOnClickListener(v -> {
            String rsn = reasonInput.getText().toString().trim();
            if (rsn.isEmpty()) {
                showToast("Введите причину!", true);
                return;
            }
            sendMemberActionWithReason(id, nick, sub, rsn);
            closeModal();
        });
        foot.addView(ok, new LinearLayout.LayoutParams(-2, dp(32)));
        box.addView(foot);
        showModal(box, 390);
    }

    private void openStockOpModal(String key, String name, String op) {
        LinearLayout box = makeModalBox(("take".equals(op) ? "Взять: " : "Положить: ") + name, 360);
        EditText qty = makeNumInput("Количество");
        qty.setText("50");
        box.addView(qty, new LinearLayout.LayoutParams(-1, dp(36)));
        LinearLayout foot = modalFooter();
        TextView cancel = makeBtn("Отмена", false, false);
        cancel.setOnClickListener(v -> closeModal());
        foot.addView(cancel, new LinearLayout.LayoutParams(-2, dp(32)));
        foot.addView(spaceX(6));
        TextView ok = makeBtn("Подтвердить", true, false);
        ok.setOnClickListener(v -> {
            int n = parsePositiveInt(qty.getText().toString());
            if (n <= 0) { showToast("Введите количество", true); return; }
            sendAction(makeAction("stock_op")
                    .putOptSafe("op", op)
                    .putOptSafe("key", key)
                    .putIntSafe("amount", n));
            closeModal();
        });
        foot.addView(ok, new LinearLayout.LayoutParams(-2, dp(32)));
        box.addView(foot);
        showModal(box, 360);
    }

    private void openWarModal() {
        LinearLayout box = makeModalBox("Война семей за бизнес", 560);
        TextView rules = text(mWarRules, 9.5f, Color.parseColor("#FF8AF5B8"), true);
        rules.setBackground(roundRect(Color.parseColor("#B8123424"), Color.parseColor("#661ED760"), 1, 10));
        rules.setPadding(dp(10), dp(6), dp(10), dp(6));
        box.addView(rules);

        ScrollView sv = new ScrollView(mActivity);
        LinearLayout list = col();
        if (mTerritoriesArr.length() == 0) {
            list.addView(text("Ожидание списка территорий от сервера...", 11, Color.parseColor("#9EB0AC"), false));
        } else {
            for (int i = 0; i < mTerritoriesArr.length(); i++) {
                JSONObject t = mTerritoriesArr.optJSONObject(i);
                if (t == null) continue;
                LinearLayout tc = row();
                tc.setBackgroundResource(R.drawable.gc_fam_glass);
                tc.setPadding(dp(10), dp(7), dp(10), dp(7));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
                tlp.topMargin = dp(5);
                tc.setLayoutParams(tlp);

                LinearLayout left = col();
                left.addView(text(t.optString("name", "") + "  [" + t.optString("catLabel", "Обычная") + "]", 11, Color.WHITE, true));
                left.addView(text("Владелец: " + stripColorCodes(t.optString("owner", "Свободна")) + " · " + t.optString("income", ""),
                        9, Color.parseColor("#9EB0AC"), false));
                tc.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

                String st = t.optString("status", "free");
                boolean canCapt = "free".equals(st) && !t.optBoolean("isOwn", false);
                final int tid = t.optInt("id", i + 1);
                String btnTxt = t.optBoolean("isOwn", false) ? "Наша" : ("shield".equals(st) ? "Щит " + t.optString("shield", "") : ("battle".equals(st) ? "Идёт бой" : "Забить капт"));
                TextView cb = makeBtn(btnTxt, canCapt, false);
                cb.setEnabled(canCapt);
                cb.setAlpha(canCapt ? 1f : 0.5f);
                cb.setOnClickListener(v -> {
                    sendAction(makeAction("capture_start").putIntSafe("territoryId", tid));
                    closeModal();
                });
                tc.addView(cb, new LinearLayout.LayoutParams(-2, dp(28)));
                list.addView(tc);
            }
        }
        sv.addView(list);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, dp(200));
        svlp.topMargin = dp(6);
        box.addView(sv, svlp);
        showModal(box, 560);
    }

    private void showModal(LinearLayout box, int widthDp) {
        mModalLayer.removeAllViews();
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(widthDp), -2);
        lp.gravity = Gravity.CENTER;
        mModalLayer.addView(box, lp);
        mModalLayer.setVisibility(View.VISIBLE);
    }

    private void closeModal() {
        mModalLayer.setVisibility(View.GONE);
        mModalLayer.removeAllViews();
    }

    private LinearLayout makeModalBox(String title, int widthDp) {
        LinearLayout box = col();
        box.setBackground(roundRect(Color.parseColor("#F511181B"), Color.parseColor("#2EFFFFFF"), 1, 16));
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.setClickable(true);
        LinearLayout head = row();
        head.addView(text(title, 14, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(makeCloseBtn(this::closeModal), new LinearLayout.LayoutParams(dp(28), dp(28)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = dp(8);
        box.addView(head, hlp);
        return box;
    }

    private void sendMemberAction(int id, String nick, String sub) {
        sendAction(makeAction("member_action").putIntSafe("memberId", id).putOptSafe("nick", nick).putOptSafe("sub", sub));
    }

    private void sendMemberActionWithReason(int id, String nick, String sub, String reason) {
        sendAction(makeAction("member_action")
                .putIntSafe("memberId", id)
                .putOptSafe("nick", nick)
                .putOptSafe("sub", sub)
                .putOptSafe("reason", reason));
    }

    private void sendAction(SafeJson payload) {
        if (mCallbacks != null) mCallbacks.onFamilyAction(payload.obj);
    }

    private void showToast(String msg, boolean err) {
        mHandler.removeCallbacks(mHideToastTask);
        mToastView.setText(msg);
        mToastView.setBackground(roundRect(
                Color.parseColor("#F20C1518"),
                Color.parseColor(err ? "#FFEF4444" : "#FF1ED760"),
                1, 999));
        mToastView.setVisibility(View.VISIBLE);
        mHandler.postDelayed(mHideToastTask, 2600L);
    }

    /* ==================== SMALL VIEW HELPERS ==================== */
    private static class SafeJson {
        final JSONObject obj = new JSONObject();
        SafeJson putOptSafe(String k, String v) { try { obj.put(k, v == null ? "" : v); } catch (Throwable ignored) {} return this; }
        SafeJson putIntSafe(String k, int v) { try { obj.put(k, v); } catch (Throwable ignored) {} return this; }
        SafeJson putBoolSafe(String k, boolean v) { try { obj.put(k, v); } catch (Throwable ignored) {} return this; }
        SafeJson putObjSafe(String k, JSONObject v) { try { obj.put(k, v); } catch (Throwable ignored) {} return this; }
    }

    private SafeJson makeAction(String action) {
        return new SafeJson().putOptSafe("action", action);
    }

    private LinearLayout col() {
        LinearLayout l = new LinearLayout(mActivity);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(mActivity);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout modalFooter() {
        LinearLayout l = row();
        l.setGravity(Gravity.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        l.setLayoutParams(lp);
        return l;
    }

    private View spaceX(int widthDp) {
        View v = new View(mActivity);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), 1));
        return v;
    }

    private TextView sectionLabel(String s) {
        TextView tv = text(s.toUpperCase(Locale.ROOT), 9.2f, Color.parseColor("#FF7CEBB0"), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(3);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout miniStat(String k, String v, boolean em) {
        LinearLayout box = row();
        box.setBackground(roundRect(Color.parseColor("#A812191C"), Color.parseColor("#24FFFFFF"), 1, 999));
        box.setPadding(dp(8), dp(4), dp(8), dp(4));
        box.addView(text(k + " ", 9, Color.parseColor("#9DB0AC"), false));
        box.addView(text(v, 9.5f, Color.parseColor(em ? "#FF3EF087" : "#FFFFFFFF"), true));
        return box;
    }

    private TextView makeChip(String label, boolean active) {
        TextView tv = text(label, 9.8f, Color.WHITE, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        styleChip(tv, active);
        return tv;
    }

    private void styleChip(TextView tv, boolean active) {
        tv.setBackground(roundRect(
                Color.parseColor(active ? "#331ED760" : "#12FFFFFF"),
                Color.parseColor(active ? "#A61ED760" : "#24FFFFFF"),
                1, 999));
        tv.setTextColor(Color.parseColor(active ? "#FF6EFFAE" : "#FFC8D6D3"));
    }

    private TextView makeBtn(String label, boolean primary, boolean danger) {
        TextView tv = text(label, 10.2f, primary ? Color.parseColor("#FF062111") : (danger ? Color.parseColor("#FFFCA5A5") : Color.WHITE), true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        if (primary) {
            tv.setBackgroundResource(R.drawable.gc_fam_btn_invite);
        } else if (danger) {
            tv.setBackground(roundRect(Color.parseColor("#33EF4444"), Color.parseColor("#99EF4444"), 1, 9));
        } else {
            tv.setBackground(roundRect(Color.parseColor("#18FFFFFF"), Color.parseColor("#2AFFFFFF"), 1, 9));
        }
        return tv;
    }

    private FrameLayout makeCloseBtn(Runnable onClick) {
        FrameLayout f = new FrameLayout(mActivity);
        f.setBackground(roundRect(Color.parseColor("#18FFFFFF"), Color.parseColor("#38FFFFFF"), 1, 999));
        TextView x = text("×", 18, Color.WHITE, false);
        x.setGravity(Gravity.CENTER);
        f.addView(x, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(v -> onClick.run());
        return f;
    }

    private EditText makeInput(String hint, int maxLen) {
        EditText et = new EditText(mActivity);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#759EB0AC"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        et.setBackground(roundRect(Color.parseColor("#A6080D10"), Color.parseColor("#2EFFFFFF"), 1, 10));
        et.setPadding(dp(10), dp(4), dp(10), dp(4));
        et.setSingleLine(true);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        return et;
    }

    private EditText makeNumInput(String hint) {
        EditText et = makeInput(hint, 9);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        return et;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(mActivity);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        tv.setTypeface(bold ? mFontBold : mFontMed);
        return tv;
    }

    private GradientDrawable roundRect(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private int dp(int v) {
        return Math.round(v * mDensity);
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (Math.min(v, hi));
    }

    private static int parsePositiveInt(String s) {
        try {
            if (s == null) return -1;
            String cleaned = s.replaceAll("[^0-9]", "");
            if (cleaned.isEmpty()) return -1;
            long v = Long.parseLong(cleaned);
            return (v > 0 && v <= Integer.MAX_VALUE) ? (int) v : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static JSONArray safeArr(JSONArray a) {
        return a == null ? new JSONArray() : a;
    }

    private static String fmtMoney(long n) {
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.US);
        sym.setGroupingSeparator(' ');
        DecimalFormat df = new DecimalFormat("#,###", sym);
        return df.format(Math.max(0L, n)) + " ₽";
    }

    private static Typeface safeFont(Activity a, int resId, Typeface fallback) {
        try {
            Typeface tf = ResourcesCompat.getFont(a, resId);
            return tf != null ? tf : fallback;
        } catch (Throwable ignored) {
            return fallback;
        }
    }
}
