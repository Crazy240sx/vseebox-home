package io.github.crazy240sx.vseeboxhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.Locale;

/** A ring that shows how much of the box's memory is in use. */
final class MemoryRing extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float used;
    private final int textColor;

    MemoryRing(Context ctx, float used, int textColor) {
        super(ctx);
        this.used = used;
        this.textColor = textColor;
    }

    @Override
    protected void onDraw(Canvas c) {
        float size = Math.min(getWidth(), getHeight());
        float stroke = size * 0.1f;
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = (size - stroke) / 2f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(Color.argb(90, 128, 140, 160));
        c.drawCircle(cx, cy, r, paint);
        paint.setColor(used < 0.6f ? 0xFF3FB950 : used < 0.85f ? 0xFFE3A008 : 0xFFE5534B);
        c.drawArc(cx - r, cy - r, cx + r, cy + r, -90, 360 * used, false, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(textColor);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size * 0.24f);
        c.drawText(String.format(Locale.ROOT, "%.0f%%", used * 100), cx,
                cy - (paint.ascent() + paint.descent()) / 2, paint);
    }
}
