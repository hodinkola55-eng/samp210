package com.samp.mobile.game.ui.hud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.res.ResourcesCompat;

import com.samp.mobile.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Unified native Green City RP Economy overlay (Packet 251: S->C rpcId=247, C->S rpcId=248).
 * Strict layout rule from approved v2 mockup:
 *  - Left vertical rail is shown ONLY in "inv" mode.
 *  - "donate" / "gp" / "cases" / "reward" use a clean full-screen hub header (NO inventory rail).
 *  - "shop247" uses a clean standalone 24/7 store overlay (NO inventory rail).
 */
public class EconomyOverlayManager {
    private static final String TAG = "EconomyOverlay";

    public interface Callbacks {
        void onEconAction(JSONObject payload);
        void onVisibilityChanged(boolean visible);
        void onOpenTablet();
        void onOpenStats();
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Typeface mFontBold;
    private final Typeface mFontMed;
    private final DecimalFormat mFmt;
    private final Random mRng = new Random();

    private FrameLayout mRoot;
    private FrameLayout mContentHost;
    private FrameLayout mModalHost;
    private TextView mToastView;
    private boolean mVisible = false;
    private String mMode = "inv";
    private String mDonateSec = "currency";
    private int mGpBottomTab = 0; // 0=quests, 1=shop
    private int mSelectedInvSlot = -1;
    private JSONObject mState;
    private JSONObject mLastCasesState;
    private final Map<Integer, Integer> mShopQty = new HashMap<>();

    // Case roulette modal state
    private boolean mCaseModalOpen = false;
    private boolean mCaseSpinning = false;
    private String mActiveCaseId = "starter";
    private HorizontalScrollView mReelScroll;
    private LinearLayout mReelRow;
    private TextView mCaseStatusText;
    private TextView mCaseSpinBtn;
    private ValueAnimator mReelAnim;

    private final Runnable mHideToast = () -> {
        if (mToastView != null) mToastView.setVisibility(View.GONE);
    };

    public EconomyOverlayManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;
        mFontBold = safeFont(activity, R.font.montserrat_black, Typeface.DEFAULT_BOLD);
        mFontMed = safeFont(activity, R.font.muller_medium, Typeface.DEFAULT);
        DecimalFormatSymbols sym = new DecimalFormatSymbols(Locale.US);
        sym.setGroupingSeparator(' ');
        mFmt = new DecimalFormat("#,###", sym);
        buildShell();
    }

    public boolean isVisible() { return mVisible; }

    public boolean handleBack() {
        if (!mVisible) return false;
        if (mCaseModalOpen) {
            if (!mCaseSpinning) closeCaseModal();
            return true;
        }
        hideAndNotify();
        return true;
    }

    public void destroy() {
        cancelReel();
        mHandler.removeCallbacksAndMessages(null);
        if (mRoot != null && mRoot.getParent() instanceof ViewGroup) {
            ((ViewGroup) mRoot.getParent()).removeView(mRoot);
        }
        mRoot = null;
    }

    public void handleServerJson(String raw) {
        if (raw == null || raw.isEmpty()) return;
        final JSONObject obj;
        try {
            obj = new JSONObject(raw);
        } catch (Throwable t) {
            Log.w(TAG, "Invalid RPC 247 JSON", t);
            return;
        }
        mActivity.runOnUiThread(() -> applyJson(obj));
    }

    private void applyJson(JSONObject obj) {
        String mode = obj.optString("mode", "");
        if ("hide".equals(mode)) {
            closeCaseModal();
            setVisibleInternal(false);
            return;
        }
        if ("toast".equals(mode)) {
            showToast(obj.optString("text", ""), obj.optInt("err", 0) != 0);
            return;
        }
        if ("case_result".equals(mode)) {
            handleCaseResult(obj);
            return;
        }
        mState = obj;
        mMode = mode.isEmpty() ? "inv" : mode;
        if ("cases".equals(mMode)) mLastCasesState = obj;
        String sec = obj.optString("sec", "");
        if ("donate".equals(mMode) && !sec.isEmpty()) mDonateSec = sec;
        setVisibleInternal(true);
        renderCurrent();
        String toast = obj.optString("toast", "");
        if (!toast.isEmpty()) showToast(toast, obj.optInt("toastErr", 0) != 0);
    }

    private void setVisibleInternal(boolean show) {
        if (mRoot == null) return;
        boolean changed = (mVisible != show);
        mVisible = show;
        mRoot.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) mRoot.bringToFront();
        if (changed && mCallbacks != null) mCallbacks.onVisibilityChanged(show);
    }

    private void hideAndNotify() {
        closeCaseModal();
        sendAction("close", null);
        setVisibleInternal(false);
    }

    private void sendAction(String action, JSONObject extra) {
        if (mCallbacks == null) return;
        try {
            JSONObject p = extra != null ? extra : new JSONObject();
            p.put("action", action);
            mCallbacks.onEconAction(p);
        } catch (Throwable t) {
            Log.w(TAG, "sendAction error", t);
        }
    }

    private void requestMode(String mode) {
        try {
            JSONObject p = new JSONObject();
            p.put("mode", mode);
            sendAction("open", p);
        } catch (Throwable ignored) {}
    }

    // ==================== SHELL ====================
    private void buildShell() {
        mRoot = new FrameLayout(mActivity);
        mRoot.setVisibility(View.GONE);
        mRoot.setClickable(true);
        mRoot.setFocusable(true);
        mRoot.setBackgroundColor(Color.parseColor("#E6080D11"));

        ImageView bg = new ImageView(mActivity);
        bg.setImageResource(R.drawable.gc_auth_bg);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bg.setAlpha(0.32f);
        mRoot.addView(bg, new FrameLayout.LayoutParams(-1, -1));

        // Subtle dark atmospheric veil (calm dusk-Moscow feel, NO garish neon)
        View veil = new View(mActivity);
        GradientDrawable veilBg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#CC0A1314"), Color.parseColor("#DB0B1015"), Color.parseColor("#CC111014")});
        veil.setBackground(veilBg);
        mRoot.addView(veil, new FrameLayout.LayoutParams(-1, -1));

        // Subtle center GC watermark
        ImageView wm = new ImageView(mActivity);
        wm.setImageResource(R.drawable.gc_auth_logo);
        wm.setAlpha(0.045f);
        FrameLayout.LayoutParams wmLp = new FrameLayout.LayoutParams(dp(200), dp(200), Gravity.CENTER);
        mRoot.addView(wm, wmLp);

        mContentHost = new FrameLayout(mActivity);
        mRoot.addView(mContentHost, new FrameLayout.LayoutParams(-1, -1));

        mModalHost = new FrameLayout(mActivity);
        mModalHost.setVisibility(View.GONE);
        mRoot.addView(mModalHost, new FrameLayout.LayoutParams(-1, -1));

        mToastView = makeText("", 11, Color.WHITE, false);
        mToastView.setGravity(Gravity.CENTER);
        mToastView.setPadding(dp(16), dp(8), dp(16), dp(8));
        mToastView.setVisibility(View.GONE);
        FrameLayout.LayoutParams tLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        tLp.bottomMargin = dp(16);
        mRoot.addView(mToastView, tLp);

        FrameLayout.LayoutParams rootLp = new FrameLayout.LayoutParams(-1, -1);
        mActivity.addContentView(mRoot, rootLp);
    }

    private void showToast(String msg, boolean err) {
        if (mToastView == null || msg == null || msg.isEmpty()) return;
        mHandler.removeCallbacks(mHideToast);
        mToastView.setText(msg);
        mToastView.setBackground(glassBox(
                err ? Color.parseColor("#EA2A1215") : Color.parseColor("#EA0E2218"),
                err ? Color.parseColor("#AAEF4444") : Color.parseColor("#AA1ED760"),
                dp(20), 1));
        mToastView.setTextColor(err ? Color.parseColor("#FCA5A5") : Color.parseColor("#BBF7D0"));
        mToastView.setVisibility(View.VISIBLE);
        mToastView.bringToFront();
        mHandler.postDelayed(mHideToast, 2800);
    }

    private void renderCurrent() {
        if (mContentHost == null || mState == null) return;
        mContentHost.removeAllViews();
        if ("inv".equals(mMode)) {
            mContentHost.addView(buildInventoryScreen(), new FrameLayout.LayoutParams(-1, -1));
        } else if ("shop247".equals(mMode)) {
            mContentHost.addView(buildShop247Screen(), new FrameLayout.LayoutParams(-1, -1));
        } else {
            mContentHost.addView(buildDonateHubScreen(), new FrameLayout.LayoutParams(-1, -1));
        }
    }

    // ==================== SCREEN 1: INVENTORY (WITH LEFT RAIL ONLY HERE) ====================
    private View buildInventoryScreen() {
        LinearLayout outer = new LinearLayout(mActivity);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setPadding(dp(12), dp(10), dp(12), dp(10));

        int rewardCnt = mState.optInt("rewardCount", 0);

        // Left vertical rail (ONLY inside Inventory!)
        LinearLayout rail = new LinearLayout(mActivity);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setPadding(dp(6), dp(8), dp(6), dp(8));
        rail.setBackground(glassBox(Color.parseColor("#BA11171B"), Color.parseColor("#24FFFFFF"), dp(14), 1));
        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(dp(58), -1);
        railLp.rightMargin = dp(10);

        rail.addView(makeRailBtn(R.drawable.gc_tab_bag, "Инв", true, 0, () -> {}));
        rail.addView(makeRailBtn(R.drawable.gc_tab_profile, "Стат", false, 0, () -> {
            hideAndNotify();
            if (mCallbacks != null) mCallbacks.onOpenStats();
        }));
        rail.addView(makeRailBtn(R.drawable.gc_tab_donate, "Донат", false, 0, () -> requestMode("donate")));
        rail.addView(makeRailBtn(R.drawable.gc_tab_tablet, "Планш", false, 0, () -> {
            hideAndNotify();
            if (mCallbacks != null) mCallbacks.onOpenTablet();
        }));
        rail.addView(makeRailBtn(R.drawable.gc_hud_star_on, "GP", false, 0, () -> requestMode("gp")));
        rail.addView(makeRailBtn(R.drawable.gc_tab_trophy, "Приз", false, rewardCnt, () -> requestMode("reward")));

        View sp = new View(mActivity);
        rail.addView(sp, new LinearLayout.LayoutParams(1, 0, 1f));
        rail.addView(makeCloseCircle(this::hideAndNotify), new LinearLayout.LayoutParams(dp(34), dp(34)));
        outer.addView(rail, railLp);

        // Center Character + Equip + Weapons Stage
        LinearLayout center = new LinearLayout(mActivity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setPadding(dp(10), dp(8), dp(10), dp(8));
        center.setBackground(glassBox(Color.parseColor("#9912181C"), Color.parseColor("#1FFFFFFF"), dp(14), 1));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, -1, 1.05f);
        cLp.rightMargin = dp(10);

        // Center top nick + VIP + cash
        LinearLayout cTop = new LinearLayout(mActivity);
        cTop.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nickCol = new LinearLayout(mActivity);
        nickCol.setOrientation(LinearLayout.VERTICAL);
        nickCol.addView(makeText(mState.optString("nick", "Игрок") + " [" + mState.optInt("pid", 0) + "]", 12, Color.WHITE, true));
        String vName = mState.optString("vipName", "");
        int vTier = mState.optInt("vipTier", 0);
        TextView sub = makeText(vTier > 0 ? vName : "Гражданин", 9,
                vTier == 3 ? Color.parseColor("#7DD3FC") : (vTier == 2 ? Color.parseColor("#FACC15") : (vTier == 1 ? Color.parseColor("#CBD5E1") : Color.parseColor("#94A3B8"))), true);
        nickCol.addView(sub);
        cTop.addView(nickCol, new LinearLayout.LayoutParams(0, -2, 1f));
        cTop.addView(makePill("₽ " + fmt(mState.optInt("cash", 0)), Color.parseColor("#1ED760")));
        center.addView(cTop, new LinearLayout.LayoutParams(-1, dp(36)));

        // Middle equip + crest + 3 real weapon slots
        LinearLayout mid = new LinearLayout(mActivity);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        JSONArray equipArr = mState.optJSONArray("equip");
        int simId = 0, accId = 0;
        if (equipArr != null) {
            if (equipArr.length() > 0) simId = equipArr.optJSONObject(0).optInt("id", 0);
            if (equipArr.length() > 1) accId = equipArr.optJSONObject(1).optInt("id", 0);
        }

        // Left 2 equip slots
        final int fSimId = simId;
        final int fAccId = accId;
        LinearLayout leftSlots = new LinearLayout(mActivity);
        leftSlots.setOrientation(LinearLayout.VERTICAL);
        leftSlots.setGravity(Gravity.CENTER);
        leftSlots.addView(makeEquipSlot("SIM", fSimId > 0 ? R.drawable.gc_tab_phone : 0, fSimId > 0 ? "Активна" : "Пусто", fSimId > 0, () -> {
            if (fSimId > 0) sendInvAction("inv_use", 24);
        }));
        View gap1 = new View(mActivity);
        leftSlots.addView(gap1, new LinearLayout.LayoutParams(1, dp(8)));
        leftSlots.addView(makeEquipSlot("АКС", fAccId > 0 ? R.drawable.gc_tab_car : 0, fAccId > 0 ? "Надет" : "Пусто", fAccId > 0, () -> {
            if (fAccId > 0) sendInvAction("inv_use", 25);
        }));
        mid.addView(leftSlots, new LinearLayout.LayoutParams(dp(72), -1));

        // Center stage emblem / silhouette
        FrameLayout stage = new FrameLayout(mActivity);
        ImageView emblem = new ImageView(mActivity);
        emblem.setImageResource(R.drawable.gc_auth_logo);
        emblem.setAlpha(0.75f);
        stage.addView(emblem, new FrameLayout.LayoutParams(dp(92), dp(92), Gravity.CENTER));
        TextView skinTag = makeText("Скин #" + mState.optInt("skin", 0), 9, Color.parseColor("#94A3B8"), false);
        FrameLayout.LayoutParams skLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        skLp.bottomMargin = dp(10);
        stage.addView(skinTag, skLp);
        mid.addView(stage, new LinearLayout.LayoutParams(0, -1, 1f));

        // Right 3 real weapon slots
        LinearLayout wpnCol = new LinearLayout(mActivity);
        wpnCol.setOrientation(LinearLayout.VERTICAL);
        wpnCol.setGravity(Gravity.CENTER);
        JSONArray wpnArr = mState.optJSONArray("weapons");
        String[] wLabels = {"Осн.", "Пист.", "Холод."};
        for (int i = 0; i < 3; i++) {
            JSONObject w = (wpnArr != null && i < wpnArr.length()) ? wpnArr.optJSONObject(i) : null;
            int wid = w != null ? w.optInt("id", 0) : 0;
            String wn = w != null ? w.optString("name", "Пусто") : "Пусто";
            int am = w != null ? w.optInt("ammo", 0) : 0;
            View wSlot = makeWeaponSlot(wLabels[i], wid, wn, am);
            LinearLayout.LayoutParams wsLp = new LinearLayout.LayoutParams(dp(96), dp(50));
            if (i > 0) wsLp.topMargin = dp(6);
            wpnCol.addView(wSlot, wsLp);
        }
        mid.addView(wpnCol, new LinearLayout.LayoutParams(dp(98), -1));
        center.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Bottom actions + vitals
        LinearLayout cBot = new LinearLayout(mActivity);
        cBot.setGravity(Gravity.CENTER_VERTICAL);
        cBot.addView(makeRoundAction(R.drawable.gc_case_starter, "Кейсы", () -> requestMode("cases")));
        View g2 = new View(mActivity);
        cBot.addView(g2, new LinearLayout.LayoutParams(dp(6), 1));
        cBot.addView(makeRoundAction(R.drawable.gc_hud_burger, "Поесть", () -> sendAction("quick_eat", null)));
        View sp2 = new View(mActivity);
        cBot.addView(sp2, new LinearLayout.LayoutParams(0, 1, 1f));
        cBot.addView(makeVital("HP", mState.optInt("hp", 100), Color.parseColor("#EF4444")));
        View g3 = new View(mActivity);
        cBot.addView(g3, new LinearLayout.LayoutParams(dp(5), 1));
        cBot.addView(makeVital("АР", mState.optInt("armor", 0), Color.parseColor("#38BDF8")));
        View g4 = new View(mActivity);
        cBot.addView(g4, new LinearLayout.LayoutParams(dp(5), 1));
        cBot.addView(makeVital("СЫТ", mState.optInt("hunger", 100), Color.parseColor("#F59E0B")));
        center.addView(cBot, new LinearLayout.LayoutParams(-1, dp(38)));
        outer.addView(center, cLp);

        // Right Inventory Grid Card
        LinearLayout right = new LinearLayout(mActivity);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(10), dp(8), dp(10), dp(8));
        right.setBackground(glassBox(Color.parseColor("#BA11171B"), Color.parseColor("#24FFFFFF"), dp(14), 1));

        int wG = mState.optInt("weight", 0);
        int maxW = Math.max(1000, mState.optInt("maxWeight", 50000));
        LinearLayout rTop = new LinearLayout(mActivity);
        rTop.setGravity(Gravity.CENTER_VERTICAL);
        rTop.addView(makeText("Инвентарь", 13, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        rTop.addView(makeText(String.format(Locale.US, "%.1f / %.0f кг", wG / 1000.0, maxW / 1000.0), 10, Color.parseColor("#94A3B8"), true));
        right.addView(rTop, new LinearLayout.LayoutParams(-1, dp(26)));

        ScrollView sc = new ScrollView(mActivity);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout gridRows = new LinearLayout(mActivity);
        gridRows.setOrientation(LinearLayout.VERTICAL);
        JSONArray items = mState.optJSONArray("items");
        JSONObject selectedObj = null;
        int cols = 4;
        int total = items != null ? items.length() : 24;
        for (int r = 0; r < (total + cols - 1) / cols; r++) {
            LinearLayout row = new LinearLayout(mActivity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, dp(58));
            if (r > 0) rowLp.topMargin = dp(6);
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                JSONObject it = (items != null && idx < items.length()) ? items.optJSONObject(idx) : null;
                int id = it != null ? it.optInt("id", 0) : 0;
                int qty = it != null ? it.optInt("q", 0) : 0;
                if (idx == mSelectedInvSlot && id > 0) selectedObj = it;
                View cell = makeInvCell(idx, id, qty, it != null ? it.optString("n", "") : "", idx == mSelectedInvSlot);
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) cellLp.leftMargin = dp(6);
                row.addView(cell, cellLp);
            }
            gridRows.addView(row, rowLp);
        }
        sc.addView(gridRows);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        scLp.topMargin = dp(6);
        scLp.bottomMargin = dp(6);
        right.addView(sc, scLp);

        // Detail action strip
        LinearLayout det = new LinearLayout(mActivity);
        det.setOrientation(LinearLayout.HORIZONTAL);
        det.setGravity(Gravity.CENTER_VERTICAL);
        det.setPadding(dp(8), dp(6), dp(8), dp(6));
        det.setBackground(glassBox(Color.parseColor("#CC0D1216"), Color.parseColor("#1FFFFFFF"), dp(10), 1));
        LinearLayout detInfo = new LinearLayout(mActivity);
        detInfo.setOrientation(LinearLayout.VERTICAL);
        if (selectedObj != null && selectedObj.optInt("id", 0) > 0) {
            int sid = selectedObj.optInt("id", 0);
            int slot = selectedObj.optInt("s", mSelectedInvSlot);
            int sell = selectedObj.optInt("sell", 0);
            detInfo.addView(makeText(selectedObj.optString("n", "Предмет") + " x" + selectedObj.optInt("q", 1), 10, Color.WHITE, true));
            detInfo.addView(makeText(selectedObj.optString("d", ""), 8.5f, Color.parseColor("#94A3B8"), false));
            det.addView(detInfo, new LinearLayout.LayoutParams(0, -2, 1f));
            String useLbl = (sid >= 25 && sid <= 27) ? "Зарядить" : ((sid == 1 || sid == 9) ? "Надеть" : "Исп.");
            det.addView(makeBtn(useLbl, true, false, () -> sendInvAction("inv_use", slot)), wrapBtnLp(0));
            if (sell > 0) det.addView(makeBtn("₽", false, false, () -> sendInvAction("inv_sell", slot)), wrapBtnLp(4));
            det.addView(makeBtn("✕", false, true, () -> sendInvAction("inv_drop", slot)), wrapBtnLp(4));
        } else {
            detInfo.addView(makeText("Выберите предмет", 10, Color.WHITE, true));
            detInfo.addView(makeText("Нажмите на ячейку", 8.5f, Color.parseColor("#94A3B8"), false));
            det.addView(detInfo, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        right.addView(det, new LinearLayout.LayoutParams(-1, dp(46)));
        outer.addView(right, new LinearLayout.LayoutParams(0, -1, 1.35f));
        return outer;
    }

    private void sendInvAction(String act, int slot) {
        try {
            JSONObject p = new JSONObject();
            p.put("slot", slot);
            sendAction(act, p);
        } catch (Throwable ignored) {}
    }

    // ==================== SCREEN 2: FULL-SCREEN DONATE HUB (NO INVENTORY RAIL!) ====================
    private View buildDonateHubScreen() {
        LinearLayout outer = new LinearLayout(mActivity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(14), dp(8), dp(14), dp(10));

        // Clean Top Bar
        LinearLayout hdr = new LinearLayout(mActivity);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(mActivity);
        logo.setImageResource(R.drawable.gc_auth_logo);
        hdr.addView(logo, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView brand = makeText("Green City", 13, Color.WHITE, true);
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-2, -2);
        brLp.leftMargin = dp(8);
        brLp.rightMargin = dp(10);
        hdr.addView(brand, brLp);

        // Centered segmented switcher: Донат | Green Pass | Кейсы | Награды
        LinearLayout seg = new LinearLayout(mActivity);
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        seg.setBackground(glassBox(Color.parseColor("#B010161A"), Color.parseColor("#24FFFFFF"), dp(12), 1));
        int rCnt = mState.optInt("rewardCount", 0);
        seg.addView(makeSegBtn("Донат", "donate".equals(mMode), false, () -> requestMode("donate")));
        seg.addView(makeSegBtn("Green Pass", "gp".equals(mMode), true, () -> requestMode("gp")));
        seg.addView(makeSegBtn("Кейсы", "cases".equals(mMode), false, () -> requestMode("cases")));
        seg.addView(makeSegBtn(rCnt > 0 ? ("Награды " + rCnt) : "Награды", "reward".equals(mMode), false, () -> requestMode("reward")));
        hdr.addView(seg, new LinearLayout.LayoutParams(-2, dp(34)));

        View sp = new View(mActivity);
        hdr.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        if ("gp".equals(mMode)) {
            TextView gpP = makePill("GP " + fmt(mState.optInt("gpCoins", 0)), Color.parseColor("#FACC15"));
            LinearLayout.LayoutParams gpp = new LinearLayout.LayoutParams(-2, dp(28));
            gpp.rightMargin = dp(6);
            hdr.addView(gpP, gpp);
        }
        TextView gcP = makePill(fmt(mState.optInt("gc", 0)) + " GC", Color.parseColor("#38BDF8"));
        LinearLayout.LayoutParams gcp = new LinearLayout.LayoutParams(-2, dp(28));
        gcp.rightMargin = dp(6);
        hdr.addView(gcP, gcp);

        TextView cP = makePill("₽ " + fmt(mState.optInt("cash", 0)), Color.parseColor("#1ED760"));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, dp(28));
        cp.rightMargin = dp(8);
        hdr.addView(cP, cp);

        hdr.addView(makeCloseCircle(this::hideAndNotify), new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(-1, dp(40));
        hLp.bottomMargin = dp(8);
        outer.addView(hdr, hLp);

        FrameLayout body = new FrameLayout(mActivity);
        if ("donate".equals(mMode)) body.addView(buildDonateBody(), new FrameLayout.LayoutParams(-1, -1));
        else if ("gp".equals(mMode)) body.addView(buildGpBody(), new FrameLayout.LayoutParams(-1, -1));
        else if ("cases".equals(mMode)) body.addView(buildCasesBody(), new FrameLayout.LayoutParams(-1, -1));
        else body.addView(buildRewardsBody(), new FrameLayout.LayoutParams(-1, -1));
        outer.addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
        return outer;
    }

    private View buildDonateBody() {
        LinearLayout col = new LinearLayout(mActivity);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout cats = new LinearLayout(mActivity);
        cats.setGravity(Gravity.CENTER_VERTICAL);
        String[][] catDefs = {{"currency","Валюта"},{"vip","VIP-статусы"},{"packs","Наборы"},{"cars","Транспорт"},{"services","Услуги"}};
        for (int i = 0; i < catDefs.length; i++) {
            final String key = catDefs[i][0];
            boolean act = key.equals(mDonateSec);
            TextView pill = makeText(catDefs[i][1], 10, act ? Color.parseColor("#05110A") : Color.parseColor("#CBD5E1"), true);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(14), dp(6), dp(14), dp(6));
            pill.setBackground(glassBox(act ? Color.parseColor("#1ED760") : Color.parseColor("#99141C21"),
                    act ? Color.parseColor("#1ED760") : Color.parseColor("#24FFFFFF"), dp(16), 1));
            pill.setOnClickListener(v -> { mDonateSec = key; renderCurrent(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(30));
            if (i > 0) lp.leftMargin = dp(6);
            cats.addView(pill, lp);
        }
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, dp(34));
        cLp.bottomMargin = dp(8);
        col.addView(cats, cLp);

        ScrollView sc = new ScrollView(mActivity);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(mActivity);
        list.setOrientation(LinearLayout.VERTICAL);

        if ("currency".equals(mDonateSec)) {
            JSONArray arr = mState.optJSONArray("currency");
            list.addView(makeCardGrid(arr, 4, (o, idx) -> makeDonateCard(
                    R.drawable.gc_tab_donate,
                    fmt(o.optInt("gc", 100)) + " GC",
                    "Игровая валюта доната",
                    fmt(o.optInt("rub", 100)) + " ₽",
                    "Пополнить",
                    () -> sendDonateBuy("currency", String.valueOf(o.optInt("gc", 100)), 0, 0))));
        } else if ("vip".equals(mDonateSec)) {
            JSONArray arr = mState.optJSONArray("vip");
            LinearLayout row = new LinearLayout(mActivity);
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                int tier = o.optInt("t", 1);
                LinearLayout card = makeGlassCard();
                int accent = tier == 3 ? Color.parseColor("#7DD3FC") : (tier == 2 ? Color.parseColor("#FACC15") : Color.parseColor("#CBD5E1"));
                TextView badge = makeText(o.optString("n", "VIP"), 12, accent, true);
                card.addView(badge);
                TextView d = makeText(o.optString("d", ""), 9.5f, Color.parseColor("#94A3B8"), false);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 0, 1f);
                dlp.topMargin = dp(6);
                dlp.bottomMargin = dp(8);
                card.addView(d, dlp);
                LinearLayout btns = new LinearLayout(mActivity);
                btns.addView(makeBtn("7д · " + o.optInt("p7", 0) + " GC", false, false, () -> sendDonateBuy("vip", String.valueOf(tier), 7, 0)), new LinearLayout.LayoutParams(0, dp(32), 1f));
                View g = new View(mActivity);
                btns.addView(g, new LinearLayout.LayoutParams(dp(6), 1));
                btns.addView(makeBtn("30д · " + o.optInt("p30", 0) + " GC", true, false, () -> sendDonateBuy("vip", String.valueOf(tier), 30, 0)), new LinearLayout.LayoutParams(0, dp(32), 1f));
                card.addView(btns, new LinearLayout.LayoutParams(-1, dp(32)));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(168), 1f);
                if (i > 0) clp.leftMargin = dp(10);
                row.addView(card, clp);
            }
            list.addView(row);
        } else if ("packs".equals(mDonateSec)) {
            JSONArray arr = mState.optJSONArray("packs");
            list.addView(makeCardGrid(arr, 3, (o, idx) -> makeDonateCard(
                    R.drawable.gc_case_starter,
                    o.optString("n", "Набор"),
                    o.optString("d", ""),
                    fmt(o.optInt("p", 0)) + " GC",
                    "Купить",
                    () -> sendDonateBuy("packs", o.optString("id", ""), 0, 0))));
        } else if ("cars".equals(mDonateSec)) {
            JSONArray arr = mState.optJSONArray("cars");
            list.addView(makeCardGrid(arr, 3, (o, idx) -> makeDonateCard(
                    R.drawable.gc_tab_car,
                    o.optString("n", "Авто"),
                    "Модель Atrium #" + o.optInt("m", 0),
                    fmt(o.optInt("p", 0)) + " GC",
                    "Купить",
                    () -> sendDonateBuy("cars", "", 0, o.optInt("m", 0)))));
        } else {
            JSONArray arr = mState.optJSONArray("services");
            int warns = mState.optInt("warns", 0);
            int slots = mState.optInt("carSlots", 12);
            list.addView(makeCardGrid(arr, 3, (o, idx) -> {
                String id = o.optString("id", "");
                String desc = "unwarn".equals(id) ? ("Активных варнов: " + warns) : ("carslot".equals(id) ? ("Сейчас слотов: " + slots + " / 24") : "Расширение состава семьи");
                return makeDonateCard(R.drawable.gc_tab_gear, o.optString("n", "Услуга"), desc,
                        fmt(o.optInt("p", 0)) + " GC", "Купить",
                        () -> sendDonateBuy("services", id, 0, 0));
            }));
        }
        sc.addView(list);
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    private void sendDonateBuy(String cat, String id, int days, int model) {
        try {
            JSONObject p = new JSONObject();
            p.put("cat", cat);
            p.put("id", id);
            p.put("days", days);
            p.put("model", model);
            sendAction("donate_buy", p);
        } catch (Throwable ignored) {}
    }

    // ==================== GREEN PASS ====================
    private View buildGpBody() {
        JSONObject gp = mState.optJSONObject("gp");
        int prem = gp != null ? gp.optInt("prem", 0) : 0;
        int xp = gp != null ? gp.optInt("xp", 0) : 0;
        int maxLvl = gp != null ? gp.optInt("maxLvl", 15) : 15;
        int premCost = gp != null ? gp.optInt("premCost", 1490) : 1490;
        int freeMask = gp != null ? gp.optInt("freeMask", 0) : 0;
        int premMask = gp != null ? gp.optInt("premMask", 0) : 0;
        int qMask = gp != null ? gp.optInt("qMask", 0) : 0;
        int curLvl = Math.min(maxLvl, 1 + (xp / 100));
        int inLvlXp = xp % 100;

        LinearLayout col = new LinearLayout(mActivity);
        col.setOrientation(LinearLayout.VERTICAL);

        // Hero Banner
        LinearLayout hero = new LinearLayout(mActivity);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(12), dp(8), dp(12), dp(8));
        hero.setBackground(glassBox(Color.parseColor("#C2101A16"), Color.parseColor("#551ED760"), dp(12), 1));
        TextView crest = makeText("GP", 16, Color.parseColor("#04140A"), true);
        crest.setGravity(Gravity.CENTER);
        crest.setBackground(glassBox(Color.parseColor("#1ED760"), Color.parseColor("#88FFFFFF"), dp(10), 1));
        hero.addView(crest, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout hi = new LinearLayout(mActivity);
        hi.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams hilp = new LinearLayout.LayoutParams(0, -2, 1f);
        hilp.leftMargin = dp(10);
        hilp.rightMargin = dp(10);
        hi.addView(makeText("СЕЗОН 1 · НОЧНАЯ МОСКВА · " + (prem == 1 ? "PREMIUM" : "FREE"), 10, Color.parseColor("#86EFAC"), true));
        hi.addView(makeText("Уровень " + curLvl + " / " + maxLvl + "  ·  Главный приз: BMW M5 F90", 12, Color.WHITE, true));
        ProgressBar pb = new ProgressBar(mActivity, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(curLvl >= maxLvl ? 100 : inLvlXp);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(-1, dp(5));
        pblp.topMargin = dp(4);
        hi.addView(pb, pblp);
        hero.addView(hi, hilp);

        hero.addView(makeBtn("Забрать всё", false, false, () -> sendAction("gp_claim_all", null)), wrapBtnLp(0));
        if (prem == 0) {
            hero.addView(makeBtn("Premium " + premCost + " GC", true, false, () -> sendAction("gp_buy", null)), wrapBtnLp(6));
        }
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, dp(64));
        hlp.bottomMargin = dp(6);
        col.addView(hero, hlp);

        // Horizontal 1..15 dual track
        HorizontalScrollView hsv = new HorizontalScrollView(mActivity);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout track = new LinearLayout(mActivity);
        track.setOrientation(LinearLayout.HORIZONTAL);
        JSONArray levels = mState.optJSONArray("levels");
        for (int i = 0; levels != null && i < levels.length(); i++) {
            JSONObject lv = levels.optJSONObject(i);
            int l = lv.optInt("l", i + 1);
            int bit = 1 << (l - 1);
            boolean unlocked = l <= curLvl;
            boolean fDone = (freeMask & bit) != 0;
            boolean pDone = (premMask & bit) != 0;
            LinearLayout card = new LinearLayout(mActivity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(6), dp(5), dp(6), dp(5));
            card.setBackground(glassBox(Color.parseColor(unlocked ? "#BD131E1A" : "#9E101519"),
                    unlocked ? Color.parseColor("#551ED760") : Color.parseColor("#1FFFFFFF"), dp(10), 1));
            TextView lt = makeText("LVL " + l, 9, unlocked ? Color.parseColor("#1ED760") : Color.parseColor("#94A3B8"), true);
            lt.setGravity(Gravity.CENTER);
            card.addView(lt);
            card.addView(makeGpTile("FREE", lv.optString("f", ""), unlocked, fDone, true, () -> sendGpClaim(l, 0)));
            View gap = new View(mActivity);
            card.addView(gap, new LinearLayout.LayoutParams(1, dp(4)));
            card.addView(makeGpTile("PREM", lv.optString("p", ""), unlocked && prem == 1, pDone, false, () -> sendGpClaim(l, 1)));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(92), -1);
            if (i > 0) clp.leftMargin = dp(6);
            track.addView(card, clp);
        }
        hsv.addView(track);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(-1, 0, 1.15f);
        hsvLp.bottomMargin = dp(6);
        col.addView(hsv, hsvLp);

        // Bottom strip: Daily Quests / GP-Market
        LinearLayout botTabs = new LinearLayout(mActivity);
        botTabs.setGravity(Gravity.CENTER_VERTICAL);
        botTabs.addView(makeBtn("Задания дня", mGpBottomTab == 0, false, () -> { mGpBottomTab = 0; renderCurrent(); }), wrapBtnLp(0));
        botTabs.addView(makeBtn("GP-маркет", mGpBottomTab == 1, false, () -> { mGpBottomTab = 1; renderCurrent(); }), wrapBtnLp(6));
        col.addView(botTabs, new LinearLayout.LayoutParams(-1, dp(30)));

        LinearLayout botRow = new LinearLayout(mActivity);
        botRow.setOrientation(LinearLayout.HORIZONTAL);
        if (mGpBottomTab == 0) {
            JSONArray qs = mState.optJSONArray("quests");
            for (int i = 0; qs != null && i < qs.length(); i++) {
                JSONObject q = qs.optJSONObject(i);
                int qid = q.optInt("id", i + 1);
                boolean ready = (qMask & (1 << (qid + 3))) != 0;
                boolean claimed = (qMask & (1 << (qid - 1))) != 0;
                LinearLayout qc = makeGlassCard();
                qc.setPadding(dp(8), dp(6), dp(8), dp(6));
                qc.addView(makeText(q.optString("t", ""), 9.5f, Color.WHITE, true));
                qc.addView(makeText("+" + q.optInt("xp", 0) + " XP · +" + q.optInt("c", 0) + " GP", 8.5f, Color.parseColor("#86EFAC"), false), new LinearLayout.LayoutParams(-1, 0, 1f));
                String lbl = claimed ? "Получено" : (ready ? "Забрать" : "Выполните");
                qc.addView(makeBtn(lbl, ready && !claimed, false, () -> {
                    try { JSONObject p = new JSONObject(); p.put("id", qid); sendAction("gp_quest_claim", p); } catch (Throwable ignored) {}
                }), new LinearLayout.LayoutParams(-1, dp(24)));
                LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (i > 0) qlp.leftMargin = dp(6);
                botRow.addView(qc, qlp);
            }
        } else {
            JSONArray sh = mState.optJSONArray("gpShop");
            for (int i = 0; sh != null && i < sh.length(); i++) {
                JSONObject s = sh.optJSONObject(i);
                final String sid = s.optString("id", "");
                LinearLayout sc = makeGlassCard();
                sc.setPadding(dp(8), dp(6), dp(8), dp(6));
                sc.addView(makeText(s.optString("n", ""), 9.5f, Color.WHITE, true));
                sc.addView(makeText(s.optInt("p", 0) + " GP монет", 9, Color.parseColor("#FACC15"), true), new LinearLayout.LayoutParams(-1, 0, 1f));
                sc.addView(makeBtn("Обменять", true, false, () -> {
                    try { JSONObject p = new JSONObject(); p.put("id", sid); sendAction("gp_shop_buy", p); } catch (Throwable ignored) {}
                }), new LinearLayout.LayoutParams(-1, dp(24)));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (i > 0) slp.leftMargin = dp(6);
                botRow.addView(sc, slp);
            }
        }
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, dp(76));
        brLp.topMargin = dp(5);
        col.addView(botRow, brLp);
        return col;
    }

    private View makeGpTile(String tag, String label, boolean canClaim, boolean claimed, boolean isFree, Runnable onTap) {
        LinearLayout box = new LinearLayout(mActivity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        int stroke = claimed ? Color.parseColor("#661ED760") : (isFree ? Color.parseColor("#24FFFFFF") : Color.parseColor("#55FACC15"));
        box.setBackground(glassBox(Color.parseColor(claimed ? "#8810241A" : "#B00B1115"), stroke, dp(7), 1));
        TextView t = makeText(label, 8.5f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        box.addView(t, new LinearLayout.LayoutParams(-1, 0, 1f));
        String bl = claimed ? "✓" : (canClaim ? "Взять" : tag);
        TextView b = makeText(bl, 7.5f, canClaim && !claimed ? Color.parseColor("#04140A") : Color.parseColor("#94A3B8"), true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(glassBox(canClaim && !claimed ? Color.parseColor("#1ED760") : Color.parseColor("#22FFFFFF"), 0, dp(5), 0));
        box.addView(b, new LinearLayout.LayoutParams(-1, dp(16)));
        if (canClaim && !claimed) box.setOnClickListener(v -> onTap.run());
        return box;
    }

    private void sendGpClaim(int lvl, int prem) {
        try {
            JSONObject p = new JSONObject();
            p.put("lvl", lvl);
            p.put("prem", prem);
            sendAction("gp_claim", p);
        } catch (Throwable ignored) {}
    }

    // ==================== CASES + ANIMATED ROULETTE ====================
    private View buildCasesBody() {
        JSONArray cases = mState.optJSONArray("cases");
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        for (int i = 0; cases != null && i < cases.length(); i++) {
            JSONObject c = cases.optJSONObject(i);
            final String cid = c.optString("id", "starter");
            LinearLayout card = makeGlassCard();
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setPadding(dp(10), dp(10), dp(10), dp(10));

            ImageView iv = new ImageView(mActivity);
            iv.setImageResource(caseDrawable(cid));
            card.addView(iv, new LinearLayout.LayoutParams(dp(104), dp(88)));
            card.addView(makeText(c.optString("n", "Кейс"), 12.5f, Color.WHITE, true));

            JSONArray drops = c.optJSONArray("drops");
            LinearLayout dList = new LinearLayout(mActivity);
            dList.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 0, 1f);
            dlp.topMargin = dp(6);
            dlp.bottomMargin = dp(6);
            if (drops != null) {
                for (int d = 0; d < Math.min(4, drops.length()); d++) {
                    JSONArray dr = drops.optJSONArray(drops.length() - 1 - d);
                    if (dr == null) continue;
                    LinearLayout line = new LinearLayout(mActivity);
                    line.addView(makeText(dr.optString(0, ""), 8.5f, rarityColor(dr.optString(2, "c")), true), new LinearLayout.LayoutParams(0, -2, 1f));
                    line.addView(makeText(dr.optInt(1, 0) + "%", 8.5f, Color.parseColor("#94A3B8"), false));
                    dList.addView(line);
                }
            }
            card.addView(dList, dlp);

            card.addView(makeBtn("Открыть · " + c.optInt("p", 50) + " GC", true, false, () -> openCaseModal(c)),
                    new LinearLayout.LayoutParams(-1, dp(34)));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) clp.leftMargin = dp(10);
            row.addView(card, clp);
        }
        return row;
    }

    private void openCaseModal(JSONObject caseObj) {
        if (mModalHost == null) return;
        cancelReel();
        mActiveCaseId = caseObj.optString("id", "starter");
        mCaseModalOpen = true;
        mCaseSpinning = false;
        mModalHost.removeAllViews();
        mModalHost.setVisibility(View.VISIBLE);
        mModalHost.setBackgroundColor(Color.parseColor("#D8060A0E"));
        mModalHost.setClickable(true);

        LinearLayout box = new LinearLayout(mActivity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        box.setBackground(glassBox(Color.parseColor("#F011181D"), Color.parseColor("#441ED760"), dp(16), 1));
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(dp(560), dp(290), Gravity.CENTER);

        LinearLayout hdr = new LinearLayout(mActivity);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.addView(makeText(caseObj.optString("n", "Кейс"), 15, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        hdr.addView(makeCloseCircle(() -> { if (!mCaseSpinning) closeCaseModal(); }), new LinearLayout.LayoutParams(dp(30), dp(30)));
        box.addView(hdr, new LinearLayout.LayoutParams(-1, dp(34)));

        // Roulette viewport with center marker
        FrameLayout vp = new FrameLayout(mActivity);
        vp.setBackground(glassBox(Color.parseColor("#CC070B0F"), Color.parseColor("#2AFFFFFF"), dp(12), 1));
        mReelScroll = new HorizontalScrollView(mActivity) {
            @Override public boolean onTouchEvent(android.view.MotionEvent ev) { return false; }
        };
        mReelScroll.setHorizontalScrollBarEnabled(false);
        mReelRow = new LinearLayout(mActivity);
        mReelRow.setOrientation(LinearLayout.HORIZONTAL);
        mReelRow.setGravity(Gravity.CENTER_VERTICAL);
        populateInitialReel(caseObj.optJSONArray("drops"));
        mReelScroll.addView(mReelRow);
        vp.addView(mReelScroll, new FrameLayout.LayoutParams(-1, -1));

        View marker = new View(mActivity);
        marker.setBackgroundColor(Color.parseColor("#1ED760"));
        vp.addView(marker, new FrameLayout.LayoutParams(dp(3), -1, Gravity.CENTER_HORIZONTAL));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, dp(104));
        vlp.topMargin = dp(10);
        vlp.bottomMargin = dp(10);
        box.addView(vp, vlp);

        mCaseStatusText = makeText("Выпавший приз автоматически сохраняется в /reward", 10.5f, Color.parseColor("#94A3B8"), true);
        mCaseStatusText.setGravity(Gravity.CENTER);
        box.addView(mCaseStatusText, new LinearLayout.LayoutParams(-1, dp(24)));

        LinearLayout btns = new LinearLayout(mActivity);
        btns.setGravity(Gravity.CENTER);
        mCaseSpinBtn = makeBtn("Крутить · " + caseObj.optInt("p", 50) + " GC", true, false, () -> {
            if (mCaseSpinning) return;
            mCaseSpinning = true;
            mCaseSpinBtn.setAlpha(0.55f);
            mCaseStatusText.setText("Ожидание результата от сервера...");
            try { JSONObject p = new JSONObject(); p.put("id", mActiveCaseId); sendAction("case_open", p); } catch (Throwable ignored) {}
        });
        btns.addView(mCaseSpinBtn, new LinearLayout.LayoutParams(dp(190), dp(36)));
        btns.addView(makeBtn("Открыть /reward", false, false, () -> {
            if (!mCaseSpinning) { closeCaseModal(); requestMode("reward"); }
        }), wrapBtnLp(10));
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(-1, dp(42));
        btLp.topMargin = dp(8);
        box.addView(btns, btLp);

        mModalHost.addView(box, blp);
        mModalHost.bringToFront();
    }

    private void populateInitialReel(JSONArray drops) {
        if (mReelRow == null || drops == null) return;
        mReelRow.removeAllViews();
        int itemW = dp(96);
        for (int i = 0; i < 12; i++) {
            JSONArray dr = drops.optJSONArray(i % drops.length());
            if (dr == null) continue;
            mReelRow.addView(makeReelCard(dr.optString(0, ""), dr.optString(2, "c")), new LinearLayout.LayoutParams(itemW, dp(84)));
        }
    }

    private void handleCaseResult(JSONObject res) {
        if (mState != null) {
            try {
                mState.put("gc", res.optInt("gc", mState.optInt("gc", 0)));
                mState.put("rewardCount", res.optInt("rewardCount", mState.optInt("rewardCount", 0)));
            } catch (Throwable ignored) {}
        }
        String cid = res.optString("caseId", mActiveCaseId);
        final String winLabel = res.optString("winLabel", "Приз");
        final String rarity = res.optString("rarity", "common");
        JSONArray drops = findDropsForCase(cid);

        if (!mCaseModalOpen || mReelRow == null || mReelScroll == null) {
            showToast("Выигрыш: " + winLabel + " (в /reward)", false);
            return;
        }
        mReelRow.removeAllViews();
        int count = 36;
        int winPos = 29;
        int cardW = dp(96);
        int gap = dp(6);
        int step = cardW + gap;
        for (int i = 0; i < count; i++) {
            String lbl = winLabel;
            String rar = (rarity != null && !rarity.isEmpty()) ? rarity.substring(0, 1) : "c";
            if (i != winPos && drops != null && drops.length() > 0) {
                JSONArray dr = drops.optJSONArray(mRng.nextInt(drops.length()));
                if (dr != null) { lbl = dr.optString(0, ""); rar = dr.optString(2, "c"); }
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cardW, dp(84));
            if (i > 0) lp.leftMargin = gap;
            mReelRow.addView(makeReelCard(lbl, rar), lp);
        }
        mReelScroll.scrollTo(0, 0);
        mReelScroll.post(() -> {
            int vpW = mReelScroll.getWidth();
            int targetX = Math.max(0, winPos * step + cardW / 2 - vpW / 2);
            cancelReel();
            mReelAnim = ValueAnimator.ofInt(0, targetX);
            mReelAnim.setDuration(3200);
            mReelAnim.setInterpolator(new DecelerateInterpolator(2.8f));
            mReelAnim.addUpdateListener(a -> {
                if (mReelScroll != null) mReelScroll.scrollTo((int) a.getAnimatedValue(), 0);
            });
            mReelAnim.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    mCaseSpinning = false;
                    if (mCaseSpinBtn != null) mCaseSpinBtn.setAlpha(1f);
                    if (mCaseStatusText != null) {
                        mCaseStatusText.setText("Выпало: " + winLabel + " — отправлено в /reward!");
                        mCaseStatusText.setTextColor(rarityColor(rarity));
                    }
                    renderCurrent();
                }
            });
            mReelAnim.start();
        });
    }

    private JSONArray findDropsForCase(String cid) {
        JSONObject src = mLastCasesState != null ? mLastCasesState : mState;
        if (src == null) return null;
        JSONArray arr = src.optJSONArray("cases");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject c = arr.optJSONObject(i);
            if (c != null && cid.equals(c.optString("id", ""))) return c.optJSONArray("drops");
        }
        return null;
    }

    private View makeReelCard(String label, String rar) {
        int col = rarityColor(rar);
        LinearLayout c = new LinearLayout(mActivity);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(6), dp(6), dp(6), dp(6));
        c.setBackground(glassBox(Color.parseColor("#CC111920"), col, dp(10), 1));
        TextView t = makeText(label, 9.5f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        c.addView(t);
        return c;
    }

    private void closeCaseModal() {
        cancelReel();
        mCaseModalOpen = false;
        mCaseSpinning = false;
        if (mModalHost != null) {
            mModalHost.removeAllViews();
            mModalHost.setVisibility(View.GONE);
        }
    }

    private void cancelReel() {
        if (mReelAnim != null) { mReelAnim.cancel(); mReelAnim = null; }
    }

    // ==================== /REWARD INBOX ====================
    private View buildRewardsBody() {
        LinearLayout col = new LinearLayout(mActivity);
        col.setOrientation(LinearLayout.VERTICAL);
        JSONArray list = mState.optJSONArray("rewards");
        int cnt = list != null ? list.length() : 0;

        LinearLayout top = new LinearLayout(mActivity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(makeText("Незабранные награды (" + cnt + ")", 13, Color.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1f));
        if (cnt > 0) top.addView(makeBtn("Забрать всё", true, false, () -> sendAction("reward_claim_all", null)), wrapBtnLp(0));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, dp(36));
        tlp.bottomMargin = dp(8);
        col.addView(top, tlp);

        if (cnt == 0) {
            TextView empty = makeText("Список пуст. Выигрыши с кейсов, доната и Green Pass появятся здесь.", 11, Color.parseColor("#94A3B8"), false);
            empty.setGravity(Gravity.CENTER);
            col.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1f));
            return col;
        }
        ScrollView sc = new ScrollView(mActivity);
        LinearLayout rows = new LinearLayout(mActivity);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < cnt; i++) {
            JSONObject r = list.optJSONObject(i);
            final int rid = r.optInt("id", 0);
            LinearLayout card = new LinearLayout(mActivity);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(12), dp(8), dp(12), dp(8));
            card.setBackground(glassBox(Color.parseColor("#BA121A1F"), Color.parseColor("#2A1ED760"), dp(12), 1));
            ImageView ic = new ImageView(mActivity);
            ic.setImageResource(rewardIcon(r.optString("k", "")));
            card.addView(ic, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout info = new LinearLayout(mActivity);
            info.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -2, 1f);
            ilp.leftMargin = dp(10);
            info.addView(makeText(r.optString("t", "Награда"), 11.5f, Color.WHITE, true));
            info.addView(makeText("Источник: " + r.optString("src", "Сервер"), 9, Color.parseColor("#86EFAC"), false));
            card.addView(info, ilp);
            card.addView(makeBtn("Забрать", true, false, () -> {
                try { JSONObject p = new JSONObject(); p.put("id", rid); sendAction("reward_claim", p); } catch (Throwable ignored) {}
            }), wrapBtnLp(0));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(54));
            if (i > 0) clp.topMargin = dp(6);
            rows.addView(card, clp);
        }
        sc.addView(rows);
        col.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    // ==================== SCREEN 3: 24/7 SHOP ====================
    private View buildShop247Screen() {
        JSONObject biz = mState.optJSONObject("biz");
        int stock = biz != null ? biz.optInt("stock", 0) : 0;
        JSONArray items = biz != null ? biz.optJSONArray("items") : null;

        LinearLayout outer = new LinearLayout(mActivity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout hdr = new LinearLayout(mActivity);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ic = new ImageView(mActivity);
        ic.setImageResource(R.drawable.gc_tab_shop);
        hdr.addView(ic, new LinearLayout.LayoutParams(dp(30), dp(30)));
        TextView title = makeText("  Магазин 24/7", 15, Color.WHITE, true);
        hdr.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        hdr.addView(makePill("Склад: " + stock, Color.parseColor("#94A3B8")), wrapBtnLp(0));
        hdr.addView(makePill("₽ " + fmt(mState.optInt("cash", 0)), Color.parseColor("#1ED760")), wrapBtnLp(6));
        View g = new View(mActivity);
        hdr.addView(g, new LinearLayout.LayoutParams(dp(8), 1));
        hdr.addView(makeCloseCircle(this::hideAndNotify), new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, dp(42));
        hlp.bottomMargin = dp(10);
        outer.addView(hdr, hlp);

        ScrollView sc = new ScrollView(mActivity);
        sc.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(mActivity);
        grid.setOrientation(LinearLayout.VERTICAL);
        int cols = 5;
        int n = items != null ? items.length() : 0;
        for (int r = 0; r < (n + cols - 1) / cols; r++) {
            LinearLayout row = new LinearLayout(mActivity);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, dp(136));
            if (r > 0) rlp.topMargin = dp(8);
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                if (idx >= n) { row.addView(new View(mActivity), new LinearLayout.LayoutParams(0, 1, 1f)); continue; }
                JSONObject it = items.optJSONObject(idx);
                final int itemId = it.optInt("id", 0);
                final int maxQ = Math.max(1, it.optInt("max", 1));
                final int price = it.optInt("p", 0);
                int curQ = mShopQty.containsKey(itemId) ? mShopQty.get(itemId) : 1;
                if (curQ > maxQ) curQ = maxQ;

                LinearLayout card = makeGlassCard();
                card.setGravity(Gravity.CENTER_HORIZONTAL);
                card.setPadding(dp(8), dp(8), dp(8), dp(8));
                ImageView iv = new ImageView(mActivity);
                iv.setImageResource(itemIcon(itemId));
                card.addView(iv, new LinearLayout.LayoutParams(dp(30), dp(30)));
                TextView nm = makeText(it.optString("n", ""), 9.5f, Color.WHITE, true);
                nm.setGravity(Gravity.CENTER);
                nm.setMaxLines(1);
                card.addView(nm);
                TextView ds = makeText(it.optString("d", ""), 8, Color.parseColor("#94A3B8"), false);
                ds.setGravity(Gravity.CENTER);
                card.addView(ds, new LinearLayout.LayoutParams(-1, 0, 1f));

                final int fq = curQ;
                LinearLayout qRow = new LinearLayout(mActivity);
                qRow.setGravity(Gravity.CENTER);
                qRow.addView(makeBtn("-", false, false, () -> { mShopQty.put(itemId, Math.max(1, fq - 1)); renderCurrent(); }), new LinearLayout.LayoutParams(dp(24), dp(22)));
                TextView qTxt = makeText(" " + fq + " ", 10, Color.WHITE, true);
                qRow.addView(qTxt);
                qRow.addView(makeBtn("+", false, false, () -> { mShopQty.put(itemId, Math.min(maxQ, fq + 1)); renderCurrent(); }), new LinearLayout.LayoutParams(dp(24), dp(22)));
                card.addView(qRow, new LinearLayout.LayoutParams(-1, dp(24)));

                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(-1, dp(26));
                bLp.topMargin = dp(4);
                card.addView(makeBtn(fmt(price * fq) + " ₽", true, false, () -> {
                    try { JSONObject p = new JSONObject(); p.put("item", itemId); p.put("qty", fq); sendAction("shop_buy", p); } catch (Throwable ignored) {}
                }), bLp);

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) clp.leftMargin = dp(8);
                row.addView(card, clp);
            }
            grid.addView(row, rlp);
        }
        sc.addView(grid);
        outer.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1f));
        return outer;
    }

    // ==================== UI BUILDERS ====================
    private interface CardFactory { View create(JSONObject obj, int idx); }

    private View makeCardGrid(JSONArray arr, int cols, CardFactory factory) {
        LinearLayout grid = new LinearLayout(mActivity);
        grid.setOrientation(LinearLayout.VERTICAL);
        int n = arr != null ? arr.length() : 0;
        for (int r = 0; r < (n + cols - 1) / cols; r++) {
            LinearLayout row = new LinearLayout(mActivity);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, dp(148));
            if (r > 0) rlp.topMargin = dp(10);
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) clp.leftMargin = dp(10);
                if (idx >= n) { row.addView(new View(mActivity), clp); continue; }
                row.addView(factory.create(arr.optJSONObject(idx), idx), clp);
            }
            grid.addView(row, rlp);
        }
        return grid;
    }

    private View makeDonateCard(int iconRes, String title, String desc, String price, String btn, Runnable onClick) {
        LinearLayout card = makeGlassCard();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView iv = new ImageView(mActivity);
        iv.setImageResource(iconRes);
        card.addView(iv, new LinearLayout.LayoutParams(dp(42), dp(36)));
        TextView t = makeText(title, 11.5f, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        card.addView(t);
        TextView d = makeText(desc, 9, Color.parseColor("#94A3B8"), false);
        d.setGravity(Gravity.CENTER);
        d.setMaxLines(2);
        card.addView(d, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView p = makeText(price, 11, Color.parseColor("#1ED760"), true);
        card.addView(p);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(30));
        blp.topMargin = dp(4);
        card.addView(makeBtn(btn, true, false, onClick), blp);
        return card;
    }

    private View makeRailBtn(int iconRes, String label, boolean active, int badge, Runnable onClick) {
        FrameLayout wrap = new FrameLayout(mActivity);
        LinearLayout inner = new LinearLayout(mActivity);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setBackground(glassBox(active ? Color.parseColor("#2A1ED760") : Color.TRANSPARENT,
                active ? Color.parseColor("#881ED760") : 0, dp(10), 1));
        ImageView iv = new ImageView(mActivity);
        iv.setImageResource(iconRes);
        iv.setAlpha(active ? 1f : 0.72f);
        inner.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
        inner.addView(makeText(label, 7.5f, active ? Color.parseColor("#1ED760") : Color.parseColor("#94A3B8"), true));
        wrap.addView(inner, new FrameLayout.LayoutParams(dp(46), dp(42), Gravity.CENTER));
        if (badge > 0) {
            TextView b = makeText(String.valueOf(Math.min(badge, 99)), 7.5f, Color.parseColor("#04140A"), true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(glassBox(Color.parseColor("#1ED760"), 0, dp(9), 0));
            wrap.addView(b, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.TOP | Gravity.END));
        }
        wrap.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(44));
        lp.bottomMargin = dp(4);
        wrap.setLayoutParams(lp);
        return wrap;
    }

    private View makeEquipSlot(String label, int iconRes, String state, boolean active, Runnable onClick) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        b.setBackground(glassBox(Color.parseColor(active ? "#AA13241D" : "#990D1317"),
                active ? Color.parseColor("#661ED760") : Color.parseColor("#24FFFFFF"), dp(10), 1));
        b.addView(makeText(label, 8, Color.parseColor("#94A3B8"), true));
        if (iconRes != 0) {
            ImageView iv = new ImageView(mActivity);
            iv.setImageResource(iconRes);
            b.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));
        }
        b.addView(makeText(state, 8, active ? Color.parseColor("#1ED760") : Color.parseColor("#64748B"), true));
        b.setOnClickListener(v -> onClick.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(66)));
        return b;
    }

    private View makeWeaponSlot(String label, int wid, String name, int ammo) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        b.setBackground(glassBox(Color.parseColor(wid > 0 ? "#AA131F25" : "#990D1317"),
                wid > 0 ? Color.parseColor("#5538BDF8") : Color.parseColor("#20FFFFFF"), dp(10), 1));
        LinearLayout top = new LinearLayout(mActivity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(makeText(label, 7.5f, Color.parseColor("#94A3B8"), true), new LinearLayout.LayoutParams(0, -2, 1f));
        if (wid > 0 && ammo > 0) top.addView(makeText(ammo + " п.", 8, Color.parseColor("#38BDF8"), true));
        b.addView(top, new LinearLayout.LayoutParams(-1, -2));
        if (wid > 0) {
            ImageView iv = new ImageView(mActivity);
            iv.setImageResource(weaponIcon(wid));
            b.addView(iv, new LinearLayout.LayoutParams(dp(56), dp(22)));
        }
        TextView n = makeText(name, 7.5f, wid > 0 ? Color.WHITE : Color.parseColor("#64748B"), true);
        n.setMaxLines(1);
        n.setEllipsize(TextUtils.TruncateAt.END);
        b.addView(n);
        return b;
    }

    private View makeInvCell(int slot, int id, int qty, String name, boolean selected) {
        FrameLayout cell = new FrameLayout(mActivity);
        cell.setBackground(glassBox(
                Color.parseColor(selected ? "#CC162920" : (id > 0 ? "#B8141C21" : "#7A0C1115")),
                selected ? Color.parseColor("#1ED760") : (id > 0 ? Color.parseColor("#2DFFFFFF") : Color.parseColor("#16FFFFFF")),
                dp(10), 1));
        if (id > 0) {
            ImageView iv = new ImageView(mActivity);
            iv.setImageResource(itemIcon(id));
            cell.addView(iv, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
            TextView q = makeText("x" + qty, 8.5f, Color.WHITE, true);
            FrameLayout.LayoutParams qlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            qlp.rightMargin = dp(4);
            qlp.bottomMargin = dp(2);
            cell.addView(q, qlp);
            cell.setOnClickListener(v -> { mSelectedInvSlot = slot; renderCurrent(); });
        }
        return cell;
    }

    private View makeRoundAction(int iconRes, String title, Runnable onClick) {
        LinearLayout b = new LinearLayout(mActivity);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(8), dp(4), dp(10), dp(4));
        b.setBackground(glassBox(Color.parseColor("#B0151E24"), Color.parseColor("#2AFFFFFF"), dp(18), 1));
        ImageView iv = new ImageView(mActivity);
        iv.setImageResource(iconRes);
        b.addView(iv, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView t = makeText(" " + title, 9, Color.WHITE, true);
        b.addView(t);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private View makeVital(String lbl, int val, int color) {
        TextView t = makeText(lbl + " " + val, 8.5f, color, true);
        t.setPadding(dp(7), dp(4), dp(7), dp(4));
        t.setBackground(glassBox(Color.parseColor("#B00D1317"), Color.parseColor("#22FFFFFF"), dp(10), 1));
        return t;
    }

    private LinearLayout makeGlassCard() {
        LinearLayout c = new LinearLayout(mActivity);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        c.setBackground(glassBox(Color.parseColor("#BA11171C"), Color.parseColor("#24FFFFFF"), dp(13), 1));
        return c;
    }

    private View makeSegBtn(String label, boolean active, boolean gpAccent, Runnable onClick) {
        TextView tv = makeText(label, 10, active ? (gpAccent ? Color.parseColor("#04140A") : Color.WHITE) : Color.parseColor("#94A3B8"), true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), 0, dp(12), 0);
        int bg = active ? (gpAccent ? Color.parseColor("#1ED760") : Color.parseColor("#33FFFFFF")) : Color.TRANSPARENT;
        tv.setBackground(glassBox(bg, active && !gpAccent ? Color.parseColor("#44FFFFFF") : 0, dp(9), 1));
        tv.setOnClickListener(v -> onClick.run());
        tv.setLayoutParams(new LinearLayout.LayoutParams(-2, -1));
        return tv;
    }

    private TextView makePill(String text, int accent) {
        TextView tv = makeText(text, 10, accent, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        tv.setBackground(glassBox(Color.parseColor("#B00E1519"), Color.parseColor("#2BFFFFFF"), dp(14), 1));
        return tv;
    }

    private TextView makeBtn(String label, boolean primary, boolean danger, Runnable onClick) {
        TextView tv = makeText(label, 9.5f, primary ? Color.parseColor("#04140A") : (danger ? Color.parseColor("#FCA5A5") : Color.WHITE), true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        int fill = primary ? Color.parseColor("#1ED760") : (danger ? Color.parseColor("#44EF4444") : Color.parseColor("#26FFFFFF"));
        int stroke = primary ? Color.parseColor("#1ED760") : (danger ? Color.parseColor("#77EF4444") : Color.parseColor("#2AFFFFFF"));
        tv.setBackground(glassBox(fill, stroke, dp(8), 1));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private View makeCloseCircle(Runnable onClick) {
        TextView tv = makeText("✕", 12, Color.WHITE, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(glassBox(Color.parseColor("#33FFFFFF"), Color.parseColor("#33FFFFFF"), dp(18), 1));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private LinearLayout.LayoutParams wrapBtnLp(int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(30));
        lp.leftMargin = dp(leftDp);
        return lp;
    }

    private TextView makeText(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(mActivity);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? mFontBold : mFontMed);
        return tv;
    }

    private GradientDrawable glassBox(int fill, int stroke, int radiusPx, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radiusPx);
        if (stroke != 0 && strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
        return d;
    }

    private int caseDrawable(String cid) {
        if ("auto".equals(cid)) return R.drawable.gc_case_auto;
        if ("luxury".equals(cid)) return R.drawable.gc_case_luxury;
        if ("vip".equals(cid)) return R.drawable.gc_case_vip;
        return R.drawable.gc_case_starter;
    }

    private int rewardIcon(String kind) {
        if ("car".equals(kind)) return R.drawable.gc_tab_car;
        if ("vip".equals(kind)) return R.drawable.gc_hud_star_on;
        if ("weapon".equals(kind)) return R.drawable.weapon_30;
        if ("ammo".equals(kind)) return R.drawable.gc_hud_reload;
        if ("gc".equals(kind)) return R.drawable.gc_tab_donate;
        if ("money".equals(kind)) return R.drawable.gc_tab_bank;
        return R.drawable.gc_case_starter;
    }

    private int itemIcon(int id) {
        switch (id) {
            case 1: return R.drawable.gc_tab_phone;
            case 2: case 6: case 7: case 11: case 14: return R.drawable.gc_hud_burger;
            case 3: case 10: case 12: case 13: return R.drawable.gc_hud_heart;
            case 4: return R.drawable.ico_wrench;
            case 5: return R.drawable.gc_hud_shield;
            case 8: return R.drawable.gc_tab_profile;
            case 9: return R.drawable.gc_tab_bag;
            case 15: case 16: case 17: case 18: case 19: case 20: case 21: case 22: case 23: return R.drawable.gc_hud_star_on;
            case 24: return R.drawable.gc_tab_car;
            case 25: case 26: case 27: return R.drawable.gc_hud_reload;
            default: return R.drawable.gc_tab_bag;
        }
    }

    private int weaponIcon(int wid) {
        int res = mActivity.getResources().getIdentifier("weapon_" + wid, "drawable", mActivity.getPackageName());
        return res != 0 ? res : R.drawable.weapon_0;
    }

    private int rarityColor(String r) {
        if (r == null) return Color.parseColor("#94A3B8");
        if (r.startsWith("l")) return Color.parseColor("#FACC15");
        if (r.startsWith("e")) return Color.parseColor("#A78BFA");
        if (r.startsWith("r")) return Color.parseColor("#38BDF8");
        return Color.parseColor("#94A3B8");
    }

    private String fmt(int n) { return mFmt.format(n); }
    private int dp(int v) { return Math.round(v * mActivity.getResources().getDisplayMetrics().density); }

    private static Typeface safeFont(Activity a, int resId, Typeface fallback) {
        try {
            Typeface tf = ResourcesCompat.getFont(a, resId);
            return tf != null ? tf : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }
}
