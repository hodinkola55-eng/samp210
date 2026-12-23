package com.samp.mobile.game.ui.hud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;

public class SpeedometerView extends View {
    private static final float START_ANGLE = 150f;
    private static final float SWEEP_ANGLE = 240f;
    private static final float MAX_SPEED = 240f;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickMajorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickMinorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBounds = new RectF();
    private final Matrix mGradMatrix = new Matrix();

    private SweepGradient mArcShader;
    private int mShaderW = -1;
    private int mShaderH = -1;
    private float mSpeed = 0f;

    public SpeedometerView(Context context) {
        this(context, null);
    }

    public SpeedometerView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SpeedometerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float d = context.getResources().getDisplayMetrics().density;

        mTrackPaint.setStyle(Paint.Style.STROKE);
        mTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        mTrackPaint.setStrokeWidth(4.5f * d);
        mTrackPaint.setColor(0x24FFFFFF);

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);
        mArcPaint.setStrokeWidth(4.5f * d);

        mTickMajorPaint.setStyle(Paint.Style.STROKE);
        mTickMajorPaint.setStrokeCap(Paint.Cap.ROUND);
        mTickMajorPaint.setStrokeWidth(1.3f * d);
        mTickMajorPaint.setColor(0x88FFFFFF);

        mTickMinorPaint.setStyle(Paint.Style.STROKE);
        mTickMinorPaint.setStrokeCap(Paint.Cap.ROUND);
        mTickMinorPaint.setStrokeWidth(0.9f * d);
        mTickMinorPaint.setColor(0x36FFFFFF);
    }

    public void setSpeed(float speed) {
        float clamped = Math.max(0f, Math.min(MAX_SPEED, speed));
        if (Math.abs(clamped - mSpeed) >= 0.5f) {
            mSpeed = clamped;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float stroke = mTrackPaint.getStrokeWidth();
        float pad = stroke * 0.9f + 1f;
        mBounds.set(pad, pad, w - pad, h - pad);

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        if (mArcShader == null || mShaderW != w || mShaderH != h) {
            mShaderW = w;
            mShaderH = h;
            int[] colors = {0xFF14B855, 0xFF22F074, 0xFFF7B816, 0xFFFF4757, 0xFF14B855};
            float[] stops = {0f, 0.36f, 0.54f, 0.68f, 1f};
            mArcShader = new SweepGradient(cx, cy, colors, stops);
            mGradMatrix.setRotate(START_ANGLE - 4f, cx, cy);
            mArcShader.setLocalMatrix(mGradMatrix);
            mArcPaint.setShader(mArcShader);
        }

        // Background track
        canvas.drawArc(mBounds, START_ANGLE, SWEEP_ANGLE, false, mTrackPaint);

        // Graduated automotive ticks
        float outerR = mBounds.width() * 0.5f - stroke * 0.9f;
        int steps = 24;
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(START_ANGLE + (SWEEP_ANGLE * i) / steps);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean major = (i % 4 == 0);
            float len = major ? stroke * 0.95f : stroke * 0.5f;
            Paint p = major ? mTickMajorPaint : mTickMinorPaint;
            canvas.drawLine(cx + cos * (outerR - len), cy + sin * (outerR - len),
                    cx + cos * outerR, cy + sin * outerR, p);
        }

        // Active smooth emerald -> amber -> red arc
        float ratio = Math.min(1f, mSpeed / MAX_SPEED);
        float sweep = SWEEP_ANGLE * ratio;
        if (sweep > 0.8f) {
            canvas.drawArc(mBounds, START_ANGLE, sweep, false, mArcPaint);
        }
    }
}
