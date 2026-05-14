package eu.siacs.conversations.ui.fragment.settings;

import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.preference.ListPreference;
import eu.siacs.conversations.R;
import android.widget.Toast;
import androidx.preference.Preference;
import eu.siacs.conversations.voicechanger.IpLeakWarning;
import eu.siacs.conversations.voicechanger.VoiceChanger;
import eu.siacs.conversations.voicechanger.VoiceChangerPrefs;

/**
 * Settings UI for the voice changer. A single ListPreference picks the default
 * mode that gets applied at the start of every voice call. State is persisted
 * via {@link VoiceChangerPrefs}; the in-memory {@link VoiceChanger#setMode}
 * is updated immediately so the user can hear the new setting take effect on
 * the next call without restarting the app.
 */
public class VoiceChangerSettingsFragment extends XmppPreferenceFragment {

    private static final String KEY_MODE = "voice_changer_mode";

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.preferences_voice_changer, rootKey);

        final ListPreference mode = findPreference(KEY_MODE);
        if (mode == null) {
            throw new IllegalStateException("preferences_voice_changer.xml missing voice_changer_mode key");
        }

        final VoiceChanger.Mode current = VoiceChangerPrefs.load(requireContext());
        mode.setValue(current.name());
        mode.setSummary(summaryFor(current));

        mode.setOnPreferenceChangeListener((pref, newValue) -> {
            VoiceChanger.Mode m;
            try {
                m = VoiceChanger.Mode.valueOf(String.valueOf(newValue));
            } catch (IllegalArgumentException e) {
                m = VoiceChanger.Mode.OFF;
            }
            VoiceChangerPrefs.save(requireContext(), m);
            VoiceChanger.shared().setMode(m);
            mode.setSummary(summaryFor(m));
            return true;
        });

        final Preference resetWarning = findPreference("voice_changer_reset_warning");
        if (resetWarning != null) {
            resetWarning.setOnPreferenceClickListener(pref -> {
                IpLeakWarning.reset(requireContext());
                Toast.makeText(requireContext(),
                        R.string.voice_changer_warning_re_armed,
                        Toast.LENGTH_SHORT).show();
                return true;
            });
        }
    }

    private String summaryFor(VoiceChanger.Mode m) {
        switch (m) {
            case ROBOT: return getString(R.string.voice_changer_summary_robot);
            case MASK:  return getString(R.string.voice_changer_summary_mask);
            case TTS:   return getString(R.string.voice_changer_summary_tts);
            case OFF:
            default:    return getString(R.string.voice_changer_summary_off);
        }
    }
}
