package eu.siacs.conversations.ui.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Anon: once-per-process visual flair shown when the conversation list first
 * appears. Plays a brief "connection trace" sequence (typewriter, ~1.5s) over a
 * dimmed backdrop, then fades and removes itself.
 *
 * Does NOT reflect real XMPP state — it's a visual marker that you came up
 * through Tor + OMEMO. Hooking into the actual connection state machine would
 * be invasive and the timing would be unpredictable; this is pure theater.
 */
public final class ConnectionTraceOverlay {

    private static volatile boolean shownThisProcess = false;

    private static final String[] LINES = {
        "> CONNECTING..",
        "> via Tor circuit -> anon.gratis",
        "> AUTHENTICATING..",
        "> OMEMO HANDSHAKE     [OK]",
        "> ESTABLISHED."
    };

    private ConnectionTraceOverlay() {}

    /** Attaches the trace overlay to {@code parent} once per process lifetime. */
    public static void showOnce(final ViewGroup parent) {
        if (shownThisProcess) return;
        shownThisProcess = true;

        final Context ctx = parent.getContext();
        final FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setLayoutParams(
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setBackgroundColor(0xCC000000); // ~80% opaque black
        backdrop.setClickable(true); // swallow touches during the trace
        backdrop.setFocusable(true);

        final TextView tv = new TextView(ctx);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setTextColor(Color.parseColor("#FFCCCCCC"));
        tv.setIncludeFontPadding(false);
        tv.setLineSpacing(4f, 1.0f);
        tv.setGravity(Gravity.START);
        final FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        final int padding =
                Math.round(
                        TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                24f,
                                ctx.getResources().getDisplayMetrics()));
        tv.setPadding(padding, padding, padding, padding);
        tv.setLayoutParams(lp);
        backdrop.addView(tv);

        parent.addView(backdrop);
        backdrop.setAlpha(0f);
        backdrop.animate().alpha(1f).setDuration(180).start();

        final Handler h = new Handler(Looper.getMainLooper());
        final StringBuilder buf = new StringBuilder();
        long delay = 200;
        for (final String line : LINES) {
            final String snapshot = line;
            h.postDelayed(
                    () -> {
                        if (buf.length() > 0) buf.append('\n');
                        buf.append(snapshot);
                        tv.setText(buf.toString());
                    },
                    delay);
            delay += 270;
        }
        // Hold briefly on ESTABLISHED, then fade out + remove.
        delay += 250;
        h.postDelayed(
                () ->
                        backdrop.animate()
                                .alpha(0f)
                                .setDuration(280)
                                .withEndAction(
                                        () -> {
                                            final ViewGroup p =
                                                    (ViewGroup) backdrop.getParent();
                                            if (p != null) p.removeView(backdrop);
                                        })
                                .start(),
                delay);
    }
}
