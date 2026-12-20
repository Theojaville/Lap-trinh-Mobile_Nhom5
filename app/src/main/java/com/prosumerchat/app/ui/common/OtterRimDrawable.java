package com.prosumerchat.app.ui.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * OtterRimDrawable — Renders the exact OTTER specular diagonal "light-rim" border effect:
 * - CIRCLE_RIM (.btn-rim): 1.5dp conic/sweep gradient rim peaking at top-right (45deg) and bottom-left (225deg),
 *   plus subtle inner specular bevel highlight.
 * - CIRCLE_PRIMARY_RIM (.btn-rim-primary): Accent-blue (#219BF1) fill with crisp white diagonal conic rim.
 * - PILL_INPUT_RIM (.input-rim): Rounded pill with subtle base border and dual radial corner glints
 *   at top-right (100%, 0%) and bottom-left (0%, 100%).
 */
public class OtterRimDrawable extends Drawable {

    public enum Mode {
        CIRCLE_RIM,
        CIRCLE_PRIMARY_RIM,
        PILL_INPUT_RIM
    }

    private final Mode mode;
    private final boolean isNight;
    private final float density;
    private final float strokeWidthPx;
    private final float innerHighlightWidthPx;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint baseStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimStrokePaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF fillRect = new RectF();
    private final RectF strokeRect = new RectF();
    private final RectF innerRect = new RectF();

    public OtterRimDrawable(@NonNull Context context, @NonNull Mode mode) {
        this.mode = mode;
        int uiMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        this.isNight = (uiMode == Configuration.UI_MODE_NIGHT_YES);
        this.density = context.getResources().getDisplayMetrics().density;
        this.strokeWidthPx = 1.5f * density;
        this.innerHighlightWidthPx = 0.75f * density;

        fillPaint.setStyle(Paint.Style.FILL);
        if (mode == Mode.CIRCLE_PRIMARY_RIM) {
            fillPaint.setColor(0xFF219BF1);
        } else {
            fillPaint.setColor(isNight ? 0xFF1C1C1E : 0xFFF0F0F2);
        }

        baseStrokePaint.setStyle(Paint.Style.STROKE);
        baseStrokePaint.setStrokeWidth(strokeWidthPx);
        baseStrokePaint.setColor(isNight ? 0x0FFFFFFF : 0x0A000000);

        rimStrokePaint.setStyle(Paint.Style.STROKE);
        rimStrokePaint.setStrokeWidth(strokeWidthPx);

        rimStrokePaint2.setStyle(Paint.Style.STROKE);
        rimStrokePaint2.setStrokeWidth(strokeWidthPx);

        innerHighlightPaint.setStyle(Paint.Style.STROKE);
        innerHighlightPaint.setStrokeWidth(innerHighlightWidthPx);
    }

    @NonNull
    public static Drawable createWithRipple(@NonNull Context context, @NonNull Mode mode) {
        OtterRimDrawable content = new OtterRimDrawable(context, mode);
        int rippleColor;
        if (mode == Mode.CIRCLE_PRIMARY_RIM) {
            rippleColor = 0x33FFFFFF;
        } else {
            TypedValue tv = new TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.colorControlHighlight, tv, true)) {
                rippleColor = tv.data;
            } else {
                rippleColor = content.isNight ? 0x26FFFFFF : 0x1A000000;
            }
        }
        GradientDrawable mask = new GradientDrawable();
        if (mode == Mode.PILL_INPUT_RIM) {
            mask.setShape(GradientDrawable.RECTANGLE);
            mask.setCornerRadius(999f * content.density);
        } else {
            mask.setShape(GradientDrawable.OVAL);
        }
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            return;
        }

        float halfStroke = strokeWidthPx / 2f;
        strokeRect.set(
                bounds.left + halfStroke,
                bounds.top + halfStroke,
                bounds.right - halfStroke,
                bounds.bottom - halfStroke
        );
        fillRect.set(
                bounds.left + strokeWidthPx,
                bounds.top + strokeWidthPx,
                bounds.right - strokeWidthPx,
                bounds.bottom - strokeWidthPx
        );
        float innerInset = strokeWidthPx + innerHighlightWidthPx / 2f;
        innerRect.set(
                bounds.left + innerInset,
                bounds.top + innerInset,
                bounds.right - innerInset,
                bounds.bottom - innerInset
        );

        float cx = bounds.exactCenterX();
        float cy = bounds.exactCenterY();

        if (mode == Mode.CIRCLE_RIM || mode == Mode.CIRCLE_PRIMARY_RIM) {
            // Android SweepGradient starts at 3 o'clock (0.0) going clockwise:
            // 0.000 = 3 o'clock (right)
            // 0.250 = 6 o'clock (bottom)
            // 0.375 = 7:30 (bottom-left, CSS 225deg) -> BRIGHT
            // 0.500 = 9 o'clock (left)
            // 0.750 = 12 o'clock (top)
            // 0.875 = 1:30 (top-right, CSS 45deg) -> BRIGHT
            // 1.000 = 3 o'clock (right)
            float[] positions = new float[]{
                    0.000f, 0.250f, 0.375f, 0.500f, 0.750f, 0.875f, 1.000f
            };
            int dimColor;
            int brightColor;
            int innerBright;
            if (mode == Mode.CIRCLE_PRIMARY_RIM) {
                dimColor = isNight ? 0x14FFFFFF : 0x1FFFFFFF;
                brightColor = isNight ? 0xADFFFFFF : 0xB8FFFFFF;
                innerBright = isNight ? 0x40FFFFFF : 0x4DFFFFFF;
            } else if (isNight) {
                dimColor = 0x0AFFFFFF;     // rgba(255,255,255,0.04)
                brightColor = 0xA6FFFFFF;  // rgba(255,255,255,0.65)
                innerBright = 0x2EFFFFFF;  // rgba(255,255,255,0.18)
            } else {
                dimColor = 0x08000000;     // rgba(0,0,0,0.03)
                brightColor = 0x47000000;  // rgba(0,0,0,0.28)
                innerBright = 0xD9FFFFFF;  // rgba(255,255,255,0.85)
            }

            int[] colors = new int[]{
                    dimColor, dimColor, brightColor, dimColor, dimColor, brightColor, dimColor
            };
            rimStrokePaint.setShader(new SweepGradient(cx, cy, colors, positions));

            int[] innerColors = new int[]{
                    Color.TRANSPARENT, Color.TRANSPARENT, innerBright,
                    Color.TRANSPARENT, Color.TRANSPARENT, innerBright, Color.TRANSPARENT
            };
            innerHighlightPaint.setShader(new SweepGradient(cx, cy, innerColors, positions));
        } else {
            // PILL_INPUT_RIM: dual RadialGradient centered at top-right (right, top) and bottom-left (left, bottom)
            float radius = Math.max(38f * density, h * 0.95f);
            int[] stops;
            if (isNight) {
                stops = new int[]{
                        0xB8FFFFFF, // rgba(255,255,255,0.72)
                        0x2EFFFFFF, // rgba(255,255,255,0.18)
                        0x00FFFFFF
                };
            } else {
                stops = new int[]{
                        0x4D000000, // rgba(0,0,0,0.30)
                        0x1A000000, // rgba(0,0,0,0.10)
                        0x00000000
                };
            }
            float[] stopPos = new float[]{0f, 0.48f, 1f};

            rimStrokePaint.setShader(new RadialGradient(
                    bounds.right, bounds.top, radius, stops, stopPos, Shader.TileMode.CLAMP
            ));
            rimStrokePaint2.setShader(new RadialGradient(
                    bounds.left, bounds.bottom, radius, stops, stopPos, Shader.TileMode.CLAMP
            ));
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) {
            return;
        }
        if (mode == Mode.CIRCLE_RIM || mode == Mode.CIRCLE_PRIMARY_RIM) {
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float minDim = Math.min(b.width(), b.height());
            float fillRadius = Math.max(0f, minDim / 2f - strokeWidthPx);
            float strokeRadius = Math.max(0f, minDim / 2f - strokeWidthPx / 2f);
            float innerRadius = Math.max(0f, minDim / 2f - strokeWidthPx - innerHighlightWidthPx / 2f);

            canvas.drawCircle(cx, cy, fillRadius, fillPaint);
            canvas.drawCircle(cx, cy, innerRadius, innerHighlightPaint);
            canvas.drawCircle(cx, cy, strokeRadius, rimStrokePaint);
        } else {
            float fillCorner = fillRect.height() / 2f;
            float strokeCorner = strokeRect.height() / 2f;

            canvas.drawRoundRect(fillRect, fillCorner, fillCorner, fillPaint);
            canvas.drawRoundRect(strokeRect, strokeCorner, strokeCorner, baseStrokePaint);
            canvas.drawRoundRect(strokeRect, strokeCorner, strokeCorner, rimStrokePaint);
            canvas.drawRoundRect(strokeRect, strokeCorner, strokeCorner, rimStrokePaint2);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        baseStrokePaint.setAlpha(alpha);
        rimStrokePaint.setAlpha(alpha);
        rimStrokePaint2.setAlpha(alpha);
        innerHighlightPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        rimStrokePaint.setColorFilter(colorFilter);
        rimStrokePaint2.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
