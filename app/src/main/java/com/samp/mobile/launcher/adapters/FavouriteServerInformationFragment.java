package com.samp.mobile.launcher.adapters;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.data.FavoritesInfo;
import com.samp.mobile.launcher.util.ButtonAnimator;
import com.samp.mobile.launcher.util.SAMPServerInfo;

public class FavouriteServerInformationFragment extends Dialog {

    private final FavouriteServerAdapter mFavouriteServerAdapter;
    private final SAMPServerInfo sampServerInfo;
    private final int position;
    private final Activity act;

    public FavouriteServerInformationFragment(Activity a, FavouriteServerAdapter adapter, int position, SAMPServerInfo info) {
        super(a);
        this.act = a;
        this.mFavouriteServerAdapter = adapter;
        this.sampServerInfo = info;
        this.position = position;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.alertdialog_server);
        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        TextView mHostName = findViewById(R.id.server_hostname);
        TextView mIP = findViewById(R.id.server_ip);
        TextView mPort = findViewById(R.id.server_port);
        TextView mOnlineServer = findViewById(R.id.server_online);
        TextView mMode = findViewById(R.id.server_mode);
        TextView mLanguage = findViewById(R.id.server_language);
        ImageView mClose = findViewById(R.id.server_close);
        EditText mServerPassword = findViewById(R.id.server_password);
        Button mDelete = findViewById(R.id.save_favorites);

        mDelete.setVisibility(View.VISIBLE);
        mServerPassword.setVisibility(sampServerInfo.getHasPassword() ? View.VISIBLE : View.GONE);

        mHostName.setText(sampServerInfo.getServerName());
        mIP.setText(sampServerInfo.getAddress());
        mPort.setText(String.valueOf(sampServerInfo.getPort()));
        mOnlineServer.setText(sampServerInfo.getCurrentPlayerCount() + "/" + sampServerInfo.getMaxPlayerCount());
        mMode.setText(sampServerInfo.getServerMode());
        mLanguage.setText(sampServerInfo.getLanguage());

        mDelete.setOnTouchListener(new ButtonAnimator(getContext(), mDelete));
        mDelete.setOnClickListener(view -> {
            if (act instanceof MainActivity) {
                MainActivity ma = (MainActivity) act;
                if (position >= 0 && position < ma.getFavoriteServerList().size()) {
                    SAMPServerInfo target = ma.getFavoriteServerList().get(position);
                    FavoritesInfo.RemoveServer(getContext(), target.getAddress(), target.getPort());
                    FavoritesInfo.Save(getContext());
                    ma.getFavoriteServerList().remove(position);
                    ma.refreshFavoriteServers();
                }
            }
            dismiss();
        });

        Button mConnect = findViewById(R.id.server_connect);
        mConnect.setOnTouchListener(new ButtonAnimator(getContext(), mConnect));
        mConnect.setOnClickListener(view -> {
            dismiss();
            MainActivity.launchGame(act, sampServerInfo);
        });

        mClose.setOnClickListener(view -> dismiss());
    }
}
