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
    private boolean mSuppressNickWatcher = false;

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
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "ANDROID_KEYBOARD", checked);
            writeIni("gui", "androidkeyboard", checked ? "1" : "0");
        });

        mAimSwitch.setOnCheckedChangeListener((b, checked) -> {
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "AIM", checked);
            writeIni("client", "autoaim", checked ? "1" : "0");
        });

        mFPSSwitch.setOnCheckedChangeListener((b, checked) -> {
            new SharedPreferenceCore().setBoolean(requireContext().getApplicationContext(), "FPS_DISPLAY", checked);
            writeIni("gui", "fps", checked ? "1" : "0");
        });

        mMessagesSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = progress == 0 ? 6 : progress == 1 ? 9 : progress == 2 ? 12 : 15;
                new SharedPreferenceCore().setInt(requireContext().getApplicationContext(), "MESSAGE_COUNT", val);
                writeIni("gui", "ChatMaxMessages", String.valueOf(val));
                mMessagesText.setText(String.valueOf(val));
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
                new SharedPreferenceCore().setInt(requireContext().getApplicationContext(), "FPS_LIMIT", val);
                writeIni("gui", "FPSLimit", String.valueOf(val));
                mFPSText.setText(String.valueOf(val));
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

        mKeyboardSwitch.setChecked(sp.getBoolean(requireContext().getApplicationContext(), "ANDROID_KEYBOARD"));
        mAimSwitch.setChecked(sp.getBoolean(requireContext().getApplicationContext(), "AIM"));
        mFPSSwitch.setChecked(sp.getBoolean(requireContext().getApplicationContext(), "FPS_DISPLAY"));

        int fps = sp.getInt(requireContext(), "FPS_LIMIT", 60);
        mFPSSeekBar.setProgress(fps == 30 ? 0 : fps == 90 ? 2 : fps == 120 ? 3 : 1);
        mFPSText.setText(String.valueOf(fps));

        int msgCount = sp.getInt(requireContext(), "MESSAGE_COUNT", 9);
        mMessagesSeekBar.setProgress(msgCount == 6 ? 0 : msgCount == 12 ? 2 : msgCount == 15 ? 3 : 1);
        mMessagesText.setText(String.valueOf(msgCount));

        mVersionText.setText("v" + Config.getCurrentVersionName(requireContext()) + " (" + Config.getCurrentVersionCode(requireContext()) + ")");
        boolean hasCache = Config.hasGameCache(requireContext());
        mCacheStatusText.setText(hasCache ? "Установлен" : "Не найден");
        mCacheStatusText.setTextColor(Color.parseColor(hasCache ? "#10B981" : "#F59E0B"));
    }
}
