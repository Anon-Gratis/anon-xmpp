package eu.siacs.conversations.voicechanger;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.util.Log;

import org.webrtc.audio.JavaAudioDeviceModule;

import java.lang.reflect.Field;

/**
 * Reflectively swaps the WebRtcAudioRecord's internal {@link AudioRecord} with
 * a {@link VoiceChangingAudioRecord} subclass. Once swapped, every mic frame
 * that reaches the Opus encoder has already been through the forensic DSP
 * pipeline.
 *
 * Sequence:
 *   1. Mute the original mic via the public setMicrophoneMute (zeros the buffer
 *      before nativeDataIsRecorded) so no unprocessed audio is ever delivered
 *      to the encoder, including during the swap window.
 *   2. Poll for the AudioRecord field to be populated and reach RECORDING.
 *   3. Construct a VoiceChangingAudioRecord with identical params and start it.
 *   4. Atomically replace the field reference.
 *   5. Wait one read cycle, then stop and release the original.
 *   6. Unmute — the swap is now the upstream source.
 *
 * Pinned to webrtc-android:129.0.0 — re-validate field names if upgrading.
 */
public final class VoiceChangerHook {

    private static final String TAG = "VoiceChangerHook";

    private VoiceChangerHook() {}

    public static void install(final JavaAudioDeviceModule adm) {
        install(adm, null);
    }

    public static void install(final JavaAudioDeviceModule adm,
                               final android.content.Context ctxForPrefs) {
        if (adm == null) return;
        if (ctxForPrefs != null) VoiceChangerPrefs.apply(ctxForPrefs);
        try {
            adm.setMicrophoneMute(true);
        } catch (Throwable ignored) {}

        Thread t = new Thread(() -> doInstall(adm), "voicechanger-hook");
        t.setDaemon(true);
        t.start();
    }

    private static void doInstall(JavaAudioDeviceModule adm) {
        AudioRecord original = null;
        Field arField = null;
        Object webrtcAudioRecord = null;

        try {
            Field inputField = JavaAudioDeviceModule.class.getDeclaredField("audioInput");
            inputField.setAccessible(true);
            webrtcAudioRecord = inputField.get(adm);
            if (webrtcAudioRecord == null) {
                Log.w(TAG, "audioInput is null");
                return;
            }

            arField = webrtcAudioRecord.getClass().getDeclaredField("audioRecord");
            arField.setAccessible(true);

            long deadline = System.currentTimeMillis() + 30000;
            while (System.currentTimeMillis() < deadline) {
                Object cur = arField.get(webrtcAudioRecord);
                if (cur instanceof AudioRecord) {
                    AudioRecord ar = (AudioRecord) cur;
                    if (ar.getState() == AudioRecord.STATE_INITIALIZED
                            && ar.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                        original = ar;
                        break;
                    }
                }
                Thread.sleep(5);
            }
            if (original == null) {
                Log.w(TAG, "AudioRecord never reached RECORDING; giving up");
                return;
            }

            int sampleRate = original.getSampleRate();
            int channelConfig = original.getChannelConfiguration();
            int audioFormat = original.getAudioFormat();
            int audioSource = original.getAudioSource();
            int minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat);
            if (minBuf == AudioRecord.ERROR || minBuf == AudioRecord.ERROR_BAD_VALUE) {
                Log.e(TAG, "getMinBufferSize failed");
                return;
            }
            int bufferSizeInBytes = Math.max(minBuf * 2, 8192);

            VoiceChangingAudioRecord swap;
            try {
                swap = new VoiceChangingAudioRecord(audioSource, sampleRate,
                        channelConfig, audioFormat, bufferSizeInBytes);
            } catch (SecurityException se) {
                Log.e(TAG, "RECORD_AUDIO permission denied for swap", se);
                return;
            }
            if (swap.getState() != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "swap AudioRecord uninitialized");
                swap.release();
                return;
            }
            swap.startRecording();
            if (swap.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "swap AudioRecord failed to start");
                swap.release();
                return;
            }

            arField.set(webrtcAudioRecord, swap);
            Log.i(TAG, "swap installed: " + sampleRate + "Hz, fmt=" + audioFormat);

            Thread.sleep(60);

            try { original.stop(); } catch (Throwable ignored) {}
            try { original.release(); } catch (Throwable ignored) {}

        } catch (NoSuchFieldException e) {
            Log.e(TAG, "WebRTC field layout changed — re-pin to webrtc-android:129.0.0", e);
        } catch (Throwable t) {
            Log.e(TAG, "install failed", t);
        } finally {
            try { adm.setMicrophoneMute(false); } catch (Throwable ignored) {}
        }
    }
}
