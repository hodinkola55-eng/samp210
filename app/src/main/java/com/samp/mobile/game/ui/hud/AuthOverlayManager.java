package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.samp.mobile.R;

import java.util.Locale;

public class AuthOverlayManager {

    public interface Callbacks {
        void onSubmitLogin(String password);
        void onSubmitRegister(String password, String email, String promo, int gender, int skinId);
        void onSubmitSpawn(int spawnType); // 0=station, 1=last exit, 2=house/apt
        void onPreviewSkin(int gender, int skinId, float deltaYaw);
        void onVisibilityChanged(boolean visible);
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final FrameLayout mRoot;
    private final FrameLayout mBackdrop;
    private final View mRegScrim;
    private final TextView mStepSubtitle;
    private final TextView mNickChip;

    private final LinearLayout mLoginPanel;
    private final int mRegBaseBottomPad;
    private final TextView mLoginNickTitle;
    private final EditText mLoginPass;
    private final ImageView mLoginEye;
    private final TextView mLoginError;

    private final LinearLayout mRegPanel;
    private final EditText mRegPass;
    private final EditText mRegPass2;
    private final ImageView mRegEye;
    private final EditText mRegEmail;
    private final EditText mRegPromo;
    private final TextView mGenderM;
    private final TextView mGenderF;
    private final TextView mRegError;
    private final TextView mSkinIdText;
    private final FrameLayout mSkinTouchArea;

    private final LinearLayout mSpawnPanel;
    private final TextView mSpawnError;
    private final LinearLayout mCardStation;
    private final LinearLayout mCardLast;
    private final ImageView mLastIcon;
    private final TextView mLastBadge;
    private final TextView mLastTitle;
    private final TextView mLastSub;
    private final LinearLayout mCardHome;
    private final ImageView mHomeIcon;
    private final TextView mHomeBadge;
    private final TextView mHomeTitle;
    private final TextView mHomeSub;
    private final TextView mSpawnSummary;

    private boolean mVisible = false;
    private String mMode = "hide";
    private boolean mLoginPassShown = false;
    private boolean mRegPassShown = false;

    private int[] mSkinsM = new int[]{78, 135, 230, 19};
    private int[] mSkinsF = new int[]{12, 56, 193, 211};
    private int mGender = 0; // 0=M, 1=F
    private int mSkinIdx = 0;
    private float mLastTouchX = 0f;

    private boolean mHasLastSpawn = false;
    private boolean mLastExpired = false;
    private long mLastExpireAtMs = 0L;
    private String mLastDesc = "";
    private boolean mHasHome = false;
    private String mHomeDesc = "";
    private int mSelectedSpawn = 0; // 0=station, 1=last, 2=home

    private final Handler mTimerHandler = new Handler(Looper.getMainLooper());
    private final Runnable mLastTtlTick = new Runnable() {
        @Override
        public void run() {
            if (!mVisible || !"spawn".equals(mMode) || mLastExpireAtMs <= 0L) return;
            long remSec = (mLastExpireAtMs - SystemClock.elapsedRealtime() + 999L) / 1000L;
            if (remSec <= 0L) {
                mLastExpireAtMs = 0L;
                mHasLastSpawn = false;
                mLastExpired = true;
                if (mSelectedSpawn == 1) mSelectedSpawn = 0;
                renderSpawnCards();
                return;
            }
            renderSpawnCards();
            mTimerHandler.postDelayed(this, 1000L);
        }
    };

    public AuthOverlayManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;

        mRoot = (FrameLayout) activity.getLayoutInflater().inflate(R.layout.auth_overlay, null);
        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));

        mBackdrop = mRoot.findViewById(R.id.auth_backdrop);
        mRegScrim = mRoot.findViewById(R.id.auth_reg_scrim);
        mStepSubtitle = mRoot.findViewById(R.id.auth_step_subtitle);
        mNickChip = mRoot.findViewById(R.id.auth_nick_chip);

        mLoginPanel = mRoot.findViewById(R.id.auth_login_panel);
        mLoginNickTitle = mRoot.findViewById(R.id.login_nick_title);
        mLoginPass = mRoot.findViewById(R.id.login_password_input);
        mLoginEye = mRoot.findViewById(R.id.login_eye_btn);
        mLoginError = mRoot.findViewById(R.id.login_error_text);
        Button loginSubmit = mRoot.findViewById(R.id.login_submit_btn);

        mRegPanel = mRoot.findViewById(R.id.auth_reg_panel);
        mRegBaseBottomPad = mRegPanel.getPaddingBottom();
        mRegPass = mRoot.findViewById(R.id.reg_password_input);
        mRegPass2 = mRoot.findViewById(R.id.reg_password2_input);
        mRegEye = mRoot.findViewById(R.id.reg_eye_btn);
        mRegEmail = mRoot.findViewById(R.id.reg_email_input);
        mRegPromo = mRoot.findViewById(R.id.reg_promo_input);
        mGenderM = mRoot.findViewById(R.id.reg_gender_m);
        mGenderF = mRoot.findViewById(R.id.reg_gender_f);
        mRegError = mRoot.findViewById(R.id.reg_error_text);
        mSkinIdText = mRoot.findViewById(R.id.reg_skin_id_text);
        mSkinTouchArea = mRoot.findViewById(R.id.reg_skin_touch_area);
        TextView skinPrev = mRoot.findViewById(R.id.reg_skin_prev);
        TextView skinNext = mRoot.findViewById(R.id.reg_skin_next);
        Button regSubmit = mRoot.findViewById(R.id.reg_submit_btn);

        mSpawnPanel = mRoot.findViewById(R.id.auth_spawn_panel);
        mSpawnError = mRoot.findViewById(R.id.spawn_error_text);
        mCardStation = mRoot.findViewById(R.id.spawn_card_station);
        mCardLast = mRoot.findViewById(R.id.spawn_card_last);
        mLastIcon = mRoot.findViewById(R.id.spawn_last_icon);
        mLastBadge = mRoot.findViewById(R.id.spawn_last_badge);
        mLastTitle = mRoot.findViewById(R.id.spawn_last_title);
        mLastSub = mRoot.findViewById(R.id.spawn_last_sub);
        mCardHome = mRoot.findViewById(R.id.spawn_card_home);
        mHomeIcon = mRoot.findViewById(R.id.spawn_home_icon);
        mHomeBadge = mRoot.findViewById(R.id.spawn_home_badge);
        mHomeTitle = mRoot.findViewById(R.id.spawn_home_title);
        mHomeSub = mRoot.findViewById(R.id.spawn_home_sub);
        mSpawnSummary = mRoot.findViewById(R.id.spawn_summary_text);
        Button spawnSubmit = mRoot.findViewById(R.id.spawn_submit_btn);

        mLoginEye.setOnClickListener(v -> {
            mLoginPassShown = !mLoginPassShown;
            setPasswordVisible(mLoginPass, mLoginPassShown);
        });

        loginSubmit.setOnClickListener(v -> {
            String pwd = mLoginPass.getText().toString();
            if (pwd.isEmpty()) {
                showError("Введите пароль");
                return;
            }
            hideKeyboard();
            setErrorText(mLoginError, "");
            if (mCallbacks != null) mCallbacks.onSubmitLogin(pwd);
        });

        mRegEye.setOnClickListener(v -> {
            mRegPassShown = !mRegPassShown;
            setPasswordVisible(mRegPass, mRegPassShown);
            setPasswordVisible(mRegPass2, mRegPassShown);
        });

        mGenderM.setOnClickListener(v -> selectGender(0));
        mGenderF.setOnClickListener(v -> selectGender(1));
        skinPrev.setOnClickListener(v -> shiftSkin(-1));
        skinNext.setOnClickListener(v -> shiftSkin(1));

        // Swipe horizontally on the transparent right side to spin the real 3D CRMP ped skin
        mSkinTouchArea.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                mLastTouchX = ev.getX();
                return true;
            } else if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - mLastTouchX;
                mLastTouchX = ev.getX();
                if (mCallbacks != null && Math.abs(dx) > 0.5f) {
                    mCallbacks.onPreviewSkin(mGender, getCurrentSkinId(), dx * 0.65f);
                }
                return true;
            }
            return false;
        });

        regSubmit.setOnClickListener(v -> {
            String p1 = mRegPass.getText().toString();
            String p2 = mRegPass2.getText().toString();
            if (p1.length() < 6) {
                showError("Пароль минимум 6 символов");
                return;
            }
            if (!p1.equals(p2)) {
                showError("Пароли не совпадают");
                return;
            }
            hideKeyboard();
            setErrorText(mRegError, "");
            if (mCallbacks != null) {
                mCallbacks.onSubmitRegister(
                        p1,
                        mRegEmail.getText().toString().trim(),
                        mRegPromo.getText().toString().trim(),
                        mGender,
                        getCurrentSkinId()
                );
            }
        });

        mCardStation.setOnClickListener(v -> selectSpawn(0));
        mCardLast.setOnClickListener(v -> {
            if (!mHasLastSpawn) {
                showError(mLastExpired ? "Время последней точки выхода истекло" : "Ещё нет точки выхода");
                return;
            }
            setErrorText(mSpawnError, "");
            selectSpawn(1);
        });
        mCardHome.setOnClickListener(v -> {
            if (!mHasHome) {
                showError("Нет недвижимости");
                return;
            }
            setErrorText(mSpawnError, "");
            selectSpawn(2);
        });
        spawnSubmit.setOnClickListener(v -> {
            if (mSelectedSpawn == 1 && !mHasLastSpawn) mSelectedSpawn = 0;
            if (mSelectedSpawn == 2 && !mHasHome) mSelectedSpawn = 0;
            if (mCallbacks != null) mCallbacks.onSubmitSpawn(mSelectedSpawn);
        });
    }

    public boolean isVisible() {
        return mVisible;
    }

    public void showLogin(String nick, String error) {
        applyNick(nick);
        mMode = "login";
        mVisible = true;
        mRoot.setVisibility(View.VISIBLE);
        mRoot.bringToFront();
        mBackdrop.setVisibility(View.VISIBLE);
        mRegScrim.setVisibility(View.GONE);
        mLoginPanel.setVisibility(View.VISIBLE);
        mRegPanel.setVisibility(View.GONE);
        mSpawnPanel.setVisibility(View.GONE);
        mStepSubtitle.setText("АВТОРИЗАЦИЯ");
        setErrorText(mLoginError, error);
        if (mCallbacks != null) mCallbacks.onVisibilityChanged(true);
    }

    public void showRegister(String nick, int[] skinsM, int[] skinsF, int gender, int skinIdx, String error) {
        applyNick(nick);
        if (skinsM != null && skinsM.length > 0) mSkinsM = skinsM;
        if (skinsF != null && skinsF.length > 0) mSkinsF = skinsF;
        mGender = gender == 1 ? 1 : 0;
        mSkinIdx = Math.max(0, skinIdx);

        mMode = "reg";
        mVisible = true;
        mRoot.setVisibility(View.VISIBLE);
        mRoot.bringToFront();
        // Transparent right side lets real 3D ped skin from game cache render live!
        mBackdrop.setVisibility(View.GONE);
        mRegScrim.setVisibility(View.VISIBLE);
        mLoginPanel.setVisibility(View.GONE);
        mRegPanel.setVisibility(View.VISIBLE);
        mSpawnPanel.setVisibility(View.GONE);
        mStepSubtitle.setText("РЕГИСТРАЦИЯ · ВЫБОР СКИНА");
        setErrorText(mRegError, error);
        renderGenderAndSkin(true);
        if (mCallbacks != null) mCallbacks.onVisibilityChanged(true);
    }

    public void showSpawn(String nick, boolean hasLastSpawn, String lastDesc, boolean hasHome, String homeDesc, String error) {
        showSpawn(nick, hasLastSpawn, lastDesc, hasHome, homeDesc, error, -1);
    }

    public void showSpawn(String nick, boolean hasLastSpawn, String lastDesc, boolean hasHome, String homeDesc, String error, int lastTtlSec) {
        stopLastTimer();
        applyNick(nick);
        mLastExpired = (lastTtlSec == 0);
        mHasLastSpawn = hasLastSpawn && (lastTtlSec != 0);
        mLastExpireAtMs = (mHasLastSpawn && lastTtlSec > 0)
                ? (SystemClock.elapsedRealtime() + lastTtlSec * 1000L)
                : 0L;
        mLastDesc = lastDesc == null ? "" : lastDesc.trim();
        mHasHome = hasHome;
        mHomeDesc = homeDesc == null ? "" : homeDesc.trim();

        mMode = "spawn";
        mVisible = true;
        mRoot.setVisibility(View.VISIBLE);
        mRoot.bringToFront();
        mBackdrop.setVisibility(View.VISIBLE);
        mRegScrim.setVisibility(View.GONE);
        mLoginPanel.setVisibility(View.GONE);
        mRegPanel.setVisibility(View.GONE);
        mSpawnPanel.setVisibility(View.VISIBLE);
        mStepSubtitle.setText("ВЫБОР МЕСТА СПАВНА");
        setErrorText(mSpawnError, error);

        if (mSelectedSpawn == 1 && !mHasLastSpawn) mSelectedSpawn = 0;
        if (mSelectedSpawn == 2 && !mHasHome) mSelectedSpawn = 0;
        renderSpawnCards();
        if (mLastExpireAtMs > 0L) {
            mTimerHandler.postDelayed(mLastTtlTick, 1000L);
        }
        if (mCallbacks != null) mCallbacks.onVisibilityChanged(true);
    }

    private void stopLastTimer() {
        mTimerHandler.removeCallbacks(mLastTtlTick);
    }

    public void destroy() {
        stopLastTimer();
    }

    public void showError(String error) {
        if ("login".equals(mMode)) setErrorText(mLoginError, error);
        else if ("reg".equals(mMode)) setErrorText(mRegError, error);
        else if ("spawn".equals(mMode)) setErrorText(mSpawnError, error);
    }

    public void onHeightChanged(int height) {
        int kb = Math.max(0, height);
        mRegPanel.setPadding(
                mRegPanel.getPaddingLeft(),
                mRegPanel.getPaddingTop(),
                mRegPanel.getPaddingRight(),
                kb > 0 ? kb : mRegBaseBottomPad
        );
        if (kb > 0 && mRoot.getHeight() > 0) {
            float shift = Math.min(kb * 0.45f, mRoot.getHeight() * 0.26f);
            mLoginPanel.setTranslationY(-shift);
        } else {
            mLoginPanel.setTranslationY(0f);
        }
    }

    public void hide() {
        stopLastTimer();
        hideKeyboard();
        onHeightChanged(0);
        mMode = "hide";
        mVisible = false;
        mRoot.setVisibility(View.GONE);
        mLoginPanel.setVisibility(View.GONE);
        mRegPanel.setVisibility(View.GONE);
        mSpawnPanel.setVisibility(View.GONE);
        mBackdrop.setVisibility(View.GONE);
        mRegScrim.setVisibility(View.GONE);
        if (mCallbacks != null) mCallbacks.onVisibilityChanged(false);
    }

    private void applyNick(String nick) {
        String clean = TextUtils.isEmpty(nick) ? "Игрок" : nick.trim();
        mNickChip.setText(clean);
        mLoginNickTitle.setText(clean);
    }

    private void selectGender(int g) {
        if (mGender == g) return;
        mGender = g;
        mSkinIdx = 0;
        renderGenderAndSkin(true);
    }

    private void shiftSkin(int delta) {
        int[] pool = getCurrentSkinPool();
        mSkinIdx = (mSkinIdx + delta + pool.length) % pool.length;
        renderGenderAndSkin(true);
    }

    private int[] getCurrentSkinPool() {
        int[] p = (mGender == 1) ? mSkinsF : mSkinsM;
        return (p != null && p.length > 0) ? p : new int[]{78};
    }

    private int getCurrentSkinId() {
        int[] pool = getCurrentSkinPool();
        int idx = ((mSkinIdx % pool.length) + pool.length) % pool.length;
        return pool[idx];
    }

    private void renderGenderAndSkin(boolean notifyNative) {
        boolean isM = (mGender == 0);
        mGenderM.setBackgroundResource(isM ? R.drawable.gc_auth_pill_green : R.drawable.gc_auth_pill_muted);
        mGenderM.setTextColor(Color.parseColor(isM ? "#FF82F0B1" : "#B8C8D8"));
        mGenderF.setBackgroundResource(!isM ? R.drawable.gc_auth_pill_green : R.drawable.gc_auth_pill_muted);
        mGenderF.setTextColor(Color.parseColor(!isM ? "#FF82F0B1" : "#B8C8D8"));

        int skinId = getCurrentSkinId();
        mSkinIdText.setText("СКИН #" + skinId);
        if (notifyNative && mCallbacks != null) {
            mCallbacks.onPreviewSkin(mGender, skinId, 0f);
        }
    }

    private void selectSpawn(int type) {
        mSelectedSpawn = type;
        renderSpawnCards();
    }

    private void renderSpawnCards() {
        // 1. Вокзал — всегда активна
        mCardStation.setBackgroundResource(mSelectedSpawn == 0
                ? R.drawable.gc_spawn_card_station_sel
                : R.drawable.gc_spawn_card_station);

        // 2. Последнее место выхода — зелёный акцент ТОЛЬКО когда карточка выбрана;
        // если просто доступна — спокойная тёмная карточка без постоянного зелёного свечения.
        if (mHasLastSpawn) {
            boolean sel = (mSelectedSpawn == 1);
            mCardLast.setAlpha(1f);
            mCardLast.setBackgroundResource(sel
                    ? R.drawable.gc_spawn_card_last_sel
                    : R.drawable.gc_spawn_card_last);
            mLastIcon.setImageResource(R.drawable.ic_auth_pin);
            mLastIcon.setBackgroundResource(sel
                    ? R.drawable.gc_auth_pill_green
                    : R.drawable.gc_auth_pill_muted);

            String badge = sel ? "ВЫБРАНО" : "ДОСТУПНО";
            if (mLastExpireAtMs > 0L) {
                long rem = Math.max(0L, (mLastExpireAtMs - SystemClock.elapsedRealtime() + 999L) / 1000L);
                badge = String.format(Locale.US, "%02d:%02d", rem / 60L, rem % 60L);
            }
            mLastBadge.setText(badge);
            mLastBadge.setBackgroundResource(sel
                    ? R.drawable.gc_auth_pill_green
                    : R.drawable.gc_auth_pill_muted);
            mLastBadge.setTextColor(Color.parseColor(sel ? "#FF82F0B1" : "#FFDCE8F2"));
            mLastTitle.setTextColor(Color.WHITE);
            mLastSub.setText(TextUtils.isEmpty(mLastDesc) ? "Точка последнего выхода" : mLastDesc);
            mLastSub.setTextColor(Color.parseColor(sel ? "#FF82F0B1" : "#FFB8C8D8"));
        } else {
            mCardLast.setAlpha(0.55f);
            mCardLast.setBackgroundResource(R.drawable.gc_spawn_card_locked);
            mLastIcon.setImageResource(R.drawable.ic_auth_pin);
            mLastIcon.setBackgroundResource(R.drawable.gc_auth_pill_muted);
            mLastBadge.setText(mLastExpired ? "ИСТЕКЛО" : "НЕТ ТОЧКИ");
            mLastBadge.setBackgroundResource(R.drawable.gc_auth_pill_muted);
            mLastBadge.setTextColor(Color.parseColor("#FF9AA5B4"));
            mLastTitle.setTextColor(Color.parseColor("#FF9AA5B4"));
            mLastSub.setText(mLastExpired ? "Время выхода истекло" : "Ещё нет точки выхода");
            mLastSub.setTextColor(Color.parseColor("#FF8B99AA"));
        }

        // 3. Мой дом / квартира — золотистый акцент #FFD700 при hasHome == true, иначе замочек
        if (mHasHome) {
            mCardHome.setAlpha(1f);
            mCardHome.setBackgroundResource(mSelectedSpawn == 2
                    ? R.drawable.gc_spawn_card_home_sel
                    : R.drawable.gc_spawn_card_home);
            mHomeIcon.setImageResource(R.drawable.ic_auth_home);
            mHomeIcon.setBackgroundResource(R.drawable.gc_auth_pill_gold);
            mHomeBadge.setText("ВЛАДЕЛЕЦ");
            mHomeBadge.setBackgroundResource(R.drawable.gc_auth_pill_gold);
            mHomeBadge.setTextColor(Color.parseColor("#FFFFD700"));
            mHomeTitle.setTextColor(Color.WHITE);
            mHomeSub.setText(TextUtils.isEmpty(mHomeDesc) ? "Личный дом / квартира" : mHomeDesc);
            mHomeSub.setTextColor(Color.parseColor("#FFFFD700"));
        } else {
            mCardHome.setAlpha(0.55f);
            mCardHome.setBackgroundResource(R.drawable.gc_spawn_card_locked);
            mHomeIcon.setImageResource(R.drawable.ic_auth_lock);
            mHomeIcon.setBackgroundResource(R.drawable.gc_auth_pill_muted);
            mHomeBadge.setText("ЗАКРЫТО");
            mHomeBadge.setBackgroundResource(R.drawable.gc_auth_pill_muted);
            mHomeBadge.setTextColor(Color.parseColor("#FF9AA5B4"));
            mHomeTitle.setTextColor(Color.parseColor("#FF9AA5B4"));
            mHomeSub.setText("Нет недвижимости");
            mHomeSub.setTextColor(Color.parseColor("#FF8B99AA"));
        }

        String name = mSelectedSpawn == 1 ? "Последнее место выхода"
                : mSelectedSpawn == 2 ? "Мой дом / квартира" : "Вокзал";
        mSpawnSummary.setText("Выбрано: " + name);
    }

    private void setPasswordVisible(EditText et, boolean visible) {
        int sel = et.getSelectionEnd();
        et.setInputType(visible
                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
        if (sel >= 0 && sel <= et.getText().length()) et.setSelection(sel);
    }

    private void setErrorText(TextView tv, String msg) {
        if (TextUtils.isEmpty(msg)) {
            tv.setText("");
            tv.setVisibility(View.GONE);
        } else {
            tv.setText(msg);
            tv.setVisibility(View.VISIBLE);
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) mActivity.getSystemService(Context.INPUT_METHOD_SERVICE);
            View f = mActivity.getCurrentFocus();
            if (imm != null && f != null) {
                imm.hideSoftInputFromWindow(f.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {}
    }
}
