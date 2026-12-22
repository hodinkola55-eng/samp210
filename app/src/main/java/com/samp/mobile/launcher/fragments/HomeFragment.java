package com.samp.mobile.launcher.fragments;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.adapters.StoryAdapter;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.util.ButtonAnimator;
import com.samp.mobile.launcher.util.SAMPServerInfo;
import com.samp.mobile.launcher.util.UpdateChecker;

public class HomeFragment extends Fragment {

    private StoryAdapter mStoryAdapter;
    private View mStoriesSection;
    private EditText mNickInput;
    private TextView mNickStatus;
    private ImageView mNickClear;
    private TextView mServerName;
    private TextView mServerAddr;
    private TextView mServerOnline;
    private TextView mServerBadge;
    private TextView mServerAction;
    private TextView mCacheHint;
    private LinearLayout mLinksRow;
    private TextView mLinkTg;
    private TextView mLinkDc;
    private TextView mLinkWeb;
    private boolean mSuppressWatcher = false;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_home, container, false);

        TextView versionBadge = view.findViewById(R.id.home_version_badge);
        versionBadge.setText("v" + Config.getCurrentVersionName(requireContext()));
        versionBadge.setOnClickListener(v -> UpdateChecker.checkAndPromptFromSettings(requireActivity()));

        mStoriesSection = view.findViewById(R.id.home_stories_section);
        RecyclerView storiesRv = view.findViewById(R.id.stories_recycler);
        storiesRv.setLayoutManager(new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        mStoryAdapter = new StoryAdapter(requireActivity());
        storiesRv.setAdapter(mStoryAdapter);

        mServerName = view.findViewById(R.id.home_server_name);
        mServerAddr = view.findViewById(R.id.home_server_addr);
        mServerOnline = view.findViewById(R.id.home_server_online);
        mServerBadge = view.findViewById(R.id.home_server_badge);
        mServerAction = view.findViewById(R.id.home_server_action);
        View serverCard = view.findViewById(R.id.home_server_card);
        serverCard.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).switchToTab(1);
            }
        });

        mNickInput = view.findViewById(R.id.home_nickname_input);
        mNickStatus = view.findViewById(R.id.home_nick_status);
        mNickClear = view.findViewById(R.id.home_nick_clear);
        mCacheHint = view.findViewById(R.id.home_cache_hint);

        mLinksRow = view.findViewById(R.id.home_links_row);
        mLinkTg = view.findViewById(R.id.link_telegram);
        mLinkDc = view.findViewById(R.id.link_discord);
        mLinkWeb = view.findViewById(R.id.link_website);

        mNickClear.setOnClickListener(v -> mNickInput.setText(""));
        mNickInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                MainActivity.hideKeyboard(requireActivity());
                mNickInput.clearFocus();
                return true;
            }
            return false;
        });
        mNickInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (mSuppressWatcher || getContext() == null) return;
                String nick = s.toString().trim();
                updateNickStatus(nick);
                Config.saveNickname(requireContext(), nick);
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        Button playBtn = view.findViewById(R.id.home_play_btn);
        playBtn.setOnTouchListener(new ButtonAnimator(getContext(), playBtn));
        playBtn.setOnClickListener(v -> onPlayClicked());

        mCacheHint.setOnClickListener(v -> {
            if (getActivity() != null) {
                UpdateChecker.openCacheInstaller(getActivity());
            }
        });

        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).registerHomeFragment(this);
        }

        refreshUi();
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshUi();
    }

    @Override
    public void onDestroyView() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).unregisterHomeFragment(this);
        }
        super.onDestroyView();
    }

    public void refreshUi() {
        if (getContext() == null || !isAdded()) return;

        // Sync nickname from settings.ini / prefs
        String savedNick = Config.loadNickname(requireContext());
        if (mNickInput != null && !savedNick.equals(mNickInput.getText().toString())) {
            mSuppressWatcher = true;
            mNickInput.setText(savedNick);
            mNickInput.setSelection(savedNick.length());
            mSuppressWatcher = false;
        }
        updateNickStatus(savedNick);

        // Selected server
        SAMPServerInfo server = Config.getSelectedServer(requireContext());
        if (mServerName != null) {
            mServerName.setText(TextUtils.isEmpty(server.getServerName()) ? Config.DEFAULT_SERVER_NAME : server.getServerName());
            mServerAddr.setText(server.getAddress() + ":" + server.getPort());
            mServerOnline.setText(server.getCurrentPlayerCount() + " / " + server.getMaxPlayerCount());
            mServerBadge.setVisibility(View.GONE);
        }

        // Stories
        if (getActivity() instanceof MainActivity && mStoryAdapter != null) {
            MainActivity ma = (MainActivity) getActivity();
            mStoryAdapter.setItems(ma.getStoriesList());
            mStoriesSection.setVisibility(ma.getStoriesList().isEmpty() ? View.GONE : View.VISIBLE);
            String badge = ma.getServerBadge(server);
            if (!TextUtils.isEmpty(badge)) {
                mServerBadge.setText(badge);
                mServerBadge.setVisibility(View.VISIBLE);
            }
            if (mServerAction != null) {
                mServerAction.setText(ma.getServerList().size() > 1 ? "Сменить ›" : "Онлайн");
            }
        }

        // Cache status hint
        if (mCacheHint != null) {
            boolean hasCache = Config.hasGameCache(requireContext());
            if (!hasCache && Config.hasRemoteCacheSource()) {
                mCacheHint.setText("Кэш не установлен — нажмите, чтобы скачать");
                mCacheHint.setVisibility(View.VISIBLE);
            } else {
                mCacheHint.setVisibility(View.GONE);
            }
        }

        // Social links
        bindLink(mLinkTg, Config.sLinkTelegram);
        bindLink(mLinkDc, Config.sLinkDiscord);
        bindLink(mLinkWeb, Config.sLinkWebsite);
        boolean anyLink = !TextUtils.isEmpty(Config.sLinkTelegram)
                || !TextUtils.isEmpty(Config.sLinkDiscord)
                || !TextUtils.isEmpty(Config.sLinkWebsite);
        mLinksRow.setVisibility(anyLink ? View.VISIBLE : View.GONE);
    }

    private void bindLink(TextView view, String url) {
        if (view == null) return;
        if (TextUtils.isEmpty(url)) {
            view.setVisibility(View.GONE);
            return;
        }
        view.setVisibility(View.VISIBLE);
        view.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
                Toast.makeText(getContext(), "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void updateNickStatus(String nick) {
        if (mNickStatus == null || mNickClear == null) return;
        mNickClear.setVisibility(TextUtils.isEmpty(nick) ? View.GONE : View.VISIBLE);
        if (TextUtils.isEmpty(nick)) {
            mNickStatus.setText("Имя_Фамилия");
            mNickStatus.setTextColor(Color.parseColor("#6B7686"));
        } else if (Config.isValidNickname(nick)) {
            mNickStatus.setText("Готов к входу");
            mNickStatus.setTextColor(Color.parseColor("#10B981"));
        } else {
            mNickStatus.setText("3–20 симв. (латиница, _)");
            mNickStatus.setTextColor(Color.parseColor("#F59E0B"));
        }
    }

    private void onPlayClicked() {
        if (getActivity() == null) return;
        MainActivity.hideKeyboard(getActivity());
        String nick = mNickInput.getText().toString().trim();
        if (!Config.isValidNickname(nick)) {
            mNickInput.requestFocus();
            Toast.makeText(getContext(), "Введите корректный ник (3–20 символов, латиница и _)", Toast.LENGTH_LONG).show();
            return;
        }
        Config.saveNickname(requireContext(), nick);
        SAMPServerInfo server = Config.getSelectedServer(requireContext());
        MainActivity.launchGame(requireActivity(), server);
    }
}
