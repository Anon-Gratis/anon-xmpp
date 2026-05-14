package eu.siacs.conversations.ui.util;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Anon: faint CRT-style horizontal scanlines. Mirrors the body::before scanline
 * overlay used on the anonymous.gratis website (~2% white, every 3px). Drawn
 * programmatically rather than via a tiled bitmap so no asset is needed.
 */
public final class ScanlineDrawable extends Drawable {

    private final Paint paint = new Paint();
    private final int lineStridePx;

    /**
     * @param lineStridePx vertical spacing in pixels between scanlines
     * @param alpha255 0..255 alpha of the scanline (5 ≈ subtle, 10 ≈ visible, 20 ≈ heavy)
     */
    public ScanlineDrawable(final int lineStridePx, final int alpha255) {
        this.lineStridePx = Math.max(2, lineStridePx);
        paint.setColor(Color.WHITE);
        paint.setAlpha(Math.max(0, Math.min(255, alpha255)));
        paint.setStrokeWidth(1f);
        paint.setAntiAlias(false);
    }

    @Override
    public void draw(@NonNull final Canvas canvas) {
        final int w = canvas.getWidth();
        final int h = canvas.getHeight();
        for (int y = 0; y < h; y += lineStridePx) {
            canvas.drawLine(0f, y, w, y, paint);
        }
    }

    @Override
    public void setAlpha(final int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable final ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
