package com.samp.mobile.game.ui.hud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class SpeedometerView extends View {
    private static final float START_ANGLE = 140f;
    private static final float SWEEP_ANGLE = 260f;
    private static final float MAX_SPEED = 240f;

    private final Paint mTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        float density = context.getResources().getDisplayMetrics().density;

        mTrackPaint.setStyle(Paint.Style.STROKE);
        mTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        mTrackPaint.setStrokeWidth(6.5f * density);
        mTrackPaint.setColor(Color.parseColor("#3394A3B8"));

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);
        mArcPaint.setStrokeWidth(6.5f * density);
        mArcPaint.setColor(Color.parseColor("#FF22C55E"));

        mGlowPaint.setStyle(Paint.Style.STROKE);
        mGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        mGlowPaint.setStrokeWidth(10.5f * density);
        mGlowPaint.setColor(Color.parseColor("#3322C55E"));

        mTickPaint.setStyle(Paint.Style.STROKE);
        mTickPaint.setStrokeCap(Paint.Cap.ROUND);
        mTickPaint.setStrokeWidth(1.2f * density);
        mTickPaint.setColor(Color.parseColor("#55CBD5E1"));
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

        float pad = mGlowPaint.getStrokeWidth() * 0.65f + 2f;
        mBounds.set(pad, pad, w - pad, h - pad);

        // Background track
        canvas.drawArc(mBounds, START_ANGLE, SWEEP_ANGLE, false, mTrackPaint);

        // Subtle dial ticks
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float outerR = mBounds.width() * 0.5f - mTrackPaint.getStrokeWidth() * 0.9f;
        float innerR = outerR - mTrackPaint.getStrokeWidth() * 0.55f;
        int ticks = 8;
        for (int i = 0; i <= ticks; i++) {
            double rad = Math.toRadians(START_ANGLE + (SWEEP_ANGLE * i) / ticks);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            canvas.drawLine(cx + cos * innerR, cy + sin * innerR, cx + cos * outerR, cy + sin * outerR, mTickPaint);
        }

        float ratio = Math.min(1f, mSpeed / MAX_SPEED);
        float sweep = SWEEP_ANGLE * ratio;
        if (sweep > 0.5f) {
            int color;
            int glowColor;
            if (mSpeed > 180f) {
                color = 0xFFF43F5E;
                glowColor = 0x44F43F5E;
            } else if (mSpeed > 110f) {
                color = 0xFFF59E0B;
                glowColor = 0x44F59E0B;
            } else {
                color = 0xFF22C55E;
                glowColor = 0x4422C55E;
            }
            mGlowPaint.setColor(glowColor);
            mArcPaint.setColor(color);
            canvas.drawArc(mBounds, START_ANGLE, sweep, false, mGlowPaint);
            canvas.drawArc(mBounds, START_ANGLE, sweep, false, mArcPaint);
        }
    }
}
