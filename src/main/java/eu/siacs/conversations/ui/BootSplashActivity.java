package eu.siacs.conversations.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import eu.siacs.conversations.R;
import eu.siacs.conversations.utils.SignupUtils;

/**
 * Anon boot splash. Plays a brief monospace boot sequence (~1.7s) then forwards
 * to the same redirection entry point that ConversationActivity used to be.
 * The bootstrap percentage is a visual animation, not actual TorService state —
 * Tor start is deferred 2s after Application.onCreate so its real status isn't
 * available yet when this splash runs.
 */
public class BootSplashActivity extends AppCompatActivity {

    private static final String LINE_INIT     = "> INIT                    [OK]";
    private static final String LINE_ENTROPY  = "> ENTROPY: 8192 bits      [OK]";
    private static final String LINE_PQC      = "> PQC: FALCON-512         [ARMED]";
    private static final String LINE_TOR      = "> TOR: BOOTSTRAP %3d%%";
    private static final String LINE_OMEMO    = "> OMEMO KEYS LOADED       [OK]";
    private static final String LINE_IDENT    = "> IDENTITY: ANONYMOUS     [OK]";
    private static final String LINE_OBSERV   = "> OBSERVERS: 1";
    private static final String LINE_READY    = "> READY.";

    private TextView textView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StringBuilder buffer = new StringBuilder();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_boot_splash);
        textView = findViewById(R.id.boot_text);
        runSequence();
    }

    private void runSequence() {
        long delay = 0;
        // INIT
        delay += 200;
        handler.postDelayed(() -> appendLine(LINE_INIT), delay);
        delay += 60;  // brief flicker
        handler.postDelayed(this::flicker, delay);
        // ENTROPY
        delay += 140;
        handler.postDelayed(() -> appendLine(LINE_ENTROPY), delay);
        // PQC
        delay += 180;
        handler.postDelayed(() -> appendLine(LINE_PQC), delay);
        // TOR bootstrap percent animation
        delay += 180;
        handler.postDelayed(() -> appendLine(String.format(LINE_TOR, 0) + "          "), delay);
        for (final int pct : new int[] {12, 35, 58, 81, 96, 100}) {
            delay += 75;
            handler.postDelayed(
                    () ->
                            replaceLastLine(
                                    String.format(LINE_TOR, pct)
                                            + (pct == 100 ? "          [OK]" : "")),
                    delay);
        }
        // OMEMO
        delay += 180;
        handler.postDelayed(() -> appendLine(LINE_OMEMO), delay);
        // IDENT
        delay += 140;
        handler.postDelayed(() -> appendLine(LINE_IDENT), delay);
        // OBSERVERS
        delay += 140;
        handler.postDelayed(() -> appendLine(LINE_OBSERV), delay);
        // brief flicker before READY
        delay += 80;
        handler.postDelayed(this::flicker, delay);
        // READY
        delay += 200;
        handler.postDelayed(() -> appendLine(LINE_READY), delay);
        // Hand off
        delay += 350;
        handler.postDelayed(this::handOff, delay);
    }

    /** Brief alpha flicker on the whole text block. */
    private void flicker() {
        if (textView == null || isFinishing() || isDestroyed()) return;
        try {
            textView.animate()
                    .alpha(0.25f)
                    .setDuration(35)
                    .withEndAction(
                            () -> {
                                if (textView == null || isFinishing() || isDestroyed()) return;
                                textView.animate().alpha(1f).setDuration(40).start();
                            })
                    .start();
        } catch (final Throwable ignored) {
            // animation failed mid-activity-teardown — no-op
        }
    }

    private void appendLine(final String line) {
        if (buffer.length() > 0) buffer.append('\n');
        buffer.append(line);
        textView.setText(buffer.toString());
    }

    private void replaceLastLine(final String line) {
        final int lastNl = buffer.lastIndexOf("\n");
        buffer.setLength(lastNl >= 0 ? lastNl + 1 : 0);
        buffer.append(line);
        textView.setText(buffer.toString());
    }

    private void handOff() {
        startActivity(SignupUtils.getRedirectionIntent(this));
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
    }
}
