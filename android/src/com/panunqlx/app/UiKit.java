package com.panunqlx.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

public final class UiKit {
    private UiKit() {}

    public static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundRect(int fillColor, float radiusDp, Context ctx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, radiusDp));
        return gd;
    }

    public static GradientDrawable roundRectBorder(int fillColor, int borderColor, float borderDp,
                                                   float radiusDp, Context ctx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(ctx, radiusDp));
        gd.setStroke(Math.max(1, dp(ctx, borderDp)), borderColor);
        return gd;
    }

    public static GradientDrawable circle(int fillColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(fillColor);
        return gd;
    }

    public static Button pillButton(Context ctx, String text, int bgColor, int textColor, float radiusDp) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setBackground(roundRect(bgColor, radiusDp, ctx));
        b.setElevation(0f);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
        return b;
    }

    public static Button outlineButton(Context ctx, String text, int borderColor, int textColor, float radiusDp) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setBackground(roundRectBorder(Color.WHITE, borderColor, 1f, radiusDp, ctx));
        b.setElevation(0f);
        b.setStateListAnimator(null);
        b.setPadding(dp(ctx, 12), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8));
        return b;
    }

    public static TextView badge(Context ctx, String text, int bgColor, int textColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setBackground(roundRect(bgColor, 6, ctx));
        tv.setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3));
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    /** Crisp vector-style Canvas icons — zero external assets needed. */
    public static Drawable navIcon(String kind, int color, boolean filled) {
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas canvas) {
                int w = getBounds().width();
                int h = getBounds().height();
                float s = Math.min(w, h);
                float cx = w / 2f;
                float cy = h / 2f;
                float sw = Math.max(2f, s * 0.085f);

                p.setColor(color);
                p.setStrokeWidth(sw);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);

                switch (kind) {
                    case "explore": {
                        p.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                        Path path = new Path();
                        path.moveTo(cx, cy - s * 0.34f);
                        path.lineTo(cx + s * 0.36f, cy - s * 0.02f);
                        path.lineTo(cx + s * 0.25f, cy - s * 0.02f);
                        path.lineTo(cx + s * 0.25f, cy + s * 0.32f);
                        path.lineTo(cx - s * 0.25f, cy + s * 0.32f);
                        path.lineTo(cx - s * 0.25f, cy - s * 0.02f);
                        path.lineTo(cx - s * 0.36f, cy - s * 0.02f);
                        path.close();
                        canvas.drawPath(path, p);
                        break;
                    }
                    case "heart": {
                        p.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                        Path path = new Path();
                        path.moveTo(cx, cy + s * 0.33f);
                        path.cubicTo(cx - s * 0.42f, cy + s * 0.06f, cx - s * 0.42f, cy - s * 0.32f, cx, cy - s * 0.14f);
                        path.cubicTo(cx + s * 0.42f, cy - s * 0.32f, cx + s * 0.42f, cy + s * 0.06f, cx, cy + s * 0.33f);
                        path.close();
                        canvas.drawPath(path, p);
                        break;
                    }
                    case "plus": {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(Math.max(2.5f, s * 0.12f));
                        float r = s * 0.28f;
                        canvas.drawLine(cx - r, cy, cx + r, cy, p);
                        canvas.drawLine(cx, cy - r, cx, cy + r, p);
                        break;
                    }
                    case "ads": {
                        p.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                        RectF r = new RectF(cx - s * 0.28f, cy - s * 0.3f, cx + s * 0.28f, cy + s * 0.3f);
                        canvas.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                        if (!filled) {
                            canvas.drawLine(cx - s * 0.14f, cy - s * 0.1f, cx + s * 0.14f, cy - s * 0.1f, p);
                            canvas.drawLine(cx - s * 0.14f, cy + s * 0.1f, cx + s * 0.08f, cy + s * 0.1f, p);
                        }
                        break;
                    }
                    case "inbox": {
                        p.setStyle(filled ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
                        Path path = new Path();
                        RectF r = new RectF(cx - s * 0.34f, cy - s * 0.28f, cx + s * 0.34f, cy + s * 0.14f);
                        path.addRoundRect(r, s * 0.1f, s * 0.1f, Path.Direction.CW);
                        canvas.drawPath(path, p);
                        Path tail = new Path();
                        tail.moveTo(cx - s * 0.18f, cy + s * 0.14f);
                        tail.lineTo(cx - s * 0.24f, cy + s * 0.32f);
                        tail.lineTo(cx - s * 0.02f, cy + s * 0.14f);
                        canvas.drawPath(tail, p);
                        break;
                    }
                    case "search": {
                        p.setStyle(Paint.Style.STROKE);
                        canvas.drawCircle(cx - s * 0.07f, cy - s * 0.07f, s * 0.24f, p);
                        canvas.drawLine(cx + s * 0.1f, cy + s * 0.1f, cx + s * 0.3f, cy + s * 0.3f, p);
                        break;
                    }
                    case "back": {
                        p.setStyle(Paint.Style.STROKE);
                        canvas.drawLine(cx + s * 0.12f, cy - s * 0.28f, cx - s * 0.16f, cy, p);
                        canvas.drawLine(cx - s * 0.16f, cy, cx + s * 0.12f, cy + s * 0.28f, p);
                        break;
                    }
                    case "user": {
                        p.setStyle(Paint.Style.STROKE);
                        canvas.drawCircle(cx, cy - s * 0.14f, s * 0.16f, p);
                        RectF arc = new RectF(cx - s * 0.3f, cy + s * 0.08f, cx + s * 0.3f, cy + s * 0.56f);
                        canvas.drawArc(arc, 180, 180, false, p);
                        break;
                    }
                }
            }

            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        };
    }

    public static void applySafeArea(View root) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets sys = insets.getInsets(android.view.WindowInsets.Type.systemBars());
                v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                return insets;
            });
        }
    }
}
