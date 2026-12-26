package com.samp.mobile.game;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import com.google.firebase.crashlytics.FirebaseCrashlytics;
import com.joom.paranoid.Obfuscate;
import com.samp.mobile.game.ui.AttachEdit;
import com.samp.mobile.game.ui.CustomKeyboard;
import com.samp.mobile.game.ui.LoadingScreen;
import com.samp.mobile.game.ui.dialog.DialogManager;
import com.samp.mobile.launcher.util.FullscreenHelper;
import com.samp.mobile.game.ui.hud.AdminOverlayManager;
import com.samp.mobile.game.ui.hud.EconomyOverlayManager;
import com.samp.mobile.game.ui.hud.SnowOverlayView;
import com.samp.mobile.game.ui.hud.AuthOverlayManager;
import com.samp.mobile.game.ui.hud.CleanMapManager;
import com.samp.mobile.game.ui.hud.FamilyOverlayManager;
import com.samp.mobile.game.ui.hud.HudManager;
import com.samp.mobile.game.ui.hud.TabletManager;
import com.samp.mobile.launcher.util.CrashReportManager;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.SignatureChecker;
import com.samp.mobile.launcher.util.UpdateChecker;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Date;
@Obfuscate
public class SAMP extends GTASA implements CustomKeyboard.InputListener, HeightProvider.HeightListener {
    private static final String TAG = "SAMP";
    private static volatile SAMP instance;
    private static boolean sCrashHandlerInstalled = false;

    private CustomKeyboard mKeyboard;
    private DialogManager mDialog;
    private HeightProvider mHeightProvider;

    private AttachEdit mAttachEdit;
    private LoadingScreen mLoadingScreen;
    private HudManager mHud;
    private TabletManager mTablet;
    private CleanMapManager mCleanMap;
    private AuthOverlayManager mAuthOverlay;
    private FamilyOverlayManager mFamilyOverlay;
    private AdminOverlayManager mAdminOverlay;
    private EconomyOverlayManager mEconomyOverlay;
    private SnowOverlayView mSnowOverlay;
    private Thread mSkyboxThread;
    private Thread mHudIconThread;
    private boolean mExitDialogShowing = false;
    private int mLastSentPreviewSkin = -1;

    private native void nativeSetAimState(boolean enabled);
    private native void nativeCycleWeapon();
    private native void nativeEnterPassenger();
    private native void nativeUploadSkyboxTex(int slot, int width, int height, byte[] rgba);
    private native void nativeUploadHudIcon(int slot, int width, int height, byte[] rgba);
    private native void nativeSetAppPaused(boolean paused);
    private native void nativeToggleEngine();
    private native void nativeToggleLights();
    private native void nativeToggleLock();
    private native void nativeTriggerPadKey(int padKeyId);
    private native void nativeOpenPause();
    private native void nativeResumeGame();
    private native void nativeSetMapOpen(boolean open);
    private native void nativeMapZoom(int delta);
    private native void nativeMapRecenter();
    private native void nativeMapClearWaypoint();
    private native void nativeMapSetShowHouses(boolean show);
    private native void nativeSendTabletAction(byte[] jsonUtf8);
    private native void nativeExitGame();
    private native void nativePreviewSkin(int skinId, float deltaYaw);
    private native void nativeAuthSubmit(int rpcId, byte[] jsonUtf8);
    private native void nativeSetAuthVisible(boolean visible);
    private native void nativeFamilyAction(byte[] jsonUtf8);
    private native void nativeSetFamilyVisible(boolean visible);
    private native void nativeAdminAction(byte[] jsonUtf8);
    private native void nativeSetAdminOverlayMode(int mode);
    private native void nativeEconAction(byte[] jsonUtf8);
    private native void nativeSetEconVisible(boolean visible);
    private native void nativeApplySettings(
            int preset, int resolution, int drawDist, int shadows, int carRef, int fxQuality,
            int brightness, int atmosphere, int colorBoost,
            int sensitivity, boolean invertY, int steering, boolean vibration,
            int sfxVol, int musicVol, boolean mute,
            int fpsLimit, boolean autoAim
    );

    public static SAMP getInstance() {
        return instance;
    }

    private void showTab()
    {

    }

    private void hideTab()
    {

    }

    private void setTab(int id, String name, int score, int ping)
    {

    }

    private void clearTab()
    {

    }

    private void showLoadingScreen()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mLoadingScreen != null) {
                    mLoadingScreen.show();
                }
            }
        });
    }

    private void hideLoadingScreen()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mLoadingScreen != null) {
                    mLoadingScreen.hide();
                }
            }
        });
    }

    private void updateLoadingScreen(final int percent, final String text)
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mLoadingScreen != null) {
                    mLoadingScreen.update(percent, text);
                }
            }
        });
    }

    private volatile boolean mHudStarted = false;

    private void setHudVisible(boolean visible) {
        mHudStarted = visible;
        runOnUiThread(() -> {
            if (mHud != null) {
                boolean blocked = (mAuthOverlay != null && mAuthOverlay.isVisible())
                        || (mFamilyOverlay != null && mFamilyOverlay.isVisible())
                        || (mEconomyOverlay != null && mEconomyOverlay.isVisible())
                        || (mAdminOverlay != null && mAdminOverlay.isVisible())
                        || (mTablet != null && mTablet.isVisible())
                        || (mCleanMap != null && mCleanMap.isVisible());
                mHud.setVisible(visible && !blocked);
                if (mSnowOverlay != null) mSnowOverlay.setActive(visible && !blocked);
            }
        });
    }

    private void updateHud(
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
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.update(hp, armour, money, wanted, weaponId, ammoClip, ammoTotal,
                        online, playerId, ping, inVehicle, speed, gear, carHp,
                        engineOn, lightsOn, locked, mileage, aimActive, nearVehicle);
            }
        });
    }

    private void showHudNotify(String title, String text, int type) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.showNotify(title, text, type);
            }
            if (mTablet != null) {
                mTablet.addNotification(title, text);
            }
        });
    }

    private void positionTabletBar(int centerX, int bottomY, int radius) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.positionTabletBar(centerX, bottomY, radius);
            }
        });
    }

    private void updateTabletProfile(int level, int xp, int xpMax, String family) {
        runOnUiThread(() -> {
            if (mTablet != null) {
                mTablet.updateProfileData(level, xp, xpMax, family);
            }
        });
    }

    private void setHudAndSnow(boolean show) {
        if (mHud != null) mHud.setVisible(show);
        if (mSnowOverlay != null) mSnowOverlay.setActive(show);
    }

    private void showCleanMap(boolean show) {
        runOnUiThread(() -> {
            if (mCleanMap == null) return;
            if (show) {
                if (mAuthOverlay != null && mAuthOverlay.isVisible()) return;
                if (mFamilyOverlay != null && mFamilyOverlay.isVisible()) return;
                if (mEconomyOverlay != null && mEconomyOverlay.isVisible()) return;
                if (mAdminOverlay != null && mAdminOverlay.isModalOpen()) return;
                if (mTablet != null) mTablet.hide();
                setHudAndSnow(false);
                mCleanMap.show();
            } else {
                mCleanMap.hide();
                if (mHud != null && mHudStarted
                        && (mAuthOverlay == null || !mAuthOverlay.isVisible())
                        && (mFamilyOverlay == null || !mFamilyOverlay.isVisible())
                        && (mEconomyOverlay == null || !mEconomyOverlay.isVisible())
                        && (mAdminOverlay == null || !mAdminOverlay.isVisible())
                        && (mTablet == null || !mTablet.isVisible())) {
                    setHudAndSnow(true);
                }
            }
        });
    }

    private void updateMapStatus(boolean hasTarget, int targetKind, int distanceMeters, boolean hasWaypoint) {
        runOnUiThread(() -> {
            if (mCleanMap != null) {
                mCleanMap.updateRouteStatus(hasTarget, targetKind, distanceMeters, hasWaypoint);
            }
        });
    }

    private void showHudInteract(String keyLabel, String text, int padKeyId, int durationMs) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.showInteract(keyLabel, text, padKeyId, durationMs);
            }
        });
    }

    private void setHudExtras(int hunger, int fuel, String bonusText) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.setExtras(hunger, fuel, bonusText);
            }
        });
    }

    private void showAuthUI(String json) {
        runOnUiThread(() -> {
            if (mAuthOverlay == null || json == null) return;
            try {
                JSONObject obj = new JSONObject(json);
                String mode = obj.optString("mode", "hide");
                String nick = obj.optString("nick", "");
                String error = obj.optString("error", "");

                if ("hide".equals(mode)) {
                    mAuthOverlay.hide();
                    return;
                }

                if (mLoadingScreen != null) {
                    mLoadingScreen.hide();
                }

                if ("login".equals(mode)) {
                    mAuthOverlay.showLogin(nick, error);
                } else if ("reg".equals(mode)) {
                    mLastSentPreviewSkin = -1;
                    int[] skinsM = parseIntArray(obj.optJSONArray("skinsM"));
                    int[] skinsF = parseIntArray(obj.optJSONArray("skinsF"));
                    int gender = obj.optInt("gender", 0);
                    int skinIdx = obj.optInt("skinIdx", 0);
                    mAuthOverlay.showRegister(nick, skinsM, skinsF, gender, skinIdx, error);
                } else if ("spawn".equals(mode)) {
                    boolean hasLast = obj.optBoolean("hasLastSpawn", false);
                    String lastDesc = obj.optString("lastDesc", "");
                    boolean hasHome = obj.optBoolean("hasHome", false);
                    String homeDesc = obj.optString("homeDesc", "");
                    int lastTtlSec = obj.has("lastTtlSec") ? obj.optInt("lastTtlSec", -1) : -1;
                    mAuthOverlay.showSpawn(nick, hasLast, lastDesc, hasHome, homeDesc, error, lastTtlSec);
                }
            } catch (Throwable t) {
                Log.e(TAG, "showAuthUI parse error", t);
            }
        });
    }

    private void showAuthError(String error) {
        runOnUiThread(() -> {
            if (mAuthOverlay != null) {
                mAuthOverlay.showError(error == null ? "" : error);
            }
        });
    }

    private void showFamilyUI(String json) {
        runOnUiThread(() -> {
            if (mFamilyOverlay == null || json == null) return;
            try {
                JSONObject peek = new JSONObject(json);
                String mode = peek.optString("mode", "update");
                Log.i(TAG, "showFamilyUI mode=" + mode + " len=" + json.length());
                if ("show".equals(mode) || "create".equals(mode)) {
                    if (mAuthOverlay != null && mAuthOverlay.isVisible()) return;
                    if (mLoadingScreen != null) mLoadingScreen.hide();
                    if (mTablet != null && mTablet.isVisible()) mTablet.hide();
                    if (mCleanMap != null && mCleanMap.isVisible()) mCleanMap.hide();
                    if (mEconomyOverlay != null && mEconomyOverlay.isVisible()) mEconomyOverlay.handleBack();
                }
            } catch (Throwable t) {
                Log.w(TAG, "showFamilyUI peek error", t);
            }
            mFamilyOverlay.handleServerJson(json);
        });
    }

    private void showAdminUI(String json) {
        runOnUiThread(() -> {
            if (mAdminOverlay == null || json == null) return;
            try {
                JSONObject peek = new JSONObject(json);
                String mode = peek.optString("mode", "");
                Log.i(TAG, "showAdminUI mode=" + mode + " len=" + json.length());
                if ("spec".equals(mode) || "reports".equals(mode) || "apanel".equals(mode)) {
                    if (mAuthOverlay != null && mAuthOverlay.isVisible()) return;
                    if (mLoadingScreen != null) mLoadingScreen.hide();
                    if (mTablet != null && mTablet.isVisible()) mTablet.hide();
                    if (mCleanMap != null && mCleanMap.isVisible()) mCleanMap.hide();
                    if (mFamilyOverlay != null && mFamilyOverlay.isVisible()) mFamilyOverlay.handleBack();
                    if (mEconomyOverlay != null && mEconomyOverlay.isVisible()) mEconomyOverlay.handleBack();
                }
            } catch (Throwable t) {
                Log.w(TAG, "showAdminUI peek error", t);
            }
            mAdminOverlay.handleServerJson(json);
        });
    }

    private void showEconUI(String json) {
        runOnUiThread(() -> {
            if (mEconomyOverlay == null || json == null) return;
            try {
                JSONObject peek = new JSONObject(json);
                String mode = peek.optString("mode", "");
                if (!"hide".equals(mode) && !"toast".equals(mode) && !"case_result".equals(mode)) {
                    if (mAuthOverlay != null && mAuthOverlay.isVisible()) return;
                    if (mLoadingScreen != null) mLoadingScreen.hide();
                    if (mTablet != null && mTablet.isVisible()) mTablet.hide();
                    if (mCleanMap != null && mCleanMap.isVisible()) mCleanMap.hide();
                    if (mFamilyOverlay != null && mFamilyOverlay.isVisible()) mFamilyOverlay.handleBack();
                }
            } catch (Throwable t) {
                Log.w(TAG, "showEconUI peek error", t);
            }
            mEconomyOverlay.handleServerJson(json);
        });
    }

    private static int[] parseIntArray(JSONArray arr) {
        if (arr == null || arr.length() == 0) return null;
        int[] out = new int[arr.length()];
        for (int i = 0; i < arr.length(); i++) {
            out[i] = arr.optInt(i, 78);
        }
        return out;
    }

    private void sendAuthPacket(int rpcId, JSONObject payload) {
        try {
            byte[] utf8 = payload.toString().getBytes(StandardCharsets.UTF_8);
            nativeAuthSubmit(rpcId, utf8);
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "nativeAuthSubmit unavailable for rpcId=" + rpcId, e);
        } catch (Throwable t) {
            Log.e(TAG, "sendAuthPacket error", t);
        }
    }

    private void showPauseMenu(boolean show, String nick, int playerId) {
        runOnUiThread(() -> {
            if (mTablet == null) return;
            if (show) {
                if (mAuthOverlay != null && mAuthOverlay.isVisible()) return;
                if (mFamilyOverlay != null && mFamilyOverlay.isVisible()) return;
                if (mEconomyOverlay != null && mEconomyOverlay.isVisible()) return;
                if (mAdminOverlay != null && mAdminOverlay.isModalOpen()) return;
                if (mCleanMap != null) mCleanMap.hide();
                setHudAndSnow(false);
                mTablet.show(nick, playerId);
            } else {
                mTablet.hide();
                if (mHud != null && mHudStarted
                        && (mAuthOverlay == null || !mAuthOverlay.isVisible())
                        && (mFamilyOverlay == null || !mFamilyOverlay.isVisible())
                        && (mEconomyOverlay == null || !mEconomyOverlay.isVisible())
                        && (mAdminOverlay == null || !mAdminOverlay.isVisible())
                        && (mCleanMap == null || !mCleanMap.isVisible())) {
                    setHudAndSnow(true);
                }
            }
        });
    }

    public void setPauseState(boolean pause) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (pause) {
                    if (mDialog != null) mDialog.hideWithoutReset();
                    if (mAttachEdit != null) mAttachEdit.hideWithoutReset();
                    setHudAndSnow(false);
                }
                else {
                    if ((mTablet != null && mTablet.isVisible()) || (mCleanMap != null && mCleanMap.isVisible())) {
                        return;
                    }
                    if (mAuthOverlay != null && mAuthOverlay.isVisible()) {
                        return;
                    }
                    if (mFamilyOverlay != null && mFamilyOverlay.isVisible()) {
                        return;
                    }
                    if (mEconomyOverlay != null && mEconomyOverlay.isVisible()) {
                        return;
                    }
                    if (mDialog != null && mDialog.isShow)
                        mDialog.showWithOldContent();
                    if (mAttachEdit != null && mAttachEdit.isShow)
                        mAttachEdit.showWithoutReset();
                    if (mHud != null && mHudStarted) setHudAndSnow(true);
                }
            }
        });
    }

    public void exitGame() {
        runOnUiThread(() -> {
            FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(false);
            if (!isFinishing() && !isDestroyed()) {
                finishAndRemoveTask();
            }
        });
    }

    public void showDialog(int dialogId, int dialogTypeId, byte[] bArr, byte[] bArr2, byte[] bArr3, byte[] bArr4) {
        final String caption = bArr != null ? new String(bArr, StandardCharsets.UTF_8) : "";
        final String content = bArr2 != null ? new String(bArr2, StandardCharsets.UTF_8) : "";
        final String leftBtnText = bArr3 != null ? new String(bArr3, StandardCharsets.UTF_8) : "";
        final String rightBtnText = bArr4 != null ? new String(bArr4, StandardCharsets.UTF_8) : "";
        runOnUiThread(() -> {
            if (this.mDialog != null) {
                this.mDialog.show(dialogId, dialogTypeId, caption, content, leftBtnText, rightBtnText);
            }
        });
    }

    private native void onInputEnd(byte[] str);
    @Override
    public void OnInputEnd(String str)
    {
        if (str == null) {
            return;
        }
        byte[] toReturn = null;
        try
        {
            toReturn = str.getBytes("windows-1251");
        }
        catch(UnsupportedEncodingException e)
        {
            return;
        }
        if (toReturn == null) {
            return;
        }

        try {
            onInputEnd(toReturn);
        }
        catch (UnsatisfiedLinkError e5) {
            Log.e(TAG, e5.getMessage());
        }
    }

    private void showKeyboard()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Log.d("AXL", "showKeyboard()");
                if (mKeyboard != null) mKeyboard.ShowInputLayout();
            }
        });
    }

    private void hideKeyboard()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mKeyboard != null) mKeyboard.HideInputLayout();
            }
        });
    }

    private void showEditObject()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mAttachEdit != null) mAttachEdit.show();
            }
        });
    }

    private void hideEditObject()
    {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (mAttachEdit != null) mAttachEdit.hide();
            }
        });
    }

    private void installJavaCrashHandler() {
        if (sCrashHandlerInstalled) {
            return;
        }
        sCrashHandlerInstalled = true;
        final File extDir = getExternalFilesDir(null);
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            if (extDir != null) {
                FileWriter fw = null;
                try {
                    File dir = new File(extDir, "SAMP");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File out = dir.exists() ? new File(dir, "java_crash.txt") : new File(extDir, "java_crash.txt");
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    throwable.printStackTrace(pw);
                    pw.flush();
                    fw = new FileWriter(out, true);
                    fw.write("\n=== JAVA CRASH ===\n");
                    fw.write("time=" + new Date() + "\n");
                    fw.write("thread=" + (thread != null ? thread.getName() : "?") + "\n");
                    fw.write(sw.toString());
                    fw.write("=== END JAVA CRASH ===\n");
                    fw.flush();
                } catch (Throwable t) {
                    Log.w(TAG, "Failed writing java_crash.txt", t);
                } finally {
                    if (fw != null) {
                        try {
                            fw.close();
                        } catch (Throwable t) {
                            Log.w(TAG, "Failed closing java_crash.txt", t);
                        }
                    }
                }
            }
            if (prev != null) {
                prev.uncaughtException(thread, throwable);
            }
        });
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        Log.i(TAG, "**** onCreate");
        installJavaCrashHandler();
        CrashReportManager.installUncaughtHandler(this);
        super.onCreate(savedInstanceState);

        //if(!SignatureChecker.isSignatureValid(this, getPackageName()))
        //{
            //Toast.makeText(this, "Use original launcher! No remake", Toast.LENGTH_LONG).show();
            //return;
        //}

        mHeightProvider = new HeightProvider(this).setHeightListener(this);

        mSnowOverlay = new SnowOverlayView(this);
        mSnowOverlay.setVisibility(android.view.View.GONE);
        addContentView(mSnowOverlay, new android.widget.FrameLayout.LayoutParams(-1, -1));

        mHud = new HudManager(this, new HudManager.Callbacks() {
            @Override
            public void onCycleWeapon() {
                try {
                    nativeCycleWeapon();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeCycleWeapon unavailable", e);
                }
            }

            @Override
            public void onSetAim(boolean enabled) {
                try {
                    nativeSetAimState(enabled);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSetAimState unavailable", e);
                }
            }

            @Override
            public void onToggleEngine() {
                try {
                    nativeToggleEngine();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeToggleEngine unavailable", e);
                }
            }

            @Override
            public void onToggleLights() {
                try {
                    nativeToggleLights();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeToggleLights unavailable", e);
                }
            }

            @Override
            public void onToggleLock() {
                try {
                    nativeToggleLock();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeToggleLock unavailable", e);
                }
            }

            @Override
            public void onTriggerPadKey(int padKeyId) {
                try {
                    nativeTriggerPadKey(padKeyId);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeTriggerPadKey unavailable", e);
                }
            }

            @Override
            public void onOpenTablet() {
                try {
                    nativeOpenPause();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeOpenPause unavailable", e);
                }
            }

            @Override
            public void onEnterPassenger() {
                try {
                    nativeEnterPassenger();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeEnterPassenger unavailable", e);
                }
            }
        });

        mTablet = new TabletManager(this, new TabletManager.Callbacks() {
            @Override
            public void onCloseTablet() {
                try { nativeResumeGame(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeResumeGame unavailable", e); }
            }

            @Override
            public void onTabletAction(String appKey) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("action", "tablet_app");
                    obj.put("app", appKey);
                    nativeSendTabletAction(obj.toString().getBytes(StandardCharsets.UTF_8));
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSendTabletAction unavailable", e);
                } catch (Throwable t) {
                    Log.e(TAG, "onTabletAction error", t);
                }
                try { nativeResumeGame(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeResumeGame unavailable", e); }
            }

            @Override
            public void onExitGame() {
                try { nativeExitGame(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeExitGame unavailable", e); }
                exitGame();
            }

            @Override
            public void onUnreadChanged(boolean hasUnread) {
                if (mHud != null) mHud.setTabletUnread(hasUnread);
            }

            @Override
            public void onApplySettings(
                    int preset, int resolution, int drawDist, int shadows, int carRef, int fxQuality,
                    int brightness, int atmosphere, int colorBoost,
                    int sensitivity, boolean invertY, int steering, boolean vibration,
                    int sfxVol, int musicVol, boolean mute,
                    int fpsLimit, boolean autoAim) {
                try {
                    nativeApplySettings(
                            preset, resolution, drawDist, shadows, carRef, fxQuality,
                            brightness, atmosphere, colorBoost,
                            sensitivity, invertY, steering, vibration,
                            sfxVol, musicVol, mute,
                            fpsLimit, autoAim
                    );
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeApplySettings unavailable", e);
                }
            }
        });

        mCleanMap = new CleanMapManager(this, new CleanMapManager.Callbacks() {
            @Override
            public void onCloseMap() {
                try { nativeResumeGame(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeResumeGame unavailable", e); }
            }

            @Override
            public void onZoomMap(int delta) {
                try { nativeMapZoom(delta); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeMapZoom unavailable", e); }
            }

            @Override
            public void onRecenterPlayer() {
                try { nativeMapRecenter(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeMapRecenter unavailable", e); }
            }

            @Override
            public void onClearWaypoint() {
                try { nativeMapClearWaypoint(); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeMapClearWaypoint unavailable", e); }
            }

            @Override
            public void onSetShowHouses(boolean show) {
                try { nativeMapSetShowHouses(show); } catch (UnsatisfiedLinkError e) { Log.w(TAG, "nativeMapSetShowHouses unavailable", e); }
            }
        });

        mAuthOverlay = new AuthOverlayManager(this, new AuthOverlayManager.Callbacks() {
            @Override
            public void onSubmitLogin(String password) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("action", "login");
                    obj.put("password", password);
                    sendAuthPacket(230, obj);
                } catch (Throwable t) {
                    Log.w(TAG, "onSubmitLogin failed", t);
                }
            }

            @Override
            public void onSubmitRegister(String password, String email, String promo, int gender, int skinId) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("action", "reg");
                    obj.put("password", password);
                    obj.put("email", email);
                    obj.put("promo", promo);
                    obj.put("gender", gender);
                    obj.put("skinId", skinId);
                    sendAuthPacket(231, obj);
                } catch (Throwable t) {
                    Log.w(TAG, "onSubmitRegister failed", t);
                }
            }

            @Override
            public void onSubmitSpawn(int spawnType) {
                try {
                    JSONObject obj = new JSONObject();
                    obj.put("action", "spawn");
                    obj.put("type", spawnType);
                    sendAuthPacket(232, obj);
                } catch (Throwable t) {
                    Log.w(TAG, "onSubmitSpawn failed", t);
                }
            }

            @Override
            public void onPreviewSkin(int gender, int skinId, float deltaYaw) {
                boolean skinChanged = (skinId != mLastSentPreviewSkin);
                try {
                    nativePreviewSkin(skinChanged ? skinId : -1, deltaYaw);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativePreviewSkin unavailable", e);
                }
                if (skinChanged) {
                    mLastSentPreviewSkin = skinId;
                    try {
                        JSONObject obj = new JSONObject();
                        obj.put("action", "skin");
                        obj.put("gender", gender);
                        obj.put("skinId", skinId);
                        sendAuthPacket(233, obj);
                    } catch (Throwable t) {
                        Log.w(TAG, "onPreviewSkin packet failed", t);
                    }
                }
            }

            @Override
            public void onVisibilityChanged(boolean visible) {
                if (visible) {
                    if (mHud != null) setHudAndSnow(false);
                } else {
                    mLastSentPreviewSkin = -1;
                    if (mHud != null && mHudStarted
                            && (mFamilyOverlay == null || !mFamilyOverlay.isVisible())
                            && (mTablet == null || !mTablet.isVisible())
                            && (mCleanMap == null || !mCleanMap.isVisible())) {
                        setHudAndSnow(true);
                    }
                }
                try {
                    nativeSetAuthVisible(visible);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSetAuthVisible unavailable", e);
                }
            }
        });

        mFamilyOverlay = new FamilyOverlayManager(this, new FamilyOverlayManager.Callbacks() {
            @Override
            public void onFamilyAction(JSONObject payload) {
                if (payload == null) return;
                try {
                    byte[] utf8 = payload.toString().getBytes(StandardCharsets.UTF_8);
                    nativeFamilyAction(utf8);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeFamilyAction unavailable", e);
                } catch (Throwable t) {
                    Log.e(TAG, "onFamilyAction error", t);
                }
            }

            @Override
            public void onClose() {
                try {
                    nativeResumeGame();
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeResumeGame unavailable", e);
                }
            }

            @Override
            public void onVisibilityChanged(boolean visible) {
                if (visible) {
                    if (mHud != null) setHudAndSnow(false);
                } else {
                    if (mHud != null && mHudStarted
                            && (mAuthOverlay == null || !mAuthOverlay.isVisible())
                            && (mAdminOverlay == null || !mAdminOverlay.isVisible())
                            && (mTablet == null || !mTablet.isVisible())
                            && (mCleanMap == null || !mCleanMap.isVisible())) {
                        setHudAndSnow(true);
                    }
                }
                try {
                    nativeSetFamilyVisible(visible);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSetFamilyVisible unavailable", e);
                }
            }
        });

        mAdminOverlay = new AdminOverlayManager(this, new AdminOverlayManager.Callbacks() {
            @Override
            public void onAdminAction(JSONObject payload) {
                if (payload == null) return;
                try {
                    byte[] utf8 = payload.toString().getBytes(StandardCharsets.UTF_8);
                    nativeAdminAction(utf8);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeAdminAction unavailable", e);
                } catch (Throwable t) {
                    Log.e(TAG, "onAdminAction error", t);
                }
            }

            @Override
            public void onModeChanged(int mode) {
                if (mode != AdminOverlayManager.MODE_HIDDEN) {
                    if (mHud != null) setHudAndSnow(false);
                } else {
                    if (mHud != null && mHudStarted
                            && (mAuthOverlay == null || !mAuthOverlay.isVisible())
                            && (mFamilyOverlay == null || !mFamilyOverlay.isVisible())
                            && (mEconomyOverlay == null || !mEconomyOverlay.isVisible())
                            && (mTablet == null || !mTablet.isVisible())
                            && (mCleanMap == null || !mCleanMap.isVisible())) {
                        setHudAndSnow(true);
                    }
                }
                try {
                    nativeSetAdminOverlayMode(mode);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSetAdminOverlayMode unavailable", e);
                }
            }
        });

        mEconomyOverlay = new EconomyOverlayManager(this, new EconomyOverlayManager.Callbacks() {
            @Override
            public void onEconAction(JSONObject payload) {
                if (payload == null) return;
                try {
                    nativeEconAction(payload.toString().getBytes(StandardCharsets.UTF_8));
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeEconAction unavailable", e);
                } catch (Throwable t) {
                    Log.e(TAG, "onEconAction error", t);
                }
            }

            @Override
            public void onVisibilityChanged(boolean visible) {
                if (visible) {
                    setHudAndSnow(false);
                } else {
                    if (mHud != null && mHudStarted
                            && (mAuthOverlay == null || !mAuthOverlay.isVisible())
                            && (mFamilyOverlay == null || !mFamilyOverlay.isVisible())
                            && (mEconomyOverlay == null || !mEconomyOverlay.isVisible())
                            && (mAdminOverlay == null || !mAdminOverlay.isVisible())
                            && (mTablet == null || !mTablet.isVisible())
                            && (mCleanMap == null || !mCleanMap.isVisible())) {
                        setHudAndSnow(true);
                    }
                }
                try {
                    nativeSetEconVisible(visible);
                } catch (UnsatisfiedLinkError e) {
                    Log.w(TAG, "nativeSetEconVisible unavailable", e);
                }
            }

            @Override
            public void onOpenTablet() {
                try { nativeOpenPause(); } catch (UnsatisfiedLinkError ignored) {}
            }

            @Override
            public void onOpenStats() {
                try {
                    nativeSendTabletAction("{\"app\":\"info\"}".getBytes(StandardCharsets.UTF_8));
                } catch (UnsatisfiedLinkError ignored) {}
            }
        });

        mAttachEdit = new AttachEdit(this);

        mDialog = new DialogManager(this);

        mKeyboard = new CustomKeyboard(this);

        mLoadingScreen = new LoadingScreen(this);

        instance = this;

        try {
            initializeSAMP();
        } catch (UnsatisfiedLinkError e5) {
            Log.e(TAG, e5.getMessage());
        }

        preloadSkyboxAssets();
        preloadHudIcons();
    }

    private void preloadHudIcons() {
        final String[] files = {
            "hud_icons/run.png",
            "hud_icons/jump.png",
            "hud_icons/crouch.png",
            "hud_icons/fist.png",
            "hud_icons/shoot.png",
            "hud_icons/reload.png",
            "hud_icons/swap_gun.png",
            "hud_icons/enter_car.png",
            "hud_icons/exit_car.png",
            "hud_icons/steer_left.png",
            "hud_icons/steer_right.png",
            "hud_icons/gas.png",
            "hud_icons/brake.png",
            "hud_icons/handbrake.png",
            "hud_icons/horn.png",
            "hud_icons/camera.png",
            "hud_icons/dive.png",
            "hud_icons/parachute.png",
            "hud_icons/aim.png"
        };
        Thread t = new Thread(() -> {
            for (int slot = 0; slot < files.length; slot++) {
                if (Thread.currentThread().isInterrupted() || isDestroyed()) {
                    break;
                }
                try (InputStream is = getAssets().open(files[slot])) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    opts.inScaled = false;
                    opts.inPremultiplied = false;
                    Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
                    if (bmp != null) {
                        if (Thread.currentThread().isInterrupted() || isDestroyed()) {
                            bmp.recycle();
                            break;
                        }
                        int w = bmp.getWidth();
                        int h = bmp.getHeight();
                        ByteBuffer buf = ByteBuffer.allocate(bmp.getByteCount());
                        bmp.copyPixelsToBuffer(buf);
                        bmp.recycle();
                        try {
                            nativeUploadHudIcon(slot, w, h, buf.array());
                        } catch (UnsatisfiedLinkError e) {
                            Log.w(TAG, "nativeUploadHudIcon unavailable", e);
                            break;
                        }
                    }
                } catch (Throwable ex) {
                    Log.w(TAG, "HUD icon load failed for " + files[slot], ex);
                }
            }
        }, "HudIconLoader");
        t.setDaemon(true);
        mHudIconThread = t;
        t.start();
    }

    private void preloadSkyboxAssets() {
        final String[] files = {"skybox/day.png", "skybox/dusk.png", "skybox/night.png"};
        Thread t = new Thread(() -> {
            for (int slot = 0; slot < files.length; slot++) {
                if (Thread.currentThread().isInterrupted() || isDestroyed()) {
                    break;
                }
                try (InputStream is = getAssets().open(files[slot])) {
                    BitmapFactory.Options opts = new BitmapFactory.Options();
                    opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    opts.inScaled = false;
                    opts.inPremultiplied = false;
                    Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
                    if (bmp != null) {
                        if (Thread.currentThread().isInterrupted() || isDestroyed()) {
                            bmp.recycle();
                            break;
                        }
                        int w = bmp.getWidth();
                        int h = bmp.getHeight();
                        ByteBuffer buf = ByteBuffer.allocate(bmp.getByteCount());
                        bmp.copyPixelsToBuffer(buf);
                        bmp.recycle();
                        try {
                            nativeUploadSkyboxTex(slot, w, h, buf.array());
                        } catch (UnsatisfiedLinkError e) {
                            Log.w(TAG, "nativeUploadSkyboxTex unavailable", e);
                            break;
                        }
                    }
                } catch (Throwable ex) {
                    Log.w(TAG, "Skybox load failed for " + files[slot], ex);
                }
            }
        }, "SkyboxLoader");
        t.setDaemon(true);
        mSkyboxThread = t;
        t.start();
    }

    private native void initializeSAMP();



    @Override
    public void onStart() {
        Log.i(TAG, "**** onStart");
        super.onStart();
    }

    @Override
    public void onRestart() {
        Log.i(TAG, "**** onRestart");
        super.onRestart();
    }

    @Override
    public void onResume() {
        Log.i(TAG, "**** onResume");
        super.onResume();
        try {
            nativeSetAppPaused(false);
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "nativeSetAppPaused unavailable", e);
        }
        FullscreenHelper.apply(this);
        if (mHeightProvider != null && getWindow() != null) {
            mHeightProvider.init(getWindow().getDecorView());
        }
    }

    private void showExitConfirmDialog() {
        if (mExitDialogShowing || isFinishing() || isDestroyed()) {
            return;
        }
        mExitDialogShowing = true;
        UpdateChecker.showObsidianDialog(
                this,
                "ВЫХОД",
                "Выйти из игры?",
                "Закрыть GREEN CITY RP и отключиться от сервера?",
                "Выйти",
                () -> {
                    mExitDialogShowing = false;
                    try {
                        nativeExitGame();
                    } catch (UnsatisfiedLinkError e) {
                        Log.w(TAG, "nativeExitGame unavailable", e);
                    }
                    exitGame();
                },
                "Остаться",
                () -> mExitDialogShowing = false,
                true
        );
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            FullscreenHelper.apply(this);
        } else if (mHud != null) {
            mHud.resetAimState();
        }
    }

    public native void onEventBackPressed();

    @Override
    public void onBackPressed() {
        if (mAuthOverlay != null && mAuthOverlay.isVisible()) {
            return;
        }
        if (mAdminOverlay != null && mAdminOverlay.handleBack()) {
            return;
        }
        if (mFamilyOverlay != null && mFamilyOverlay.handleBack()) {
            return;
        }
        if (mEconomyOverlay != null && mEconomyOverlay.handleBack()) {
            return;
        }
        if (mCleanMap != null && mCleanMap.handleBack()) {
            return;
        }
        if (mTablet != null && mTablet.handleBack()) {
            return;
        }
        if (mHudStarted) {
            showExitConfirmDialog();
            return;
        }
        onEventBackPressed();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (mAuthOverlay != null && mAuthOverlay.isVisible()) {
                return true;
            }
            if (mAdminOverlay != null && mAdminOverlay.handleBack()) {
                return true;
            }
            if (mFamilyOverlay != null && mFamilyOverlay.handleBack()) {
                return true;
            }
            if (mEconomyOverlay != null && mEconomyOverlay.handleBack()) {
                return true;
            }
            if (mCleanMap != null && mCleanMap.handleBack()) {
                return true;
            }
            if (mTablet != null && mTablet.handleBack()) {
                return true;
            }
            if (mHudStarted) {
                showExitConfirmDialog();
                return true;
            }
            onEventBackPressed();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onPause() {
        Log.i(TAG, "**** onPause");
        if (mHud != null) {
            mHud.resetAimState();
        }
        try {
            nativeSetAppPaused(true);
        } catch (UnsatisfiedLinkError e) {
            Log.w(TAG, "nativeSetAppPaused unavailable", e);
        }
        super.onPause();
    }

    @Override
    public void onStop() {
        Log.i(TAG, "**** onStop");
        super.onStop();
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "**** onDestroy");
        if (mSkyboxThread != null) {
            mSkyboxThread.interrupt();
            mSkyboxThread = null;
        }
        if (mHudIconThread != null) {
            mHudIconThread.interrupt();
            mHudIconThread = null;
        }
        if (mHud != null) {
            mHud.destroy();
        }
        if (mTablet != null) {
            mTablet.destroy();
        }
        if (mLoadingScreen != null) {
            mLoadingScreen.destroy();
        }
        if (mAuthOverlay != null) {
            mAuthOverlay.destroy();
        }
        if (mFamilyOverlay != null) {
            mFamilyOverlay.destroy();
        }
        if (mAdminOverlay != null) {
            mAdminOverlay.destroy();
        }
        if (mEconomyOverlay != null) {
            mEconomyOverlay.destroy();
        }
        if (mSnowOverlay != null) {
            mSnowOverlay.setActive(false);
        }
        if (mHeightProvider != null) {
            try {
                if (mHeightProvider.isShowing()) {
                    mHeightProvider.dismiss();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed dismissing HeightProvider", t);
            }
        }
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onHeightChanged(int orientation, int height) {
        if (mKeyboard != null) {
            mKeyboard.onHeightChanged(height);
        }
        if (mDialog != null) {
            mDialog.onHeightChanged(height);
        }
        if (mAuthOverlay != null) {
            mAuthOverlay.onHeightChanged(height);
        }
    }
}
