package eu.siacs.conversations;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;
import com.google.common.base.Stopwatch;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import eu.siacs.conversations.persistance.DatabaseBackend;
import eu.siacs.conversations.services.EmojiInitializationService;
import eu.siacs.conversations.ui.util.ConnectionTraceOverlay;
import eu.siacs.conversations.ui.util.ScanlineDrawable;
import eu.siacs.conversations.ui.util.SettingsUtils;
import eu.siacs.conversations.ui.util.TorStatusBadge;
import eu.siacs.conversations.utils.ExceptionHelper;
import java.security.Security;
import java.util.Collection;
import org.conscrypt.Conscrypt;

public class Conversations extends Application {

    @SuppressLint("StaticFieldLeak")
    private static Context CONTEXT;

    public static Context getContext() {
        return Conversations.CONTEXT;
    }

    private final Supplier<Collection<DatabaseBackend.AccountWithOptions>>
            accountWithOptionsSupplier =
                    () -> {
                        final var stopwatch = Stopwatch.createStarted();
                        final var accounts =
                                DatabaseBackend.getInstance(Conversations.this)
                                        .getAccountWithOptions();
                        Log.d(
                                Config.LOGTAG,
                                "fetching accounts from database in " + stopwatch.stop());
                        return accounts;
                    };
    private Supplier<Collection<DatabaseBackend.AccountWithOptions>> accountWithOptions =
            Suppliers.memoize(accountWithOptionsSupplier);

    @Override
    public void onCreate() {
        super.onCreate();
        installCrashLogger();
        installSecurityProvider();
        CONTEXT = this.getApplicationContext();
        EmojiInitializationService.execute(getApplicationContext());
        ExceptionHelper.init(getApplicationContext());
        SettingsUtils.applyThemeSettings(this);
        registerActivityLifecycleCallbacks(new ScanlineOverlayInjector());
        // App lock: FLAG_SECURE on every activity + foreground/background
        // gating that routes to LockActivity when a PIN is configured.
        new eu.siacs.conversations.applock.AppLockGate(this).install();
        startEmbeddedTor();
    }

    /**
     * Writes any uncaught exception to /sdcard/Android/data/gratis.anon.xmpp/files/anon-crash.log
     * (visible in the system Files app under Android → data → gratis.anon.xmpp → files).
     * Lets us diagnose crashes without ADB or USB debugging.
     */
    private void installCrashLogger() {
        try {
            final Thread.UncaughtExceptionHandler prior =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(
                    (t, e) -> {
                        try {
                            final java.io.File dir = getExternalFilesDir(null);
                            if (dir != null) {
                                final java.io.File log =
                                        new java.io.File(dir, "anon-crash.log");
                                try (java.io.FileWriter w =
                                        new java.io.FileWriter(log, true)) {
                                    w.write(
                                            "===== "
                                                    + new java.util.Date()
                                                    + " thread="
                                                    + t.getName()
                                                    + " =====\n");
                                    e.printStackTrace(new java.io.PrintWriter(w));
                                    w.write("\n\n");
                                }
                            }
                        } catch (final Throwable ignored) {
                            // give up on writing — fall through to default handler
                        }
                        if (prior != null) prior.uncaughtException(t, e);
                    });
        } catch (final Throwable ignored) {
            // crash logger setup is best-effort
        }
    }

    /**
     * Anon: attaches a faint scanline overlay over the decor view of every Activity
     * that gets created, if the "scanlines" preference is enabled. Drawing happens
     * on top of all the Activity's own content but underneath system bars, so it
     * doesn't interfere with input.
     */
    private static final class ScanlineOverlayInjector
            implements Application.ActivityLifecycleCallbacks {

        @Override
        public void onActivityCreated(
                @NonNull final Activity activity, @Nullable final Bundle savedInstanceState) {
            maybeAttachScanlines(activity);
            maybeAttachTorBadge(activity);
            maybeShowConnectionTrace(activity);
        }

        private void maybeShowConnectionTrace(final Activity activity) {
            if (!"ConversationsActivity".equals(activity.getClass().getSimpleName())) {
                return;
            }
            activity.getWindow()
                    .getDecorView()
                    .post(
                            () -> {
                                try {
                                    final View root =
                                            activity.findViewById(android.R.id.content);
                                    if (root instanceof ViewGroup) {
                                        ConnectionTraceOverlay.showOnce((ViewGroup) root);
                                    }
                                } catch (final Throwable t) {
                                    Log.e(
                                            Config.LOGTAG,
                                            "ConnectionTraceOverlay failed",
                                            t);
                                }
                            });
        }

        private void maybeAttachScanlines(final Activity activity) {
            final SharedPreferences prefs =
                    PreferenceManager.getDefaultSharedPreferences(activity);
            final boolean enabled =
                    prefs.getBoolean(
                            "scanlines",
                            activity.getResources().getBoolean(R.bool.scanlines));
            if (!enabled) return;
            activity.getWindow()
                    .getDecorView()
                    .post(
                            () -> {
                                final View root =
                                        activity.findViewById(android.R.id.content);
                                if (!(root instanceof ViewGroup)) return;
                                final ViewGroup parent = (ViewGroup) root;
                                final View overlay = new View(activity);
                                overlay.setLayoutParams(
                                        new FrameLayout.LayoutParams(
                                                ViewGroup.LayoutParams.MATCH_PARENT,
                                                ViewGroup.LayoutParams.MATCH_PARENT));
                                final float density =
                                        TypedValue.applyDimension(
                                                TypedValue.COMPLEX_UNIT_DIP,
                                                1f,
                                                activity.getResources().getDisplayMetrics());
                                final int stride = Math.max(2, Math.round(2f * density));
                                overlay.setBackground(new ScanlineDrawable(stride, 6));
                                overlay.setClickable(false);
                                overlay.setFocusable(false);
                                overlay.setImportantForAccessibility(
                                        View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                                parent.addView(overlay);
                            });
        }

        private void maybeAttachTorBadge(final Activity activity) {
            // Only show the badge on the main conversation list so it doesn't
            // overlap toolbar items, FABs, or input fields on other screens.
            if (!"ConversationsActivity".equals(activity.getClass().getSimpleName())) {
                return;
            }
            activity.getWindow()
                    .getDecorView()
                    .post(
                            () -> {
                                final View root =
                                        activity.findViewById(android.R.id.content);
                                if (!(root instanceof ViewGroup)) return;
                                final ViewGroup parent = (ViewGroup) root;
                                final TorStatusBadge badge = new TorStatusBadge(activity);
                                final FrameLayout.LayoutParams lp =
                                        new FrameLayout.LayoutParams(
                                                FrameLayout.LayoutParams.WRAP_CONTENT,
                                                FrameLayout.LayoutParams.WRAP_CONTENT);
                                lp.gravity = Gravity.BOTTOM | Gravity.START;
                                final int margin =
                                        Math.round(
                                                TypedValue.applyDimension(
                                                        TypedValue.COMPLEX_UNIT_DIP,
                                                        12f,
                                                        activity.getResources()
                                                                .getDisplayMetrics()));
                                lp.setMargins(margin, margin, margin, margin);
                                badge.setLayoutParams(lp);
                                parent.addView(badge);
                            });
        }

        @Override public void onActivityStarted(@NonNull final Activity a) {}
        @Override public void onActivityResumed(@NonNull final Activity a) {}
        @Override public void onActivityPaused(@NonNull final Activity a) {}
        @Override public void onActivityStopped(@NonNull final Activity a) {}
        @Override
        public void onActivitySaveInstanceState(
                @NonNull final Activity a, @NonNull final Bundle outState) {}
        @Override public void onActivityDestroyed(@NonNull final Activity a) {}
    }

    /**
     * Anon: bind to the embedded TorService rather than start it as a foreground
     * service. The bound-service pattern avoids Android 14+'s
     * ForegroundServiceDidNotStartInTimeException (5-second startForeground deadline)
     * which is uncatchable from our try/catch and crashes the app silently ~5–7s
     * after launch.
     *
     * The Tor binary still runs and still binds SOCKS on 127.0.0.1:9050 — the only
     * difference is that the OS doesn't kill our app if startForeground() is slow.
     */
    private ServiceConnection torConnection;

    private void startEmbeddedTor() {
        new Handler(Looper.getMainLooper())
                .postDelayed(
                        () -> {
                            try {
                                torConnection =
                                        new ServiceConnection() {
                                            @Override
                                            public void onServiceConnected(
                                                    final ComponentName name,
                                                    final IBinder service) {
                                                Log.d(
                                                        Config.LOGTAG,
                                                        "embedded Tor bound: " + name);
                                            }

                                            @Override
                                            public void onServiceDisconnected(
                                                    final ComponentName name) {
                                                Log.w(
                                                        Config.LOGTAG,
                                                        "embedded Tor disconnected: " + name);
                                            }
                                        };
                                final Intent torIntent =
                                        new Intent(
                                                this,
                                                org.torproject.jni.TorService.class);
                                final boolean ok =
                                        bindService(
                                                torIntent,
                                                torConnection,
                                                Context.BIND_AUTO_CREATE);
                                Log.d(
                                        Config.LOGTAG,
                                        "embedded Tor bindService -> " + ok);
                            } catch (final Throwable throwable) {
                                Log.e(
                                        Config.LOGTAG,
                                        "could not bind embedded Tor",
                                        throwable);
                            }
                        },
                        2000L);
    }

    private static void installSecurityProvider() {
        try {
            Security.insertProviderAt(Conscrypt.newProvider(), 1);
        } catch (final Throwable throwable) {
            Log.e(Config.LOGTAG, "could not install security provider", throwable);
        }
    }

    public static Conversations getInstance(final Context context) {
        if (context.getApplicationContext() instanceof Conversations c) {
            return c;
        }
        throw new IllegalStateException("Application is not Conversations");
    }

    public void resetAccounts() {
        this.accountWithOptions = Suppliers.memoize(accountWithOptionsSupplier);
    }

    public Collection<DatabaseBackend.AccountWithOptions> getAccounts() {
        return this.accountWithOptions.get();
    }

    public boolean hasEnabledAccount() {
        return DatabaseBackend.AccountWithOptions.hasEnabledAccount(getAccounts());
    }
}
