package com.samp.mobile.game.ui.hud;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.samp.mobile.R;

import java.util.Locale;

public class CleanMapManager {

    public interface Callbacks {
        void onCloseMap();
        void onZoomMap(int delta);
        void onRecenterPlayer();
        void onClearWaypoint();
        void onSetShowHouses(boolean show);
    }

    private final Callbacks mCallbacks;
    private final FrameLayout mRoot;
    private final TextView mRoutePill;
    private final TextView mHousesBtn;
    private final TextView mClearBtn;

    private boolean mVisible = false;
    private boolean mShowHouses = true;

    public CleanMapManager(Activity activity, Callbacks callbacks) {
        mCallbacks = callbacks;
        mRoot = (FrameLayout) activity.getLayoutInflater().inflate(R.layout.clean_map_overlay, null);
        activity.addContentView(mRoot, new FrameLayout.LayoutParams(-1, -1));

        mRoutePill = mRoot.findViewById(R.id.cmap_route_pill);
        mHousesBtn = mRoot.findViewById(R.id.cmap_btn_houses);
        mClearBtn = mRoot.findViewById(R.id.cmap_btn_clear);

        mRoot.findViewById(R.id.cmap_btn_back).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onCloseMap();
        });
        mRoot.findViewById(R.id.cmap_btn_zoom_in).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onZoomMap(1);
        });
        mRoot.findViewById(R.id.cmap_btn_zoom_out).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onZoomMap(-1);
        });
        mRoot.findViewById(R.id.cmap_btn_center).setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onRecenterPlayer();
        });
        mClearBtn.setOnClickListener(v -> {
            if (mCallbacks != null) mCallbacks.onClearWaypoint();
        });
        mHousesBtn.setOnClickListener(v -> {
            mShowHouses = !mShowHouses;
            updateHousesUi();
            if (mCallbacks != null) mCallbacks.onSetShowHouses(mShowHouses);
        });
        updateHousesUi();
    }

    private void updateHousesUi() {
        mHousesBtn.setBackgroundResource(mShowHouses ? R.drawable.gc_map_pill_active : R.drawable.gc_map_pill);
        mHousesBtn.setTextColor(Color.parseColor(mShowHouses ? "#FF6EF0A9" : "#FF9EB0B5"));
    }

    public void updateRouteStatus(boolean hasTarget, int targetKind, int distanceMeters, boolean hasWaypoint) {
        if (!mVisible) return;
        mClearBtn.setVisibility(hasWaypoint ? View.VISIBLE : View.GONE);
        if (!hasTarget) {
            mRoutePill.setText("Тап — поставить метку");
            mRoutePill.setTextColor(Color.parseColor("#FFD5E4E7"));
            return;
        }
        String prefix = (targetKind == 1) ? "GPS: " : (targetKind == 2) ? "Гонка: " : "Метка: ";
        String distStr = distanceMeters >= 1000
                ? String.format(Locale.US, "%.1f км", distanceMeters / 1000f)
                : (distanceMeters + " м");
        int etaSec = Math.max(1, Math.round(distanceMeters / 22f)); // ~80 km/h city cruise
        String etaStr = etaSec >= 60
                ? String.format(Locale.US, "~%d мин %02d сек", etaSec / 60, etaSec % 60)
                : ("~" + etaSec + " сек");
        mRoutePill.setText(prefix + distStr + "  ·  " + etaStr);
        mRoutePill.setTextColor(Color.parseColor("#FF6EF0A9"));
    }

    public void show() {
        mVisible = true;
        mRoot.setVisibility(View.VISIBLE);
    }

    public void hide() {
        mVisible = false;
        mRoot.setVisibility(View.GONE);
    }

    public boolean isVisible() {
        return mVisible;
    }

    public boolean handleBack() {
        if (!mVisible) return false;
        if (mCallbacks != null) mCallbacks.onCloseMap();
        return true;
    }
}
