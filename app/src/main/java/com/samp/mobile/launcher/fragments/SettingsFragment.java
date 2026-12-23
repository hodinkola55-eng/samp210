package com.samp.mobile.launcher.fragments;

import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.util.ConfigValidator;
import com.samp.mobile.launcher.util.SharedPreferenceCore;
import com.samp.mobile.launcher.util.UpdateChecker;

import org.ini4j.Wini;

import java.io.File;
import java.io.IOException;

public class SettingsFragment extends Fragment {

    private EditText mNickName;
    private SwitchCompat mKeyboardSwitch;
    private SwitchCompat mAimSwitch;
    private SwitchCompat mFPSSwitch;
    private SeekBar mMessagesSeekBar;
    private TextView mMessagesText;
    private SeekBar mFPSSeekBar;
    private TextView mFPSText;
    private TextView mVersionText;
    private TextView mCacheStatusText;
    private final TextView[] mPresetBtns = new TextView[4];
    private final TextView[] mAtmoBtns = new TextView[4];
    private int mGfxPreset = 2;
    private int mAtmo = 2;
    private boolean mSuppressNickWatcher = false;
    private boolean mSuppressUi = false;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_settings, container, false);
        MainActivity.hideKeyboard(getActivity());

        mNickName = view.findViewById(R.id.settings_nickname);
        mKeyboardSwitch = view.findViewById(R.id.keyboard_switch);
        mFPSSwitch = view.findViewById(R.id.fps_switch);
        mAimSwitch = view.findViewById(R.id.voice_switch);
        mMessagesSeekBar = view.findViewById(R.id.messages_seekbar);
        mMessagesText = view.findViewById(R.id.messages_count);
        mFPSSeekBar = view.findViewById(R.id.fps_seekbar);
        mFPSText = view.findViewById(R.id.fps_count);
        mVersionText = view.findViewById(R.id.settings_version_text);
        mCacheStatusText = view.findViewById(R.id.settings_cache_status);
        mPresetBtns[0] = view.findViewById(R.id.l_preset_0);
        mPresetBtns[1] = view.findViewById(R.id.l_preset_1);
        mPresetBtns[2] = view.findViewById(R.id.l_preset_2);
        mPresetBtns[3] = view.findViewById(R.id.l_preset_3);
        mAtmoBtns[0] = view.findViewById(R.id.l_atmo_0);
        mAtmoBtns[1] = view.findViewById(R.id.l_atmo_1);
        mAtmoBtns[2] = view.findViewById(R.id.l_atmo_2);
        mAtmoBtns[3] = view.findViewById(R.id.l_atmo_3);

        for (int i = 0; i < 4; i++) {
            final int p = i;
            mPresetBtns[i].setOnClickListener(v -> applyGfxPreset(p));
            mAtmoBtns[i].setOnClickListener(v -> {
                mAtmo = p;
                writeIni("graphics", "atmosphere", String.valueOf(p));
                syncGfxChips();
            });
        }

        ConfigValidator.validateConfigFiles(requireContext());

        mNickName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (mSuppressNickWatcher || getContext() == null) return;
                Config.saveNickname(requireContext(), s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        mKeyboardSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (mSuppressUi || getContext() == null) return;
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "ANDROID_KEYBOARD", checked);
            writeIni("gui", "androidkeyboard", checked ? "1" : "0");
        });

        mAimSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (mSuppressUi || getContext() == null) return;
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "AIM", checked);
            writeIni("client", "autoaim", checked ? "1" : "0");
        });

        mFPSSwitch.setOnCheckedChangeListener((b, checked) -> {
            if (mSuppressUi || getContext() == null) return;
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "FPS_DISPLAY", checked);
            writeIni("gui", "fps", checked ? "1" : "0");
        });

        mMessagesSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = progress == 0 ? 6 : progress == 1 ? 9 : progress == 2 ? 12 : 15;
                mMessagesText.setText(String.valueOf(val));
                if (mSuppressUi || !fromUser || getContext() == null) return;
                new SharedPreferenceCore().setInt(requireContext().getApplicationContext(), "MESSAGE_COUNT", val);
                writeIni("gui", "ChatMaxMessages", String.valueOf(val));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        mFPSSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = progress == 0 ? 30 : progress == 1 ? 60 : progress == 2 ? 90 : 120;
                mFPSText.setText(String.valueOf(val));
                if (mSuppressUi || !fromUser || getContext() == null) return;
                new SharedPreferenceCore().setInt(requireContext().getApplicationContext(), "FPS_LIMIT", val);
                writeIni("gui", "FPSLimit", String.valueOf(val));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        Button checkUpdateBtn = view.findViewById(R.id.btn_check_update);
        checkUpdateBtn.setOnClickListener(v -> {
            if (getActivity() != null) {
                UpdateChecker.checkAndPromptFromSettings(getActivity());
            }
        });

        Button reinstallCacheBtn = view.findViewById(R.id.btn_reinstall_cache);
        reinstallCacheBtn.setOnClickListener(v -> {
            if (getActivity() != null) {
                UpdateChecker.openCacheInstaller(getActivity());
            }
        });

        return view;
    }

    private void applyGfxPreset(int preset) {
        mGfxPreset = preset;
        int res = 90, dd = 85, sh = 2, cr = 2, fx = 2, bri = 62, atmo = 2, boost = 55;
        if (preset == 0) { res = 60; dd = 45; sh = 0; cr = 0; fx = 0; bri = 60; atmo = 0; boost = 35; }
        else if (preset == 1) { res = 80; dd = 65; sh = 1; cr = 1; fx = 1; bri = 60; atmo = 2; boost = 45; }
        else if (preset == 3) { res = 100; dd = 100; sh = 2; cr = 3; fx = 3; bri = 64; atmo = 1; boost = 75; }
        mAtmo = atmo;
        try {
            ConfigValidator.validateConfigFiles(requireContext());
            File file = new File(requireContext().getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                wini.put("graphics", "preset", preset);
                wini.put("graphics", "resolution", res);
                wini.put("graphics", "draw_distance", dd);
                wini.put("graphics", "shadows", sh);
                wini.put("graphics", "car_reflections", cr);
                wini.put("graphics", "fx_quality", fx);
                wini.put("graphics", "brightness", bri);
                wini.put("graphics", "atmosphere", atmo);
                wini.put("graphics", "color_boost", boost);
                wini.store();
            }
        } catch (IOException ignored) {}
        syncGfxChips();
    }

    private void syncGfxChips() {
        for (int i = 0; i < 4; i++) {
            boolean pa = (mGfxPreset == i);
            mPresetBtns[i].setBackgroundResource(pa ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            mPresetBtns[i].setTextColor(Color.parseColor(pa ? "#34D399" : "#9AA5B4"));
            boolean aa = (mAtmo == i);
            mAtmoBtns[i].setBackgroundResource(aa ? R.drawable.gc_chip_active : R.drawable.gc_chip_idle);
            mAtmoBtns[i].setTextColor(Color.parseColor(aa ? "#34D399" : "#9AA5B4"));
        }
    }

    private void writeIni(String section, String key, String value) {
        try {
            ConfigValidator.validateConfigFiles(requireContext());
            File file = new File(requireContext().getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                wini.put(section, key, value);
                wini.store();
            }
        } catch (IOException ignored) {}
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getContext() == null) return;

        SharedPreferenceCore sp = new SharedPreferenceCore();
        String nick = Config.loadNickname(requireContext());
        if (!nick.equals(mNickName.getText().toString())) {
            mSuppressNickWatcher = true;
            mNickName.setText(nick);
            mSuppressNickWatcher = false;
        }

        mSuppressUi = true;
        boolean androidKb = true;
        boolean autoAim = false;
        boolean fpsDisplay = false;
        int fps = 60;
        int msgCount = 9;
        try {
            File file = new File(requireContext().getExternalFilesDir(null), "SAMP/settings.ini");
            if (file.exists()) {
                Wini wini = new Wini(file);
                androidKb = parseIniBool(wini.get("gui", "androidkeyboard"), true);
                autoAim = parseIniBool(wini.get("client", "autoaim"), false);
                fpsDisplay = parseIniBool(wini.get("gui", "fps"), false);
                fps = parseIniInt(wini.get("gui", "FPSLimit"), 60);
                msgCount = parseIniInt(wini.get("gui", "ChatMaxMessages"), 9);
                mGfxPreset = parseIniInt(wini.get("graphics", "preset"), 2);
                mAtmo = parseIniInt(wini.get("graphics", "atmosphere"), 2);
            }
        } catch (Exception ignored) {}

        mKeyboardSwitch.setChecked(androidKb);
        mAimSwitch.setChecked(autoAim);
        mFPSSwitch.setChecked(fpsDisplay);

        mFPSSeekBar.setProgress(fps == 30 ? 0 : fps == 90 ? 2 : fps == 120 ? 3 : 1);
        mFPSText.setText(String.valueOf(fps));

        mMessagesSeekBar.setProgress(msgCount == 6 ? 0 : msgCount == 12 ? 2 : msgCount == 15 ? 3 : 1);
        mMessagesText.setText(String.valueOf(msgCount));

        mVersionText.setText("v" + Config.getCurrentVersionName(requireContext()) + " (" + Config.getCurrentVersionCode(requireContext()) + ")");
        boolean hasCache = Config.hasGameCache(requireContext());
        mCacheStatusText.setText(hasCache ? "Установлен" : "Не найден");
        mCacheStatusText.setTextColor(Color.parseColor(hasCache ? "#10B981" : "#F59E0B"));

        syncGfxChips();
        mSuppressUi = false;
    }

    private static boolean parseIniBool(String v, boolean def) {
        if (v == null || v.trim().isEmpty()) return def;
        v = v.trim();
        if ("1".equals(v) || "true".equalsIgnoreCase(v)) return true;
        if ("0".equals(v) || "false".equalsIgnoreCase(v)) return false;
        return def;
    }

    private static int parseIniInt(String v, int def) {
        if (v == null || v.trim().isEmpty()) return def;
        try { return Integer.parseInt(v.trim()); } catch (Exception e) { return def; }
    }
}
