package eu.siacs.conversations.receiver;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import eu.siacs.conversations.Config;

/**
 * Anon: listens for the Guardian Project Panic API trigger. When received,
 * clears every byte of app-private data via ActivityManager.clearApplicationUserData()
 * and lets the OS kill the process. Accounts, OMEMO keys, message DB,
 * SharedPreferences, cached media — all gone. The user reinstalls a fresh state
 * by reopening Anon (the APK is still installed; only the data dir is wiped).
 *
 * Trigger sources are panic-aware apps like Ripple (F-Droid). Anon is the receiver;
 * the trigger app sends the broadcast.
 *
 * See: https://guardianproject.github.io/PanicKit/
 */
public class PanicReceiver extends BroadcastReceiver {

    public static final String ACTION_TRIGGER =
            "info.guardianproject.panic.action.TRIGGER";

    @Override
    public void onReceive(final Context context, final Intent intent) {
        if (intent == null || !ACTION_TRIGGER.equals(intent.getAction())) {
            return;
        }
        Log.w(Config.LOGTAG, "PANIC TRIGGER received — wiping all data and exiting");
        try {
            final ActivityManager am =
                    (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                // Synchronously wipes /data/data/<pkg>/ and kills the process.
                // No permission required for an app to clear its own data.
                am.clearApplicationUserData();
                return;
            }
        } catch (final Throwable t) {
            Log.e(Config.LOGTAG, "panic wipe failed; exiting anyway", t);
        }
        // Fallback if clearApplicationUserData was unavailable: at least exit so
        // an attacker pulling the phone out of your hand doesn't see open content.
        System.exit(0);
    }
}
