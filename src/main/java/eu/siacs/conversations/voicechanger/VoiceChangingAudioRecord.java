package eu.siacs.conversations.voicechanger;

import android.media.AudioRecord;

import java.nio.ByteBuffer;

/**
 * AudioRecord subclass that runs the captured PCM through {@link VoiceChanger}
 * in place before returning from {@code read(ByteBuffer, int)}. This is the
 * exact read call WebRTC's internal audio thread issues, so the mutated buffer
 * is what gets passed to the Opus encoder.
 *
 * WebRTC's WebRtcAudioRecord uses two read variants on different code paths:
 *   - {@code read(ByteBuffer, int)} on the standard recording loop
 *   - {@code read(ByteBuffer, int, int)} (timestamped) on the low-latency path
 * Both are overridden so the DSP is applied regardless of which path is active.
 */
public final class VoiceChangingAudioRecord extends AudioRecord {

    private final VoiceChanger dsp = VoiceChanger.shared();

    public VoiceChangingAudioRecord(int audioSource,
                                    int sampleRateInHz,
                                    int channelConfig,
                                    int audioFormat,
                                    int bufferSizeInBytes) {
        super(audioSource, sampleRateInHz, channelConfig, audioFormat, bufferSizeInBytes);
        dsp.setSampleRate(sampleRateInHz);
    }

    @Override
    public int read(ByteBuffer audioBuffer, int sizeInBytes) {
        int pre = audioBuffer.position();
        int bytesRead = super.read(audioBuffer, sizeInBytes);
        if (bytesRead > 0 && dsp.getMode() != VoiceChanger.Mode.OFF) {
            dsp.processInPlace(audioBuffer, pre, bytesRead);
        }
        return bytesRead;
    }

    @Override
    public int read(ByteBuffer audioBuffer, int sizeInBytes, int readMode) {
        int pre = audioBuffer.position();
        int bytesRead = super.read(audioBuffer, sizeInBytes, readMode);
        if (bytesRead > 0 && dsp.getMode() != VoiceChanger.Mode.OFF) {
            dsp.processInPlace(audioBuffer, pre, bytesRead);
        }
        return bytesRead;
    }

    @Override
    public void startRecording() {
        dsp.reset();
        super.startRecording();
    }

    @Override
    public void stop() {
        super.stop();
        dsp.reset();
    }
}
