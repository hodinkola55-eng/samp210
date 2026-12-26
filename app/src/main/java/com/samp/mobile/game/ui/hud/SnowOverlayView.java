package com.samp.mobile.game.ui.hud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * Lightweight 3-layer atmospheric falling snow overlay matching the calm winter-twilight look.
 * Zero touch interception, auto-stops animation when invisible (0% CPU/battery in menus).
 */
public class SnowOverlayView extends View {
    private static final int FLAKE_COUNT = 78;

    private final float[] mX = new float[FLAKE_COUNT];
    private final float[] mY = new float[FLAKE_COUNT];
    private final float[] mRadiusPx = new float[FLAKE_COUNT];
    private final float[] mSpeedY = new float[FLAKE_COUNT];
    private final float[] mDriftX = new float[FLAKE_COUNT];
    private final float[] mPhase = new float[FLAKE_COUNT];
    private final float[] mSwayAmp = new float[FLAKE_COUNT];
    private final float[] mSwayFreq = new float[FLAKE_COUNT];
    private final int[] mAlpha = new int[FLAKE_COUNT];
    private final boolean[] mBokeh = new boolean[FLAKE_COUNT];

    private final Paint mCrispPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBokehPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random mRng = new Random(20261226L);
    private final float mDensity;

    private boolean mActive = false;
    private boolean mSeeded = false;
    private long mLastMs = 0L;

    public SnowOverlayView(Context context) {
        this(context, null);
    }

    public SnowOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        mDensity = context.getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_NO_HIDE_DESCENDANTS);
        mCrispPaint.setColor(0xFFFFFFFF);
        mCrispPaint.setStyle(Paint.Style.FILL);
        mBokehPaint.setStyle(Paint.Style.FILL);
        mBokehPaint.setShader(new RadialGradient(
                0f, 0f, 1f,
                new int[]{0xE6FFFFFF, 0x66EEF2FF, 0x00FFFFFF},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
    }

    public void setActive(boolean active) {
        if (mActive == active) return;
        mActive = active;
        setVisibility(active ? VISIBLE : GONE);
        if (active) {
            mLastMs = SystemClock.uptimeMillis();
            postInvalidateOnAnimation();
        }
    }

    private void seedFlakes(int w, int h) {
        for (int i = 0; i < FLAKE_COUNT; i++) {
            float layer = mRng.nextFloat();
            mX[i] = mRng.nextFloat() * w;
            mY[i] = mRng.nextFloat() * h;
            mPhase[i] = mRng.nextFloat() * 6.283185f;
            if (layer < 0.50f) {
                // Far tiny crisp flakes
                mRadiusPx[i] = (1.1f + mRng.nextFloat() * 0.9f) * mDensity;
                mSpeedY[i] = (20f + mRng.nextFloat() * 14f) * mDensity;
                mDriftX[i] = (8f + mRng.nextFloat() * 7f) * mDensity;
                mSwayAmp[i] = (8f + mRng.nextFloat() * 8f) * mDensity;
                mSwayFreq[i] = 0.7f + mRng.nextFloat() * 0.6f;
                mAlpha[i] = 95 + mRng.nextInt(45);
                mBokeh[i] = false;
            } else if (layer < 0.84f) {
                // Mid soft-crisp flakes
                mRadiusPx[i] = (2.1f + mRng.nextFloat() * 1.1f) * mDensity;
                mSpeedY[i] = (36f + mRng.nextFloat() * 18f) * mDensity;
                mDriftX[i] = (14f + mRng.nextFloat() * 10f) * mDensity;
                mSwayAmp[i] = (14f + mRng.nextFloat() * 12f) * mDensity;
                mSwayFreq[i] = 0.55f + mRng.nextFloat() * 0.45f;
                mAlpha[i] = 145 + mRng.nextInt(55);
                mBokeh[i] = true;
            } else {
                // Near dreamy bokeh flakes
                mRadiusPx[i] = (4.2f + mRng.nextFloat() * 2.4f) * mDensity;
                mSpeedY[i] = (54f + mRng.nextFloat() * 24f) * mDensity;
                mDriftX[i] = (20f + mRng.nextFloat() * 14f) * mDensity;
                mSwayAmp[i] = (18f + mRng.nextFloat() * 14f) * mDensity;
                mSwayFreq[i] = 0.42f + mRng.nextFloat() * 0.35f;
                mAlpha[i] = 88 + mRng.nextInt(42);
                mBokeh[i] = true;
            }
        }
        mSeeded = true;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) seedFlakes(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!mActive) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        if (!mSeeded) seedFlakes(w, h);

        long now = SystemClock.uptimeMillis();
        float dt = (mLastMs > 0L) ? Math.min(0.05f, (now - mLastMs) * 0.001f) : 0.016f;
        mLastMs = now;
        float tSec = now * 0.001f;

        for (int i = 0; i < FLAKE_COUNT; i++) {
            float sway = (float) Math.sin(tSec * mSwayFreq[i] + mPhase[i]) * mSwayAmp[i];
            mX[i] += mDriftX[i] * dt;
            mY[i] += mSpeedY[i] * dt;

            if (mY[i] > h + mRadiusPx[i] * 2f) {
                mY[i] = -mRadiusPx[i] * 2f;
                mX[i] = mRng.nextFloat() * w;
            }
            if (mX[i] > w + mRadiusPx[i] * 2f) mX[i] -= (w + mRadiusPx[i] * 4f);

            float drawX = mX[i] + sway;
            float drawY = mY[i];
            float r = mRadiusPx[i];

            if (mBokeh[i]) {
                canvas.save();
                canvas.translate(drawX, drawY);
                canvas.scale(r, r);
                mBokehPaint.setAlpha(mAlpha[i]);
                canvas.drawCircle(0f, 0f, 1f, mBokehPaint);
                canvas.restore();
            } else {
                mCrispPaint.setAlpha(mAlpha[i]);
                canvas.drawCircle(drawX, drawY, r, mCrispPaint);
            }
        }

        if (mActive) postInvalidateOnAnimation();
    }
}
