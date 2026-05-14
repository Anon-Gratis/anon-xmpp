package eu.siacs.conversations.voicechanger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Gates voice/video call placement and acceptance behind a one-time warning that
 * spells out the IP-leak property of WebRTC media:
 *
 *   - XMPP signaling (Jingle IQ stanzas) travels over Tor.
 *   - Audio/video media is WebRTC, which is UDP. Tor doesn't carry UDP, so the
 *     RTP packets go peer-to-peer (or via TURN) outside Tor. Both endpoints'
 *     real IP addresses are exposed during ICE candidate exchange.
 *
 * The dialog points users to mumble.anonymous.gratis for genuinely anonymous
 * voice. Dismissal is recorded in {@link #PREFS} so the warning shows once,
 * not on every call.
 */
public final class IpLeakWarning {

    private static final String PREFS = "voice_changer";
    private static final String KEY_DISMISSED = "ip_leak_warning_dismissed";

    private IpLeakWarning() {}

    public static boolean isDismissed(Context ctx) {
        return prefs(ctx).getBoolean(KEY_DISMISSED, false);
    }

    public static void reset(Context ctx) {
        prefs(ctx).edit().remove(KEY_DISMISSED).apply();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * Run {@code proceed} immediately if the user has previously acknowledged
     * the warning; otherwise show the modal dialog and run it only when the
     * user taps "Continue."
     */
    public static void guard(Activity activity, Runnable proceed) {
        if (isDismissed(activity)) {
            proceed.run();
            return;
        }

        final int pad = (int) (activity.getResources().getDisplayMetrics().density * 16);
        final LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad, pad, 0);

        final TextView body = new TextView(activity);
        body.setText(
                "Voice and video calls in this app travel as WebRTC media (UDP).\n\n"
                        + "Tor does not carry UDP, so the audio/video does NOT go through Tor — your "
                        + "real IP address is exposed to the other party (and to any relay server) "
                        + "during the call.\n\n"
                        + "Text chat is unaffected and continues to flow over Tor.\n\n"
                        + "For genuinely anonymous voice, hang up here and use Mumble over Tor. "
                        + "The .onion address, TLS fingerprint, and setup steps are at "
                        + "anonymous.gratis/comms.html.");
        container.addView(body);

        final CheckBox neverAgain = new CheckBox(activity);
        neverAgain.setText("Don't warn me again");
        final LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = pad;
        neverAgain.setLayoutParams(cbLp);
        container.addView(neverAgain);

        new MaterialAlertDialogBuilder(activity)
                .setTitle("Voice/video call exposes your IP")
                .setView(container)
                .setCancelable(true)
                .setPositiveButton("Continue (leak my IP)", (d, w) -> {
                    if (neverAgain.isChecked()) {
                        prefs(activity).edit().putBoolean(KEY_DISMISSED, true).apply();
                    }
                    proceed.run();
                })
                .setNegativeButton("Cancel", (d, w) -> d.cancel())
                .show();
    }
}
