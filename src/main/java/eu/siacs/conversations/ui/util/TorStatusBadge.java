package eu.siacs.conversations.ui.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;
import androidx.core.content.ContextCompat;

/**
 * Anon: small monospace badge that shows the embedded TorService state.
 *   [TOR: ON]   white       — fully bootstrapped
 *   [TOR: ...]  mid gray    — starting / unknown
 *   [TOR: OFF]  red         — stopped
 *
 * Listens for the same org.torproject.android.intent.action.STATUS broadcast
 * that XmppConnectionService already consumes. Tracks the latest status in a
 * static field so a freshly-created badge picks up the current state even if
 * the broadcast fired before the badge attached.
 */
public class TorStatusBadge extends AppCompatTextView {

    public static final String ACTION_STATUS =
            "org.torproject.android.intent.action.STATUS";
    public static final String EXTRA_STATUS =
            "org.torproject.android.intent.extra.STATUS";

    public static final String STATUS_ON = "ON";
    public static final String STATUS_OFF = "OFF";
    public static final String STATUS_STARTING = "STARTING";
    public static final String STATUS_STOPPING = "STOPPING";

    private static volatile String currentStatus = null;

    private final BroadcastReceiver receiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(final Context context, final Intent intent) {
                    if (intent == null) return;
                    final String status = intent.getStringExtra(EXTRA_STATUS);
                    if (status == null) return;
                    currentStatus = status;
                    post(() -> render(status));
                }
            };

    public TorStatusBadge(final Context context) {
        this(context, null);
    }

    public TorStatusBadge(final Context context, @Nullable final AttributeSet attrs) {
        super(context, attrs);
        setTypeface(android.graphics.Typeface.MONOSPACE);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        setTextColor(Color.parseColor("#FF888888"));
        setText("[TOR: ...]");
        setIncludeFontPadding(false);
        final int padH =
                Math.round(
                        TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                8f,
                                context.getResources().getDisplayMetrics()));
        final int padV =
                Math.round(
                        TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                4f,
                                context.getResources().getDisplayMetrics()));
        setPadding(padH, padV, padH, padV);
        setLetterSpacing(0.12f);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // Apply current state immediately in case the broadcast already fired.
        if (currentStatus != null) render(currentStatus);
        final IntentFilter filter = new IntentFilter(ACTION_STATUS);
        ContextCompat.registerReceiver(
                getContext(), receiver, filter, ContextCompat.RECEIVER_EXPORTED);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        try {
            getContext().unregisterReceiver(receiver);
        } catch (final IllegalArgumentException ignored) {
            // already unregistered
        }
    }

    private void render(final String status) {
        switch (status) {
            case STATUS_ON:
                setText("[TOR: ON]");
                setTextColor(Color.parseColor("#FFFFFFFF"));
                break;
            case STATUS_OFF:
                setText("[TOR: OFF]");
                setTextColor(Color.parseColor("#FFFF0000"));
                break;
            case STATUS_STARTING:
                setText("[TOR: STARTING]");
                setTextColor(Color.parseColor("#FFCCCCCC"));
                break;
            case STATUS_STOPPING:
                setText("[TOR: STOPPING]");
                setTextColor(Color.parseColor("#FF888888"));
                break;
            default:
                setText("[TOR: " + status + "]");
                setTextColor(Color.parseColor("#FF888888"));
        }
    }

    public static FrameLayout.LayoutParams topRightLayoutParams(final Context context) {
        final FrameLayout.LayoutParams lp =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.END;
        final int margin =
                Math.round(
                        TypedValue.applyDimension(
                                TypedValue.COMPLEX_UNIT_DIP,
                                4f,
                                context.getResources().getDisplayMetrics()));
        lp.setMargins(margin, margin, margin, margin);
        return lp;
    }
}
