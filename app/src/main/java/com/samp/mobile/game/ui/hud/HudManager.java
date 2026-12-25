package com.samp.mobile.game.ui.hud;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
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
        void onToggleLock();
        void onTriggerPadKey(int padKeyId);
        void onOpenTablet();
        void onEnterPassenger();
    }

    private final Callbacks mCallbacks;
    private final ConstraintLayout mRoot;

    private final View mTabletBar;
    private final View mTabletDot;
    private boolean mTabletPositioned = false;

    private final TextView mBonusBadge;
    private final TextView mOnlineVal;
    private final TextView mPingVal;
    private final LinearLayout mStatusCard;
    private final View mWeaponSlot;
    private final ImageView mWeaponIcon;
    private final TextView mWeaponName;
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
    private final TextView mPlayerIdText;
    private final TextView mDateText;
    private final TextView mTimeText;

    private final LinearLayout mNotifyCard;
    private final TextView mNotifyTitle;
    private final TextView mNotifyText;

    private final LinearLayout mInteractPrompt;
    private final TextView mInteractKey;
    private final TextView mInteractText;
    private int mInteractPadKey = -1;

    private final FrameLayout mAimButton;
    private final ImageView mAimIcon;
    private final FrameLayout mPassengerButton;

    private final LinearLayout mSpeedoPanel;
    private final SpeedometerView mSpeedoArc;
    private final TextView mSpeedVal;
    private final TextView mGearBadge;
    private final TextView mMileageVal;
    private final LinearLayout mFuelRow;
    private final ImageView mFuelIcon;
    private final ProgressBar mFuelBar;
    private final TextView mFuelText;
    private final ImageView mCarHpIcon;
    private final ProgressBar mCarHpBar;
    private final TextView mCarHpText;
    private final FrameLayout mIndEngine;
    private final ImageView mIndEngineIcon;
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
    private int mLastWanted = -1;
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

    private final Runnable mHideNotifyTask = new Runnable() {
        @Override
        public void run() {
            if (mNotifyCard != null) {
                mNotifyCard.animate().alpha(0f).setDuration(220L)
                        .withEndAction(() -> mNotifyCard.setVisibility(View.GONE)).start();
            }
        }
    };

    private final Runnable mHideInteractTask = new Runnable() {
        @Override
        public void run() {
            if (mInteractPrompt != null) {
                mInteractPrompt.setVisibility(View.GONE);
                mInteractPadKey = -1;
            }
        }
    };

    public HudManager(Activity activity, Callbacks callbacks) {
        mCallbacks = callbacks;

        mRoot = (ConstraintLayout) activity.getLayoutInflater().inflate(R.layout.hud_overlay, null);
        activity.addContentView(mRoot, new ConstraintLayout.LayoutParams(-1, -1));

        mTabletBar = mRoot.findViewById(R.id.hud_tablet_bar);
        mTabletDot = mRoot.findViewById(R.id.hud_tablet_dot);
        if (mTabletBar != null) {
            mTabletBar.setOnClickListener(v -> {
                animateTap(v);
                if (mCallbacks != null) mCallbacks.onOpenTablet();
            });
        }

        mBonusBadge = mRoot.findViewById(R.id.hud_bonus_badge);
        mOnlineVal = mRoot.findViewById(R.id.hud_online_val);
        mPingVal = mRoot.findViewById(R.id.hud_ping_val);
        mStatusCard = mRoot.findViewById(R.id.hud_status_card);
        mWeaponSlot = mRoot.findViewById(R.id.hud_weapon_slot);
        mWeaponIcon = mRoot.findViewById(R.id.hud_weapon_icon);
        mWeaponName = mRoot.findViewById(R.id.hud_weapon_name);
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
        mPlayerIdText = mRoot.findViewById(R.id.hud_player_id_text);
        mDateText = mRoot.findViewById(R.id.hud_date_text);
        mTimeText = mRoot.findViewById(R.id.hud_time_text);

        mNotifyCard = mRoot.findViewById(R.id.hud_notify_card);
        mNotifyTitle = mRoot.findViewById(R.id.hud_notify_title);
        mNotifyText = mRoot.findViewById(R.id.hud_notify_text);

        mInteractPrompt = mRoot.findViewById(R.id.hud_interact_prompt);
        mInteractKey = mRoot.findViewById(R.id.hud_interact_key);
        mInteractText = mRoot.findViewById(R.id.hud_interact_text);

        mAimButton = mRoot.findViewById(R.id.hud_aim_button);
        mAimIcon = mRoot.findViewById(R.id.hud_aim_icon);
        mPassengerButton = mRoot.findViewById(R.id.hud_passenger_button);
        if (mPassengerButton != null) {
            mPassengerButton.setOnClickListener(v -> {
                animateTap(v);
                if (mCallbacks != null) mCallbacks.onEnterPassenger();
            });
        }

        mSpeedoPanel = mRoot.findViewById(R.id.hud_speedo_panel);
        mSpeedoArc = mRoot.findViewById(R.id.hud_speedo_arc);
        mSpeedVal = mRoot.findViewById(R.id.hud_speed_val);
        mGearBadge = mRoot.findViewById(R.id.hud_gear_badge);
        mMileageVal = mRoot.findViewById(R.id.hud_mileage_val);
        mFuelRow = mRoot.findViewById(R.id.hud_fuel_row);
        mFuelIcon = mRoot.findViewById(R.id.hud_fuel_icon);
        mFuelBar = mRoot.findViewById(R.id.hud_fuel_bar);
        mFuelText = mRoot.findViewById(R.id.hud_fuel_text);
        mCarHpIcon = mRoot.findViewById(R.id.hud_carhp_icon);
        mCarHpBar = mRoot.findViewById(R.id.hud_carhp_bar);
        mCarHpText = mRoot.findViewById(R.id.hud_carhp_text);
        mIndEngine = mRoot.findViewById(R.id.hud_ind_engine);
        mIndEngineIcon = mRoot.findViewById(R.id.hud_ind_engine_icon);
        mIndLights = mRoot.findViewById(R.id.hud_ind_lights);
        mIndLightsIcon = mRoot.findViewById(R.id.hud_ind_lights_icon);
        mIndLock = mRoot.findViewById(R.id.hud_ind_lock);
        mIndLockIcon = mRoot.findViewById(R.id.hud_ind_lock_icon);
        mIndBelt = mRoot.findViewById(R.id.hud_ind_belt);
        mIndBeltIcon = mRoot.findViewById(R.id.hud_ind_belt_icon);

        mFuelIcon.setColorFilter(Color.parseColor("#FFF7B816"));
        mCarHpIcon.setColorFilter(Color.parseColor("#FF1EE66C"));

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

        mInteractPrompt.setOnClickListener(v -> {
            animateTap(v);
            int key = mInteractPadKey;
            if (mCallbacks != null && key >= 0) {
                mCallbacks.onTriggerPadKey(key);
            }
            mClockHandler.removeCallbacks(mHideInteractTask);
            mInteractPrompt.setVisibility(View.GONE);
            mInteractPadKey = -1;
        });

        mIndEngine.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onToggleEngine();
        });

        mIndLights.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onToggleLights();
        });

        mIndLock.setOnClickListener(v -> {
            animateTap(v);
            if (mCallbacks != null) mCallbacks.onToggleLock();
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
        if (!visible) {
            resetAimState();
        }
        mRoot.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    public void resetAimState() {
        if (mAimActive) {
            setAimUi(false);
            if (mCallbacks != null) {
                mCallbacks.onSetAim(false);
            }
        }
    }

    public void setTabletUnread(boolean hasUnread) {
        if (mTabletDot != null) {
            mTabletDot.setVisibility(hasUnread ? View.VISIBLE : View.GONE);
        }
    }

    public void positionTabletBar(int centerX, int bottomY, int radius) {
        if (mTabletBar == null || centerX <= 0 || bottomY <= 0) return;
        mTabletBar.post(() -> {
            int barW = mTabletBar.getWidth();
            if (barW <= 0) barW = Math.round(92f * mTabletBar.getResources().getDisplayMetrics().density);
            ConstraintLayout.LayoutParams lp = (ConstraintLayout.LayoutParams) mTabletBar.getLayoutParams();
            int wantLeft = Math.max(6, centerX - barW / 2);
            int wantTop = Math.max(6, bottomY + Math.round(4f * mTabletBar.getResources().getDisplayMetrics().density));
            if (lp.leftMargin != wantLeft || lp.topMargin != wantTop) {
                lp.leftMargin = wantLeft;
                lp.setMarginStart(wantLeft);
                lp.topMargin = wantTop;
                mTabletBar.setLayoutParams(lp);
            }
            mTabletPositioned = true;
        });
    }

    public void destroy() {
        mClockHandler.removeCallbacks(mClockTick);
        mClockHandler.removeCallbacks(mHideDeltaTask);
        mClockHandler.removeCallbacks(mHideNotifyTask);
        mClockHandler.removeCallbacks(mHideInteractTask);
        if (mHpPulse != null) {
            mHpPulse.cancel();
            mHpPulse = null;
        }
    }

    private static boolean isAimableWeapon(int weaponId) {
        return (weaponId >= 22 && weaponId <= 38) || weaponId == 43;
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
            int playerId,
            int ping,
            boolean inVehicle,
            int speed,
            int gear,
            int carHp,
            boolean engineOn,
            boolean lightsOn,
            boolean locked,
            int mileage,
            boolean aimActive,
            boolean nearVehicle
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
        mPingVal.setText(ping > 0 ? (ping + "ms") : "—ms");
        mPlayerIdText.setText("ID: " + Math.max(0, playerId));

        if (mHasMoneyInit && money != mLastMoney) {
            showMoneyDelta(money - mLastMoney);
        }
        mHasMoneyInit = true;
        mLastMoney = money;
        mMoneyText.setText(formatSpaced(money));

        int stars = Math.max(0, Math.min(5, wanted));
        if (stars != mLastWanted) {
            mLastWanted = stars;
            mStatusCard.setBackgroundResource(stars > 0
                    ? R.drawable.gc_hud_status_card_wanted
                    : R.drawable.gc_hud_status_card);
            for (int i = 0; i < 5; i++) {
                mStars[i].setImageResource(i < stars ? R.drawable.gc_hud_star_on : R.drawable.gc_hud_star_off);
            }
        }

        if (weaponId != mLastWeaponId) {
            mLastWeaponId = weaponId;
            mWeaponIcon.setImageResource(resolveWeaponIcon(weaponId));
            mWeaponName.setText(resolveWeaponName(weaponId));
        }
        if (weaponId <= 15 || weaponId == 46) {
            mWeaponAmmo.setText("∞");
            mWeaponAmmo.setTextColor(Color.WHITE);
        } else {
            int clip = Math.max(0, ammoClip);
            int total = Math.max(0, ammoTotal);
            mWeaponAmmo.setText(clip + " / " + total);
            mWeaponAmmo.setTextColor(clip <= 2 ? Color.parseColor("#FFFF5B62") : Color.WHITE);
        }

        if (inVehicle) {
            mSpeedoPanel.setVisibility(View.VISIBLE);
            mAimButton.setVisibility(View.GONE);
            if (mPassengerButton != null) mPassengerButton.setVisibility(View.GONE);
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
            mMileageVal.setText(formatMileage(mileage) + " km");

            int clampedCarHp = Math.max(0, Math.min(100, carHp));
            mCarHpBar.setProgress(clampedCarHp);
            mCarHpText.setText(clampedCarHp + "%");
            mCarHpIcon.setColorFilter(clampedCarHp < 35 ? Color.parseColor("#FFFF4757")
                    : clampedCarHp < 65 ? Color.parseColor("#FFF7B816")
                    : Color.parseColor("#FF1EE66C"));

            if (engineOn) {
                mIndEngine.setBackgroundResource(R.drawable.hud_ind_green);
                mIndEngineIcon.setImageResource(R.drawable.ico_engine_on);
                mIndEngineIcon.setColorFilter(Color.parseColor("#FF1EE66C"));
            } else {
                mIndEngine.setBackgroundResource(R.drawable.hud_ind_off);
                mIndEngineIcon.setImageResource(R.drawable.ico_engine_off);
                mIndEngineIcon.setColorFilter(Color.parseColor("#66FFFFFF"));
            }

            if (lightsOn) {
                mIndLights.setBackgroundResource(R.drawable.hud_ind_amber);
                mIndLightsIcon.setImageResource(R.drawable.ico_lights_on);
                mIndLightsIcon.setColorFilter(Color.parseColor("#FFF7B816"));
            } else {
                mIndLights.setBackgroundResource(R.drawable.hud_ind_off);
                mIndLightsIcon.setImageResource(R.drawable.ico_lights_off);
                mIndLightsIcon.setColorFilter(Color.parseColor("#66FFFFFF"));
            }

            if (locked) {
                mIndLock.setBackgroundResource(R.drawable.hud_ind_red);
                mIndLockIcon.setImageResource(R.drawable.ico_lock_on);
                mIndLockIcon.setColorFilter(Color.parseColor("#FFFF4757"));
            } else {
                mIndLock.setBackgroundResource(R.drawable.hud_ind_off);
                mIndLockIcon.setImageResource(R.drawable.ico_lock_off);
                mIndLockIcon.setColorFilter(Color.parseColor("#66FFFFFF"));
            }
        } else {
            mSpeedoPanel.setVisibility(View.GONE);
            if (mPassengerButton != null) {
                mPassengerButton.setVisibility(nearVehicle ? View.VISIBLE : View.GONE);
            }
            if (isAimableWeapon(weaponId)) {
                mAimButton.setVisibility(View.VISIBLE);
                if (aimActive != mAimActive) {
                    setAimUi(aimActive);
                }
            } else {
                mAimButton.setVisibility(View.GONE);
                setAimUi(false);
            }
        }
    }

    public void showNotify(String title, String text, int type) {
        if (mNotifyCard == null) return;
        mClockHandler.removeCallbacks(mHideNotifyTask);
        int bg;
        if (type == 1) bg = R.drawable.gc_hud_notify_info;
        else if (type == 2) bg = R.drawable.gc_hud_notify_warn;
        else if (type == 3) bg = R.drawable.gc_hud_notify_err;
        else bg = R.drawable.gc_hud_notify_ok;

        String safeText = text == null ? "" : text.replaceAll("/(?=\\p{L}|\\p{N}|_)", "/\u2060");
        mNotifyCard.setBackgroundResource(bg);
        mNotifyTitle.setText(TextUtils.isEmpty(title) ? "GREEN CITY RP" : title);
        mNotifyText.setText(safeText);
        mNotifyText.setVisibility(TextUtils.isEmpty(safeText) ? View.GONE : View.VISIBLE);
        mNotifyCard.animate().cancel();
        mNotifyCard.setAlpha(0f);
        mNotifyCard.setTranslationX(20f);
        mNotifyCard.setVisibility(View.VISIBLE);
        mNotifyCard.animate().alpha(1f).translationX(0f).setDuration(200L).start();
        mClockHandler.postDelayed(mHideNotifyTask, 3400L);
    }

    public void showInteract(String keyLabel, String text, int padKeyId, int durationMs) {
        if (mInteractPrompt == null) return;
        mClockHandler.removeCallbacks(mHideInteractTask);
        if (TextUtils.isEmpty(text)) {
            mInteractPrompt.setVisibility(View.GONE);
            mInteractPadKey = -1;
            return;
        }
        mInteractKey.setText(TextUtils.isEmpty(keyLabel) ? "F" : keyLabel.toUpperCase(Locale.ROOT));
        mInteractText.setText(text);
        mInteractPadKey = padKeyId;
        mInteractPrompt.setVisibility(View.VISIBLE);
        if (durationMs > 0) {
            mClockHandler.postDelayed(mHideInteractTask, durationMs);
        }
    }

    public void setExtras(int hunger, int fuel, String bonusText) {
        if (hunger >= 0) {
            int h = Math.max(0, Math.min(100, hunger));
            mHungerBar.setProgress(h);
            mHungerText.setText(String.valueOf(h));
        }
        if (fuel == -1) {
            if (mFuelRow != null) mFuelRow.setVisibility(View.GONE);
        } else if (fuel >= 0) {
            int f = Math.max(0, Math.min(100, fuel));
            if (mFuelRow != null) mFuelRow.setVisibility(View.VISIBLE);
            mFuelBar.setProgress(f);
            mFuelText.setText(f + "%");
        }
        if (bonusText != null) {
            String trimmed = bonusText.trim();
            if (trimmed.isEmpty()) {
                mBonusBadge.setVisibility(View.GONE);
            } else {
                mBonusBadge.setVisibility(View.VISIBLE);
                mBonusBadge.setText(trimmed);
            }
        }
    }

    private void setAimUi(boolean active) {
        mAimActive = active;
        // Keep circle neutral glass (green ring ONLY during real press via selector state_pressed);
        // subtle emerald crosshair tint indicates active aim mode without looking "stuck green".
        mAimButton.setBackgroundResource(R.drawable.hud_circle_btn);
        mAimIcon.setColorFilter(active ? Color.parseColor("#FF1ED760") : Color.parseColor("#FFF2F4F7"));
    }

    private void updateBeltUi() {
        if (mBeltOn) {
            mIndBelt.setBackgroundResource(R.drawable.hud_ind_green);
            mIndBeltIcon.setImageResource(R.drawable.ico_seatbelt_on);
            mIndBeltIcon.setColorFilter(Color.parseColor("#FF1EE66C"));
        } else {
            mIndBelt.setBackgroundResource(R.drawable.hud_ind_off);
            mIndBeltIcon.setImageResource(R.drawable.ico_seatbelt_off);
            mIndBeltIcon.setColorFilter(Color.parseColor("#66FFFFFF"));
        }
    }

    private void updateLowHpPulse(boolean low) {
        if (low) {
            if (mHpPulse == null) {
                mHpPulse = ObjectAnimator.ofFloat(mHpBar, "alpha", 1f, 0.4f);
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
        mMoneyDelta.setTextColor(delta >= 0 ? Color.parseColor("#FF1EE66C") : Color.parseColor("#FFFF4757"));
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
        v.animate().scaleX(1f).scaleY(1f).setDuration(110L).start();
    }

    private static String resolveWeaponName(int weaponId) {
        switch (weaponId) {
            case 0: return "КУЛАК";
            case 1: return "КАСТЕТ";
            case 2: return "КЛЮШКА";
            case 3: return "ДУБИНКА";
            case 4: return "НОЖ";
            case 5: return "БИТА";
            case 6: return "ЛОПАТА";
            case 7: return "КИЙ";
            case 8: return "КАТАНА";
            case 9: return "ПИЛА";
            case 14: return "БУКЕТ";
            case 16: return "ГРАНАТА";
            case 17: return "ДЫМ";
            case 18: return "МОЛОТОВ";
            case 22: return "COLT 45";
            case 23: return "SILENCED";
            case 24: return "DEAGLE";
            case 25: return "SHOTGUN";
            case 26: return "SAWNOFF";
            case 27: return "SPAS-12";
            case 28: return "UZI";
            case 29: return "MP5";
            case 30: return "AK-47";
            case 31: return "M4";
            case 32: return "TEC-9";
            case 33: return "RIFLE";
            case 34: return "SNIPER";
            case 35: return "RPG";
            case 41: return "БАЛЛОН";
            case 42: return "ОГНЕТУШ.";
            case 43: return "КАМЕРА";
            case 46: return "ПАРАШЮТ";
            default: return "ОРУЖИЕ";
        }
    }

    private static int resolveWeaponIcon(int weaponId) {
        switch (weaponId) {
            case 1: return R.drawable.weapon_1;
            case 2: return R.drawable.weapon_2;
            case 3: return R.drawable.weapon_3;
            case 4: return R.drawable.weapon_4;
            case 5: return R.drawable.weapon_5;
            case 6: return R.drawable.weapon_6;
            case 7: return R.drawable.weapon_7;
            case 8: return R.drawable.weapon_8;
            case 9: return R.drawable.weapon_9;
            case 10: return R.drawable.weapon_10;
            case 11: return R.drawable.weapon_11;
            case 12: return R.drawable.weapon_12;
            case 13: return R.drawable.weapon_13;
            case 14: return R.drawable.weapon_14;
            case 15: return R.drawable.weapon_15;
            case 16: return R.drawable.weapon_16;
            case 17: return R.drawable.weapon_17;
            case 18: return R.drawable.weapon_18;
            case 21: return R.drawable.weapon_21;
            case 22: return R.drawable.weapon_22;
            case 23: return R.drawable.weapon_23;
            case 24: return R.drawable.weapon_24;
            case 25: return R.drawable.weapon_25;
            case 26: return R.drawable.weapon_26;
            case 27: return R.drawable.weapon_27;
            case 28: return R.drawable.weapon_28;
            case 29: return R.drawable.weapon_29;
            case 30: return R.drawable.weapon_30;
            case 31: return R.drawable.weapon_31;
            case 32: return R.drawable.weapon_32;
            case 33: return R.drawable.weapon_33;
            case 34: return R.drawable.weapon_34;
            case 35: return R.drawable.weapon_35;
            case 36: return R.drawable.weapon_36;
            case 37: return R.drawable.weapon_37;
            case 38: return R.drawable.weapon_38;
            case 39: return R.drawable.weapon_39;
            case 40: return R.drawable.weapon_40;
            case 41: return R.drawable.weapon_41;
            case 42: return R.drawable.weapon_42;
            case 43: return R.drawable.weapon_43;
            case 44: return R.drawable.weapon_44;
            case 45: return R.drawable.weapon_45;
            case 46: return R.drawable.weapon_46;
            default: return R.drawable.weapon_0;
        }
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
