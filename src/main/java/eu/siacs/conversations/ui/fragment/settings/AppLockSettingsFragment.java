package eu.siacs.conversations.ui.fragment.settings;

import android.content.Context;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import eu.siacs.conversations.R;
import eu.siacs.conversations.applock.AppLock;
import eu.siacs.conversations.applock.BiometricHelper;
import eu.siacs.conversations.applock.PinStore;

/**
 * Settings UI for the app lock. Wires the preference toggles to {@link
 * PinStore} (which actually persists the PIN hash) and prompts the user with
 * AlertDialogs to set / change / disable the PIN.
 *
 * <p>Note: the SwitchPreferenceCompats here are *not* persisted via the
 * preference system — their "checked" state is recomputed from {@link
 * PinStore#hasPin()} / {@link PinStore#isBiometricEnabled()} on every
 * onResume. The toggle action is intercepted, prompts the user, and the
 * underlying store is updated only on success.
 */
public class AppLockSettingsFragment extends XmppPreferenceFragment {

    private static final String KEY_ENABLED = "app_lock_enabled";
    private static final String KEY_CHANGE_PIN = "app_lock_change_pin";
    private static final String KEY_BIOMETRIC = "app_lock_biometric";

    private PinStore pinStore;

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.preferences_app_lock, rootKey);
        pinStore = new PinStore(requireContext().getApplicationContext());

        final SwitchPreferenceCompat enable = findPreference(KEY_ENABLED);
        final Preference changePin = findPreference(KEY_CHANGE_PIN);
        final SwitchPreferenceCompat biometric = findPreference(KEY_BIOMETRIC);
        if (enable == null || changePin == null || biometric == null) {
            throw new IllegalStateException("preferences_app_lock.xml is missing keys");
        }

        enable.setOnPreferenceChangeListener(
                (pref, newValue) -> {
                    final boolean desired = Boolean.TRUE.equals(newValue);
                    if (desired && !pinStore.hasPin()) {
                        promptNewPin(this::syncFromStore);
                    } else if (!desired && pinStore.hasPin()) {
                        promptDisable();
                    }
                    // We manage the persisted state via syncFromStore() ourselves;
                    // tell the preference system not to write the new value.
                    return false;
                });

        changePin.setOnPreferenceClickListener(
                pref -> {
                    promptChangePin();
                    return true;
                });

        biometric.setOnPreferenceChangeListener(
                (pref, newValue) -> {
                    final boolean desired = Boolean.TRUE.equals(newValue);
                    pinStore.setBiometricEnabled(desired);
                    return true;
                });
    }

    @Override
    public void onResume() {
        super.onResume();
        syncFromStore();
    }

    /** Push the persisted PinStore state into the preference widgets. */
    private void syncFromStore() {
        final SwitchPreferenceCompat enable = findPreference(KEY_ENABLED);
        final Preference changePin = findPreference(KEY_CHANGE_PIN);
        final SwitchPreferenceCompat biometric = findPreference(KEY_BIOMETRIC);
        if (enable == null || changePin == null || biometric == null) return;

        final boolean hasPin = pinStore.hasPin();
        enable.setChecked(hasPin);
        changePin.setVisible(hasPin);

        final String bioReason = BiometricHelper.unavailableReason(requireContext());
        if (bioReason == null) {
            biometric.setVisible(true);
            biometric.setEnabled(hasPin);
            biometric.setChecked(pinStore.isBiometricEnabled());
        } else {
            biometric.setVisible(true);
            biometric.setEnabled(false);
            biometric.setSummary(bioReason);
            biometric.setChecked(false);
        }
    }

    private void promptNewPin(final Runnable after) {
        final EditText field = buildPinField("new PIN (4-12 digits)");
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Set app PIN")
                .setView(wrap(field))
                .setCancelable(false)
                .setPositiveButton(
                        "SET",
                        (d, w) -> {
                            final char[] pin = field.getText().toString().toCharArray();
                            if (pin.length < 4) {
                                Toast.makeText(
                                                requireContext(),
                                                "PIN must be at least 4 digits",
                                                Toast.LENGTH_SHORT)
                                        .show();
                                java.util.Arrays.fill(pin, '0');
                                if (after != null) after.run();
                                return;
                            }
                            pinStore.setPin(pin);
                            java.util.Arrays.fill(pin, '0');
                            AppLock.markUnlocked();
                            Toast.makeText(requireContext(), "PIN set", Toast.LENGTH_SHORT).show();
                            if (after != null) after.run();
                        })
                .setNegativeButton(
                        android.R.string.cancel,
                        (d, w) -> {
                            d.cancel();
                            if (after != null) after.run();
                        })
                .show();
    }

    private void promptChangePin() {
        final EditText oldField = buildPinField("current PIN");
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Change PIN")
                .setView(wrap(oldField))
                .setPositiveButton(
                        "NEXT",
                        (d, w) -> {
                            final char[] old = oldField.getText().toString().toCharArray();
                            final boolean ok = pinStore.verifyPin(old);
                            java.util.Arrays.fill(old, '0');
                            if (!ok) {
                                Toast.makeText(
                                                requireContext(),
                                                "incorrect PIN",
                                                Toast.LENGTH_SHORT)
                                        .show();
                                return;
                            }
                            promptNewPin(this::syncFromStore);
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptDisable() {
        final EditText field = buildPinField("current PIN");
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Disable app lock")
                .setMessage("Enter current PIN to disable.")
                .setView(wrap(field))
                .setCancelable(false)
                .setPositiveButton(
                        "DISABLE",
                        (d, w) -> {
                            final char[] pin = field.getText().toString().toCharArray();
                            final boolean ok = pinStore.verifyPin(pin);
                            java.util.Arrays.fill(pin, '0');
                            if (!ok) {
                                Toast.makeText(
                                                requireContext(),
                                                "incorrect PIN",
                                                Toast.LENGTH_SHORT)
                                        .show();
                                syncFromStore();
                                return;
                            }
                            pinStore.clearPin();
                            AppLock.markUnlocked();
                            Toast.makeText(
                                            requireContext(),
                                            "App lock disabled",
                                            Toast.LENGTH_SHORT)
                                    .show();
                            syncFromStore();
                        })
                .setNegativeButton(
                        android.R.string.cancel,
                        (d, w) -> syncFromStore())
                .show();
    }

    private EditText buildPinField(final String hint) {
        final EditText field = new EditText(requireContext());
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(12)});
        return field;
    }

    private LinearLayout wrap(final EditText field) {
        final Context ctx = requireContext();
        final int pad = (int) (getResources().getDisplayMetrics().density * 16);
        final LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad, pad, 0);
        container.addView(field, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return container;
    }
}
