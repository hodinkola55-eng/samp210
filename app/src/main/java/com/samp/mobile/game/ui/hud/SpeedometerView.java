package com.samp.mobile.game.ui.hud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class SpeedometerView extends View {
    private static final float START_ANGLE = 150f;
    private static final float SWEEP_ANGLE = 240f;
    private static final float MAX_SPEED = 240f;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRedlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickMajorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickMinorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBounds = new RectF();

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
        mTrackPaint.setStrokeCap(Paint.Cap.BUTT);
        mTrackPaint.setStrokeWidth(3.5f * d);
        mTrackPaint.setColor(0x2EFFFFFF);

        mRedlinePaint.setStyle(Paint.Style.STROKE);
        mRedlinePaint.setStrokeCap(Paint.Cap.BUTT);
        mRedlinePaint.setStrokeWidth(3.5f * d);
        mRedlinePaint.setColor(0x66EF4444);

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.BUTT);
        mArcPaint.setStrokeWidth(3.5f * d);
        mArcPaint.setColor(0xFF22C55E);

        mTickMajorPaint.setStyle(Paint.Style.STROKE);
        mTickMajorPaint.setStrokeCap(Paint.Cap.ROUND);
        mTickMajorPaint.setStrokeWidth(1.4f * d);
        mTickMajorPaint.setColor(0x99FFFFFF);

        mTickMinorPaint.setStyle(Paint.Style.STROKE);
        mTickMinorPaint.setStrokeCap(Paint.Cap.ROUND);
        mTickMinorPaint.setStrokeWidth(0.9f * d);
        mTickMinorPaint.setColor(0x40FFFFFF);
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

        // Clean thin track + redline sector (180..240)
        canvas.drawArc(mBounds, START_ANGLE, SWEEP_ANGLE, false, mTrackPaint);
        float redStart = START_ANGLE + SWEEP_ANGLE * (180f / MAX_SPEED);
        float redSweep = SWEEP_ANGLE * (60f / MAX_SPEED);
        canvas.drawArc(mBounds, redStart, redSweep, false, mRedlinePaint);

        // Automotive graduated ticks (every 20 km/h major, 10 km/h minor)
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float outerR = mBounds.width() * 0.5f - stroke * 0.9f;
        int steps = 24;
        for (int i = 0; i <= steps; i++) {
            double rad = Math.toRadians(START_ANGLE + (SWEEP_ANGLE * i) / steps);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            boolean major = (i % 4 == 0);
            float len = major ? stroke * 1.15f : stroke * 0.6f;
            Paint p = major ? mTickMajorPaint : mTickMinorPaint;
            canvas.drawLine(cx + cos * (outerR - len), cy + sin * (outerR - len),
                    cx + cos * outerR, cy + sin * outerR, p);
        }

        // Active crisp arc
        float ratio = Math.min(1f, mSpeed / MAX_SPEED);
        float sweep = SWEEP_ANGLE * ratio;
        if (sweep > 0.5f) {
            if (mSpeed > 180f) {
                mArcPaint.setColor(0xFFEF4444);
            } else if (mSpeed > 110f) {
                mArcPaint.setColor(0xFFF59E0B);
            } else {
                mArcPaint.setColor(0xFF22C55E);
            }
            canvas.drawArc(mBounds, START_ANGLE, sweep, false, mArcPaint);
        }
    }
}
