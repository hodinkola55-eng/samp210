package com.samp.mobile.launcher.fragments;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Toast;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.adapters.FavouriteServerAdapter;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.data.FavoritesInfo;
import com.samp.mobile.launcher.util.ButtonAnimator;
import com.samp.mobile.launcher.util.SAMPServerInfo;

import java.util.regex.Pattern;

public class ServerAddFragment extends Dialog {

    private static final Pattern HOST_PORT = Pattern.compile("^(((?!-)[A-Za-z0-9-]{1,63}(?<!-)\\.)+[A-Za-z]{2,6}|localhost|(([0-9]{1,3}\\.){3})[0-9]{1,3}):[0-9]{1,5}$");
    private static final Pattern HOST_ONLY = Pattern.compile("^(((?!-)[A-Za-z0-9-]{1,63}(?<!-)\\.)+[A-Za-z]{2,6}|localhost|(([0-9]{1,3}\\.){3})[0-9]{1,3})$");

    private final FavouriteServerAdapter mFavouriteServerAdapter;
    private final Activity activity;

    public ServerAddFragment(Activity a, FavouriteServerAdapter adapter) {
        super(a);
        this.activity = a;
        this.mFavouriteServerAdapter = adapter;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.alertdialog_addserver);
        if (getWindow() != null) {
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        EditText editText = findViewById(R.id.server_host);
        ImageView mClose = findViewById(R.id.server_close);

        findViewById(R.id.server_add).setOnTouchListener(new ButtonAnimator(getContext(), findViewById(R.id.server_add)));
        findViewById(R.id.server_add).setOnClickListener(view -> {
            String raw = editText.getText().toString().trim();
            if (!HOST_PORT.matcher(raw).matches() && !HOST_ONLY.matcher(raw).matches()) {
                Toast.makeText(activity, "Неверный адрес. Пример: " + Config.DEFAULT_HOST + ":" + Config.DEFAULT_PORT, Toast.LENGTH_LONG).show();
                return;
            }
            if (!raw.contains(":")) {
                raw += ":7777";
            }
            String[] parts = raw.split(":");
            String ip = parts[0];
            int port;
            try {
                port = Integer.parseInt(parts[1]);
                if (port < 1 || port > 65535) throw new NumberFormatException();
            } catch (NumberFormatException e) {
                Toast.makeText(activity, "Неверный порт (1–65535)", Toast.LENGTH_SHORT).show();
                return;
            }

            if (FavoritesInfo.IsServerExists(getContext(), 0, 0, ip, port, false)) {
                Toast.makeText(getContext(), "Этот сервер уже добавлен", Toast.LENGTH_SHORT).show();
                return;
            }

            FavoritesInfo.AddServer(getContext(), 0, 0, ip, port);
            FavoritesInfo.Save(getContext());
            if (activity instanceof MainActivity) {
                MainActivity ma = (MainActivity) activity;
                SAMPServerInfo info = new SAMPServerInfo(0, 0, ip + ":" + port, ip, port, 0, 0, 0, 0, 1, Config.DEFAULT_LANGUAGE);
                info.setFavorite(true);
                ma.getFavoriteServerList().add(info);
                ma.refreshFavoriteServers();
            }
            dismiss();
        });

        mClose.setOnClickListener(view -> dismiss());
    }
}
