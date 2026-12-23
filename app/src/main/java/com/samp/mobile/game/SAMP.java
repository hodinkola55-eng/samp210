package com.samp.mobile.game;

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
import com.samp.mobile.game.ui.hud.HudManager;
import com.samp.mobile.game.ui.hud.PauseMenuManager;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.SignatureChecker;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
@Obfuscate
public class SAMP extends GTASA implements CustomKeyboard.InputListener, HeightProvider.HeightListener {
    private static final String TAG = "SAMP";
    private static SAMP instance;
    private static boolean sCrashHandlerInstalled = false;

    private CustomKeyboard mKeyboard;
    private DialogManager mDialog;
    private HeightProvider mHeightProvider;

    private AttachEdit mAttachEdit;
    private LoadingScreen mLoadingScreen;
    private HudManager mHud;
    private PauseMenuManager mPauseMenu;

    public native void sendDialogResponse(int i, int i2, int i3, byte[] str);
    private native void nativeSetAimState(boolean enabled);
    private native void nativeCycleWeapon();
    private native void nativeToggleEngine();
    private native void nativeToggleLights();
    private native void nativeToggleLock();
    private native void nativeTriggerPadKey(int padKeyId);
    private native void nativeOpenPause();
    private native void nativeResumeGame();
    private native void nativeSetMapOpen(boolean open);
    private native void nativeExitGame();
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

    private boolean mHudStarted = false;

    private void setHudVisible(boolean visible) {
        mHudStarted = visible;
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.setVisible(visible);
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
            boolean aimActive
    ) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.update(hp, armour, money, wanted, weaponId, ammoClip, ammoTotal,
                        online, playerId, ping, inVehicle, speed, gear, carHp,
                        engineOn, lightsOn, locked, mileage, aimActive);
            }
        });
    }

    private void showHudNotify(String title, String text, int type) {
        runOnUiThread(() -> {
            if (mHud != null) {
                mHud.showNotify(title, text, type);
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

    private void showPauseMenu(boolean show, String nick, int playerId) {
        runOnUiThread(() -> {
            if (mPauseMenu == null) return;
            if (show) {
                if (mHud != null) mHud.setVisible(false);
                mPauseMenu.show(nick, playerId);
            } else {
                mPauseMenu.hide();
                if (mHud != null && mHudStarted) mHud.setVisible(true);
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
                    if (mHud != null) mHud.setVisible(false);
                }
                else {
                    if (mPauseMenu != null && mPauseMenu.isVisible()) {
                        return;
                    }
                    if (mDialog != null && mDialog.isShow)
                        mDialog.showWithOldContent();
                    if (mAttachEdit != null && mAttachEdit.isShow)
                        mAttachEdit.showWithoutReset();
                    if (mHud != null && mHudStarted) mHud.setVisible(true);
                }
            }
        });
    }

    public void exitGame(){
        FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(false);

        finishAndRemoveTask();
        System.exit(0);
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
                } catch (Throwable ignored) {
                } finally {
                    if (fw != null) {
                        try {
                            fw.close();
                        } catch (Throwable ignored) {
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
        super.onCreate(savedInstanceState);

        //if(!SignatureChecker.isSignatureValid(this, getPackageName()))
        //{
            //Toast.makeText(this, "Use original launcher! No remake", Toast.LENGTH_LONG).show();
            //return;
        //}

        mHeightProvider = new HeightProvider(this).setHeightListener(this);

        mHud = new HudManager(this, new HudManager.Callbacks() {
            @Override
            public void onCycleWeapon() {
                try {
                    nativeCycleWeapon();
                } catch (UnsatisfiedLinkError ignored) {
                }
            }

            @Override
            public void onSetAim(boolean enabled) {
                try {
                    nativeSetAimState(enabled);
                } catch (UnsatisfiedLinkError ignored) {
                }
            }

            @Override
            public void onToggleEngine() {
                try {
                    nativeToggleEngine();
                } catch (UnsatisfiedLinkError ignored) {
                }
            }

            @Override
            public void onToggleLights() {
                try {
                    nativeToggleLights();
                } catch (UnsatisfiedLinkError ignored) {
                }
            }

            @Override
            public void onToggleLock() {
                try {
                    nativeToggleLock();
                } catch (UnsatisfiedLinkError ignored) {
                }
            }

            @Override
            public void onTriggerPadKey(int padKeyId) {
                try {
                    nativeTriggerPadKey(padKeyId);
                } catch (UnsatisfiedLinkError ignored) {
                }
            }
        });

        mPauseMenu = new PauseMenuManager(this, new PauseMenuManager.Callbacks() {
            @Override
            public void onResumeGame() {
                try { nativeResumeGame(); } catch (UnsatisfiedLinkError ignored) {}
            }

            @Override
            public void onSetMapOpen(boolean open) {
                try { nativeSetMapOpen(open); } catch (UnsatisfiedLinkError ignored) {}
            }

            @Override
            public void onExitGame() {
                try { nativeExitGame(); } catch (UnsatisfiedLinkError ignored) {}
                exitGame();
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
        FullscreenHelper.apply(this);
        if (mHeightProvider != null && getWindow() != null) {
            mHeightProvider.init(getWindow().getDecorView());
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            FullscreenHelper.apply(this);
        }
    }

    public native void onEventBackPressed();

    @Override
    public void onBackPressed() {
        if (mPauseMenu != null && mPauseMenu.handleBack()) {
            return;
        }
        if (mHudStarted) {
            try { nativeOpenPause(); } catch (UnsatisfiedLinkError ignored) {}
            return;
        }
        onEventBackPressed();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (mPauseMenu != null && mPauseMenu.handleBack()) {
                return true;
            }
            if (mHudStarted) {
                try { nativeOpenPause(); } catch (UnsatisfiedLinkError ignored) {}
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
        if (mHud != null) {
            mHud.destroy();
        }
        if (mPauseMenu != null) {
            mPauseMenu.destroy();
        }
        if (mLoadingScreen != null) {
            mLoadingScreen.destroy();
        }
        if (mHeightProvider != null) {
            try {
                if (mHeightProvider.isShowing()) {
                    mHeightProvider.dismiss();
                }
            } catch (Throwable ignored) {
            }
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
    }
}
