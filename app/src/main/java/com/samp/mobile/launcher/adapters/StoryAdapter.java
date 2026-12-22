package com.samp.mobile.launcher.adapters;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.samp.mobile.R;
import com.samp.mobile.launcher.data.StoryItem;

import java.util.ArrayList;
import java.util.List;

public class StoryAdapter extends RecyclerView.Adapter<StoryAdapter.ViewHolder> {

    private final Activity mActivity;
    private final List<StoryItem> mItems = new ArrayList<>();

    public StoryAdapter(Activity activity) {
        this.mActivity = activity;
    }

    public void setItems(List<StoryItem> items) {
        mItems.clear();
        if (items != null) {
            mItems.addAll(items);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_story, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        StoryItem item = mItems.get(position);
        if (TextUtils.isEmpty(item.badge)) {
            holder.badge.setVisibility(View.GONE);
        } else {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(item.badge);
        }
        holder.title.setText(item.title);
        holder.subtitle.setText(item.subtitle);

        if (!TextUtils.isEmpty(item.image)) {
            holder.image.setVisibility(View.VISIBLE);
            holder.scrim.setVisibility(View.VISIBLE);
            Glide.with(holder.image.getContext())
                    .load(item.image)
                    .centerCrop()
                    .into(holder.image);
        } else {
            holder.image.setVisibility(View.GONE);
            holder.scrim.setVisibility(View.GONE);
        }

        holder.itemView.setOnClickListener(v -> showStoryDialog(item));
    }

    private void showStoryDialog(StoryItem item) {
        if (mActivity == null || mActivity.isFinishing() || mActivity.isDestroyed()) {
            return;
        }
        Dialog dialog = new Dialog(mActivity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_story);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        ImageView image = dialog.findViewById(R.id.story_dialog_image);
        TextView badge = dialog.findViewById(R.id.story_dialog_badge);
        TextView title = dialog.findViewById(R.id.story_dialog_title);
        TextView subtitle = dialog.findViewById(R.id.story_dialog_subtitle);
        Button close = dialog.findViewById(R.id.story_dialog_close);
        Button action = dialog.findViewById(R.id.story_dialog_action);

        if (!TextUtils.isEmpty(item.image)) {
            image.setVisibility(View.VISIBLE);
            Glide.with(mActivity).load(item.image).centerCrop().into(image);
        } else {
            image.setVisibility(View.GONE);
        }

        if (TextUtils.isEmpty(item.badge)) {
            badge.setVisibility(View.GONE);
        } else {
            badge.setVisibility(View.VISIBLE);
            badge.setText(item.badge);
        }
        title.setText(item.title);
        subtitle.setText(item.subtitle);

        close.setOnClickListener(v -> dialog.dismiss());

        if (!TextUtils.isEmpty(item.actionUrl)) {
            action.setVisibility(View.VISIBLE);
            action.setText(TextUtils.isEmpty(item.actionLabel) ? "Открыть" : item.actionLabel);
            action.setOnClickListener(v -> {
                try {
                    mActivity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.actionUrl)));
                } catch (Exception ignored) {}
                dialog.dismiss();
            });
        } else {
            action.setVisibility(View.GONE);
        }

        dialog.show();
        if (dialog.getWindow() != null) {
            android.util.DisplayMetrics dm = mActivity.getResources().getDisplayMetrics();
            int targetW = Math.min((int) (500 * dm.density), (int) (dm.widthPixels * 0.80f));
            int maxH = (int) (dm.heightPixels * 0.82f);
            View root = dialog.findViewById(R.id.story_dialog_root);
            if (root != null) {
                root.measure(
                        View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                int targetH = Math.min(root.getMeasuredHeight(), maxH);
                dialog.getWindow().setLayout(targetW, Math.max(targetH, (int) (150 * dm.density)));
            } else {
                dialog.getWindow().setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        }
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        final View scrim;
        final TextView badge;
        final TextView title;
        final TextView subtitle;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            image = itemView.findViewById(R.id.story_image);
            scrim = itemView.findViewById(R.id.story_scrim);
            badge = itemView.findViewById(R.id.story_badge);
            title = itemView.findViewById(R.id.story_title);
            subtitle = itemView.findViewById(R.id.story_subtitle);
        }
    }
}
