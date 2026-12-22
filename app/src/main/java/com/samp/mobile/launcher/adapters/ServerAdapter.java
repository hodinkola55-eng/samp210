package com.samp.mobile.launcher.adapters;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;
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

public class ServerAdapter extends RecyclerView.Adapter<ServerAdapter.ViewHolder> {

    private final Context mContext;
    private final int pagePosition;

    public ServerAdapter(Context context, int page) {
        mContext = context;
        pagePosition = page;
    }

    public int getPagePosition() {
        return pagePosition;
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
        MainActivity ma = (MainActivity) mContext;
        if (pos >= ma.getServerList().size()) return;
        SAMPServerInfo info = ma.getServerList().get(pos);

        if (info.getHasPassword()) {
            holder.mPassword.setVisibility(View.VISIBLE);
            holder.mPassword.setImageResource(R.drawable.ic_password_on);
        } else {
            holder.mPassword.setVisibility(View.GONE);
        }

        holder.mServerNameText.setText(info.getServerName());
        holder.mOnlineText.setText(info.getCurrentPlayerCount() + " / " + info.getMaxPlayerCount());
        holder.mServerIP.setText(info.getAddress() + ":" + info.getPort());
        holder.mMode.setText(Config.PROJECT_NAME + " · " + info.getServerMode());

        String badge = ma.getServerBadge(info);
        if (!TextUtils.isEmpty(badge)) {
            holder.mBadge.setText(badge);
            holder.mBadge.setVisibility(View.VISIBLE);
        } else {
            holder.mBadge.setVisibility(View.GONE);
        }

        holder.mLayout.setOnTouchListener(new ButtonAnimator(mContext, holder.mLayout));
        holder.mLayout.setOnClickListener(view -> {
            int curPos = holder.getAdapterPosition();
            if (curPos == RecyclerView.NO_POSITION || curPos >= ma.getServerList().size()) return;
            SAMPServerInfo selected = ma.getServerList().get(curPos);
            Config.sSelectedServer = selected;
            ma.notifyHomeChanged();
            ServerInformationFragment dialog = new ServerInformationFragment((Activity) mContext, ServerAdapter.this, curPos, selected);
            dialog.show();
        });
    }

    public void refreshServers() {
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return ((MainActivity) mContext).getServerList().size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        public final ImageView mPassword;
        public final TextView mServerIP;
        public final TextView mServerNameText;
        public final TextView mOnlineText;
        public final TextView mMode;
        public final TextView mBadge;
        public final ConstraintLayout mLayout;

        public ViewHolder(View view) {
            super(view);
            mLayout = view.findViewById(R.id.server_item_layout);
            mServerIP = view.findViewById(R.id.textView16);
            mPassword = view.findViewById(R.id.password);
            mServerNameText = view.findViewById(R.id.textView6);
            mOnlineText = view.findViewById(R.id.online_text);
            mMode = view.findViewById(R.id.textView18);
            mBadge = view.findViewById(R.id.server_item_badge);
        }
    }
}
