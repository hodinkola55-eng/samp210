package com.samp.mobile.game.ui.hud;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.samp.mobile.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class HudManager {
    public interface Callbacks {
        void onCycleWeapon();
        void onSetAim(boolean enabled);
        void onToggleEngine();
        void onToggleLights();
    }

    private final Activity mActivity;
    private final Callbacks mCallbacks;
    private final ConstraintLayout mRoot;

    private final LinearLayout mTopRight;
    private final TextView mOnlineVal;
    private final View mWeaponSlot;
    private final ImageView mWeaponIcon;
    private final TextView mWeaponAmmo;
    private final ProgressBar mHpBar;
    private final TextView mHpText;
    private final ProgressBar mArmourBar;
    private final TextView mArmourText;
    private final ProgressBar mHungerBar;
    private final TextView mHungerText;
    private final TextView mMoneyText;
    private final TextView mMoneyDelta;
    private final ImageView[] mStars = new ImageView[5];
    private final TextView mDateText;
    private final TextView mTimeText;

    private final FrameLayout mAimButton;
    private final ImageView mAimIcon;

    private final LinearLayout mSpeedoPanel;
    private final SpeedometerView mSpeedoArc;
    private final TextView mSpeedVal;
    private final TextView mGearBadge;
    private final TextView mMileageVal;
    private final ProgressBar mFuelBar;
    private final TextView mFuelText;
    private final ProgressBar mCarHpBar;
    private final TextView mCarHpText;
    private final TextView mIndEngine;
    private final FrameLayout mIndLights;
    private final ImageView mIndLightsIcon;
    private final FrameLayout mIndLock;
    private final ImageView mIndLockIcon;
    private final FrameLayout mIndBelt;
    private final ImageView mIndBeltIcon;

    private final Handler mClockHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat mDateFmt = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
    private final SimpleDateFormat mTimeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private ObjectAnimator mHpPulse;
    private boolean mVisible = false;
    private boolean mHasMoneyInit = false;
    private int mLastMoney = 0;
    private int mLastWeaponId = -1;
    private boolean mAimActive = false;
    private boolean mBeltOn = true;

    private final Runnable mClockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            mClockHandler.postDelayed(this, 15000L);
        }
    };

    private final Runnable mHideDeltaTask = new Runnable() {
        @Override
        public void run() {
            if (mMoneyDelta != null) {
                mMoneyDelta.setVisibility(View.INVISIBLE);
            }
        }
    };

    public HudManager(Activity activity, Callbacks callbacks) {
        mActivity = activity;
        mCallbacks = callbacks;

        mRoot = (ConstraintLayout) activity.getLayoutInflater().inflate(R.layout.hud_overlay, null);
        activity.addContentView(mRoot, new ConstraintLayout.LayoutParams(-1, -1));

        mTopRight = mRoot.findViewById(R.id.hud_top_right);
        mOnlineVal = mRoot.findViewById(R.id.hud_online_val);
        mWeaponSlot = mRoot.findViewById(R.id.hud_weapon_slot);
        mWeaponIcon = mRoot.findViewById(R.id.hud_weapon_icon);
        mWeaponAmmo = mRoot.findViewById(R.id.hud_weapon_ammo);
        mHpBar = mRoot.findViewById(R.id.hud_hp_bar);
        mHpText = mRoot.findViewById(R.id.hud_hp_text);
        mArmourBar = mRoot.findViewById(R.id.hud_armour_bar);
        mArmourText = mRoot.findViewById(R.id.hud_armour_text);
        mHungerBar = mRoot.findViewById(R.id.hud_hunger_bar);
        mHungerText = mRoot.findViewById(R.id.hud_hunger_text);
        mMoneyText = mRoot.findViewById(R.id.hud_money_text);
        mMoneyDelta = mRoot.findViewById(R.id.hud_money_delta);
        mStars[0] = mRoot.findViewById(R.id.hud_star_1);
        mStars[1] = mRoot.findViewById(R.id.hud_star_2);
        mStars[2] = mRoot.findViewById(R.id.hud_star_3);
        mStars[3] = mRoot.findViewById(R.id.hud_star_4);
        mStars[4] = mRoot.findViewById(R.id.hud_star_5);
        mDateText = mRoot.findViewById(R.id.hud_date_text);
        mTimeText = mRoot.findViewById(R.id.hud_time_text);

        mAimButton = mRoot.findViewById(R.id.hud_aim_button);
        mAimIcon = mRoot.findViewById(R.id.hud_aim_icon);

        mSpeedoPanel = mRoot.findViewById(R.id.hud_speedo_panel);
        mSpeedoArc = mRoot.findViewById(R.id.hud_speedo_arc);
        mSpeedVal = mRoot.findViewById(R.id.hud_speed_val);
        mGearBadge = mRoot.findViewById(R.id.hud_gear_badge);
        mMileageVal = mRoot.findViewById(R.id.hud_mileage_val);
        mFuelBar = mRoot.findViewById(R.id.hud_fuel_bar);
        mFuelText = mRoot.findViewById(R.id.hud_fuel_text);
        mCarHpBar = mRoot.findViewById(R.id.hud_carhp_bar);
        mCarHpText = mRoot.findViewById(R.id.hud_carhp_text);
        mIndEngine = mRoot.findViewById(R.id.hud_ind_engine);
        mIndLights = mRoot.findViewById(R.id.hud_ind_lights);
        mIndLightsIcon = mRoot.findViewById(R.id.hud_ind_lights_icon);
        mIndLock = mRoot.findViewById(R.id.hud_ind_lock);
        mIndLockIcon = mRoot.findViewById(R.id.hud_ind_lock_icon);
        mIndBelt = mRoot.findViewById(R.id.hud_ind_belt);
        mIndBeltIcon = mRoot.findViewById(R.id.hud_ind_belt_icon);

        mWeaponSlot.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onCycleWeapon();
        });

        mAimButton.setOnClickListener(v -> {
            animateTap(v);
            boolean next = !mAimActive;
            setAimUi(next);
            if (mCallbacks != null) mCallbacks.onSetAim(next);
        });

        mIndEngine.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onToggleEngine();
        });

        mIndLights.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onToggleLights();
        });

        mIndBelt.setOnClickListener(v -> {
            animateTap(v);
            mBeltOn = !mBeltOn;
            updateBeltUi();
        });

        mRoot.setVisibility(View.GONE);
        mHungerBar.setProgress(100);
        mHungerText.setText("100");
        mFuelBar.setProgress(100);
        mFuelText.setText("—");
        updateBeltUi();
        updateClock();
        mClockHandler.postDelayed(mClockTick, 15000L);
    }

    public void setVisible(boolean visible) {
        mVisible = visible;
        mRoot.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    public void destroy() {
        mClockHandler.removeCallbacks(mClockTick);
        mClockHandler.removeCallbacks(mHideDeltaTask);
        if (mHpPulse != null) {
            mHpPulse.cancel();
            mHpPulse = null;
        }
    }

    public void update(
            int hp,
            int armour,
            int money,
            int wanted,
            int weaponId,
            int ammoClip,
            int ammoTotal,
            int online,
            boolean inVehicle,
            int speed,
            int gear,
            int carHp,
            boolean engineOn,
            boolean lightsOn,
            boolean locked,
            int mileage,
            boolean aimActive
    ) {
        if (!mVisible) {
            return;
        }

        int clampedHp = Math.max(0, Math.min(100, hp));
        int clampedArmour = Math.max(0, Math.min(100, armour));
        mHpBar.setProgress(clampedHp);
        mHpText.setText(String.valueOf(clampedHp));
        updateLowHpPulse(clampedHp > 0 && clampedHp <= 25);

        mArmourBar.setProgress(clampedArmour);
        mArmourText.setText(String.valueOf(clampedArmour));

        mOnlineVal.setText(String.valueOf(Math.max(1, online)));

        if (mHasMoneyInit && money != mLastMoney) {
            showMoneyDelta(money - mLastMoney);
        }
        mHasMoneyInit = true;
        mLastMoney = money;
        mMoneyText.setText(formatSpaced(money));

        int stars = Math.max(0, Math.min(5, wanted));
        for (int i = 0; i < 5; i++) {
            mStars[i].setImageResource(i < stars ? R.drawable.ic_hud_star_on : R.drawable.ic_hud_star_off);
        }

        if (weaponId != mLastWeaponId) {
            mLastWeaponId = weaponId;
            mWeaponIcon.setImageResource(resolveWeaponIcon(weaponId));
        }
        if (weaponId <= 15 || weaponId == 46) {
            mWeaponAmmo.setText("—");
        } else {
            int clip = Math.max(0, ammoClip);
            int total = Math.max(0, ammoTotal);
            mWeaponAmmo.setText(clip + " / " + total);
        }

        if (inVehicle) {
            mSpeedoPanel.setVisibility(View.VISIBLE);
            mAimButton.setVisibility(View.GONE);
            setAimUi(false);

            int spd = Math.max(0, speed);
            mSpeedVal.setText(String.valueOf(spd));
            mSpeedoArc.setSpeed(spd);

            String gearStr;
            if (spd == 0) {
                gearStr = "N";
            } else if (gear < 0) {
                gearStr = "R";
            } else {
                gearStr = String.valueOf(Math.min(6, Math.max(1, gear)));
            }
            mGearBadge.setText(gearStr);
            mMileageVal.setText(formatMileage(mileage));

            int clampedCarHp = Math.max(0, Math.min(100, carHp));
            mCarHpBar.setProgress(clampedCarHp);
            mCarHpText.setText(clampedCarHp + "%");

            if (engineOn) {
                mIndEngine.setBackgroundResource(R.drawable.hud_ind_green);
                mIndEngine.setTextColor(Color.parseColor("#FF6EE7B7"));
            } else {
                mIndEngine.setBackgroundResource(R.drawable.hud_ind_off);
                mIndEngine.setTextColor(Color.parseColor("#FF64748B"));
            }

            if (lightsOn) {
                mIndLights.setBackgroundResource(R.drawable.hud_ind_amber);
                mIndLightsIcon.setColorFilter(Color.parseColor("#FFFDE68A"));
            } else {
                mIndLights.setBackgroundResource(R.drawable.hud_ind_off);
                mIndLightsIcon.setColorFilter(Color.parseColor("#FF64748B"));
            }

            if (locked) {
                mIndLock.setBackgroundResource(R.drawable.hud_ind_red);
                mIndLockIcon.setColorFilter(Color.parseColor("#FFFDA4AF"));
            } else {
                mIndLock.setBackgroundResource(R.drawable.hud_ind_off);
                mIndLockIcon.setColorFilter(Color.parseColor("#FF64748B"));
            }
        } else {
            mSpeedoPanel.setVisibility(View.GONE);
            mAimButton.setVisibility(View.VISIBLE);
            if (aimActive != mAimActive) {
                setAimUi(aimActive);
            }
        }
    }

    private void setAimUi(boolean active) {
        mAimActive = active;
        mAimButton.setBackgroundResource(active ? R.drawable.hud_circle_btn_active : R.drawable.hud_circle_btn);
        mAimIcon.setColorFilter(active ? Color.parseColor("#FF6EE7B7") : Color.WHITE);
    }

    private void updateBeltUi() {
        if (mBeltOn) {
            mIndBelt.setBackgroundResource(R.drawable.hud_ind_blue);
            mIndBeltIcon.setColorFilter(Color.parseColor("#FF7DD3FC"));
        } else {
            mIndBelt.setBackgroundResource(R.drawable.hud_ind_off);
            mIndBeltIcon.setColorFilter(Color.parseColor("#FF64748B"));
        }
    }

    private void updateLowHpPulse(boolean low) {
        if (low) {
            if (mHpPulse == null) {
                mHpPulse = ObjectAnimator.ofFloat(mHpBar, "alpha", 1f, 0.45f);
                mHpPulse.setDuration(550L);
                mHpPulse.setRepeatMode(ValueAnimator.REVERSE);
                mHpPulse.setRepeatCount(ValueAnimator.INFINITE);
            }
            if (!mHpPulse.isRunning()) {
                mHpPulse.start();
            }
        } else if (mHpPulse != null && mHpPulse.isRunning()) {
            mHpPulse.cancel();
            mHpBar.setAlpha(1f);
        }
    }

    private void showMoneyDelta(int delta) {
        String sign = delta >= 0 ? "+" : "-";
        mMoneyDelta.setText(sign + formatSpaced(Math.abs((long) delta)) + " ₽");
        mMoneyDelta.setTextColor(delta >= 0 ? Color.parseColor("#FF34D399") : Color.parseColor("#FFFB7185"));
        mMoneyDelta.setAlpha(1f);
        mMoneyDelta.setTranslationY(0f);
        mMoneyDelta.setVisibility(View.VISIBLE);
        mMoneyDelta.animate()
                .alpha(0f)
                .translationY(-14f)
                .setDuration(1100L)
                .start();
        mClockHandler.removeCallbacks(mHideDeltaTask);
        mClockHandler.postDelayed(mHideDeltaTask, 1150L);
    }

    private void updateClock() {
        Date now = new Date();
        mDateText.setText(mDateFmt.format(now));
        mTimeText.setText(mTimeFmt.format(now));
    }

    private void animateTap(View v) {
        v.animate().cancel();
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start();
    }

    private static int resolveWeaponIcon(int weaponId) {
        if (weaponId >= 22 && weaponId <= 24) {
            return R.drawable.ic_hud_pistol;
        }
        if (weaponId >= 25 && weaponId <= 29) {
            return R.drawable.ic_hud_rifle;
        }
        if (weaponId >= 30 && weaponId <= 38) {
            return weaponId == 30 ? R.drawable.ic_hud_rifle : R.drawable.ic_hud_m4;
        }
        return R.drawable.ic_hud_fist;
    }

    private static String formatSpaced(long value) {
        boolean neg = value < 0;
        String s = String.valueOf(Math.abs(value));
        StringBuilder sb = new StringBuilder();
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (i > 0 && (len - i) % 3 == 0) {
                sb.append(' ');
            }
            sb.append(s.charAt(i));
        }
        return neg ? "-" + sb : sb.toString();
    }

    private static String formatMileage(int km) {
        int clamped = Math.max(0, Math.min(999999, km));
        int hi = clamped / 1000;
        int lo = clamped % 1000;
        return String.format(Locale.US, "%03d %03d", hi, lo);
    }
}
