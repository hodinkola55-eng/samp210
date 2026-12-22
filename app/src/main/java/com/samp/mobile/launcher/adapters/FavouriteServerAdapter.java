package com.samp.mobile.launcher.adapters;

import android.app.Activity;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.recyclerview.widget.RecyclerView;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.config.Config;
import com.samp.mobile.launcher.util.ButtonAnimator;
import com.samp.mobile.launcher.util.SAMPServerInfo;

public class FavouriteServerAdapter extends RecyclerView.Adapter<FavouriteServerAdapter.ViewHolder> {

    private final Context mActivity;

    public FavouriteServerAdapter(Activity activity) {
        mActivity = activity;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.server_item, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        int pos = holder.getAdapterPosition();
        if (pos == RecyclerView.NO_POSITION) return;
        MainActivity ma = (MainActivity) mActivity;
        if (pos >= ma.getFavoriteServerList().size()) return;
        SAMPServerInfo info = ma.getFavoriteServerList().get(pos);

        holder.mPassword.setImageResource(info.getHasPassword() ? R.drawable.ic_password_on : R.drawable.ic_password_off);
        holder.mServerNameText.setText(info.getServerName());
        holder.mOnlineText.setText(info.getCurrentPlayerCount() + "/" + info.getMaxPlayerCount());
        holder.mServerIP.setText(info.getAddress() + ":" + info.getPort());
        holder.mMode.setText(info.getServerMode());

        holder.mLayout.setOnTouchListener(new ButtonAnimator(mActivity, holder.mLayout));
        holder.mLayout.setOnClickListener(view -> {
            int curPos = holder.getAdapterPosition();
            if (curPos == RecyclerView.NO_POSITION || curPos >= ma.getFavoriteServerList().size()) return;
            SAMPServerInfo selected = ma.getFavoriteServerList().get(curPos);
            Config.sSelectedServer = selected;
            ma.notifyHomeChanged();
            FavouriteServerInformationFragment dialog = new FavouriteServerInformationFragment((Activity) mActivity, FavouriteServerAdapter.this, curPos, selected);
            dialog.show();
        });
    }

    @Override
    public int getItemCount() {
        return ((MainActivity) mActivity).getFavoriteServerList().size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        public final ImageView mPassword;
        public final TextView mServerIP;
        public final TextView mServerNameText;
        public final TextView mOnlineText;
        public final TextView mMode;
        public final ConstraintLayout mLayout;

        public ViewHolder(View view) {
            super(view);
            mLayout = view.findViewById(R.id.server_item_layout);
            mServerIP = view.findViewById(R.id.textView16);
            mPassword = view.findViewById(R.id.password);
            mServerNameText = view.findViewById(R.id.textView6);
            mOnlineText = view.findViewById(R.id.online_text);
            mMode = view.findViewById(R.id.textView18);
        }
    }
}
