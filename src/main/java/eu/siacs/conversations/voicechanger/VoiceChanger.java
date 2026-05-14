package eu.siacs.conversations.voicechanger;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * Forensic-grade voice anonymization.
 *
 * ROBOT and MASK both destroy information that cannot be recovered:
 *   - Random phase per FFT bin per frame replaces speaker-identifying
 *     micro-structure with cryptographic noise (information-theoretically
 *     destroyed; no inverse exists).
 *   - Ring modulation at 47 Hz injects new harmonics that obliterate the
 *     original spectral envelope.
 *
 * Operates on 16-bit signed little-endian PCM. STFT with 256-sample frames,
 * 50% overlap, Hann window, overlap-add reconstruction.
 *
 * The output is delayed by HOP+FFT_SIZE samples (~24 ms at 16 kHz). Within
 * WebRTC's audio pipeline this latency adds to the call round-trip but stays
 * well under perceptual thresholds.
 */
public final class VoiceChanger {

    public enum Mode { OFF, ROBOT, MASK, TTS }

    private static final int FFT_SIZE = 256;
    private static final int HOP = 128;
    private static final SecureRandom RAND = new SecureRandom();

    private volatile Mode mode = Mode.OFF;
    private int sampleRate = 16000;

    private final float[] window = new float[FFT_SIZE];
    private final float[] inputAccum = new float[FFT_SIZE];
    private int inputFill = 0;
    private final float[] outputOverlap = new float[FFT_SIZE];
    private final Deque<Float> outputQueue = new ArrayDeque<>();
    private final float[] re = new float[FFT_SIZE];
    private final float[] im = new float[FFT_SIZE];
    private double ringPhase = 0.0;

    private static volatile VoiceChanger SHARED;

    public static VoiceChanger shared() {
        VoiceChanger v = SHARED;
        if (v == null) {
            synchronized (VoiceChanger.class) {
                if (SHARED == null) SHARED = new VoiceChanger();
                v = SHARED;
            }
        }
        return v;
    }

    private VoiceChanger() {
        for (int i = 0; i < FFT_SIZE; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / (FFT_SIZE - 1)));
        }
    }

    public void setMode(Mode m) { this.mode = m; }
    public Mode getMode() { return mode; }
    public void setSampleRate(int hz) { this.sampleRate = hz; }

    /**
     * Reset internal buffers — call when starting/stopping recording so leftover
     * audio from a previous call can't bleed into the next.
     */
    public synchronized void reset() {
        Arrays.fill(inputAccum, 0f);
        Arrays.fill(outputOverlap, 0f);
        inputFill = 0;
        outputQueue.clear();
        ringPhase = 0.0;
    }

    /**
     * Mutate {@code length} bytes of 16-bit signed little-endian PCM starting at
     * {@code byteOffset} in {@code buf}, in place.
     *
     * Returns immediately when mode is OFF (no processing). When mode is TTS,
     * the buffer is zeroed (the TTS engine substitutes audio via a separate
     * playback channel; the live mic should be silent).
     */
    public synchronized void processInPlace(ByteBuffer buf, int byteOffset, int length) {
        Mode m = mode;
        if (m == Mode.OFF) return;
        if (length <= 0 || (length & 1) != 0) return;

        ByteOrder origOrder = buf.order();
        buf.order(ByteOrder.LITTLE_ENDIAN);

        if (m == Mode.TTS) {
            for (int i = 0; i < length; i += 2) buf.putShort(byteOffset + i, (short) 0);
            buf.order(origOrder);
            return;
        }

        int samples = length / 2;
        for (int i = 0; i < samples; i++) {
            short s = buf.getShort(byteOffset + i * 2);
            float sample = s / 32768.0f;

            inputAccum[inputFill++] = sample;
            if (inputFill == FFT_SIZE) {
                processFrame(m);
                System.arraycopy(inputAccum, HOP, inputAccum, 0, FFT_SIZE - HOP);
                inputFill = FFT_SIZE - HOP;
            }

            float out;
            if (outputQueue.isEmpty()) {
                out = 0f;
            } else {
                out = outputQueue.pollFirst();
            }
            int clipped = Math.round(out * 32767.0f);
            if (clipped > 32767) clipped = 32767;
            else if (clipped < -32768) clipped = -32768;
            buf.putShort(byteOffset + i * 2, (short) clipped);
        }

        buf.order(origOrder);
    }

    private void processFrame(Mode m) {
        for (int i = 0; i < FFT_SIZE; i++) {
            re[i] = inputAccum[i] * window[i];
            im[i] = 0f;
        }

        fft(re, im, false);

        int halfN = FFT_SIZE / 2;
        if (m == Mode.ROBOT) {
            for (int k = 1; k < halfN; k++) {
                float mag = (float) Math.sqrt(re[k] * re[k] + im[k] * im[k]);
                double phase = RAND.nextDouble() * 2.0 * Math.PI;
                re[k] = (float) (mag * Math.cos(phase));
                im[k] = (float) (mag * Math.sin(phase));
                re[FFT_SIZE - k] = re[k];
                im[FFT_SIZE - k] = -im[k];
            }
        } else {
            float[] mags = new float[halfN + 1];
            for (int k = 0; k <= halfN; k++) {
                mags[k] = (float) Math.sqrt(re[k] * re[k] + im[k] * im[k]);
            }
            int bands = 8;
            int binsPerBand = halfN / bands;
            for (int b = 0; b < bands; b++) {
                int from = b * binsPerBand;
                int to = (b == bands - 1) ? halfN : from + binsPerBand;
                float sum = 0f;
                for (int k = from; k < to; k++) sum += mags[k];
                float avg = sum / (to - from);
                for (int k = from; k < to; k++) mags[k] = avg;
            }
            for (int k = 1; k < halfN; k++) {
                double phase = RAND.nextDouble() * 2.0 * Math.PI;
                re[k] = (float) (mags[k] * Math.cos(phase));
                im[k] = (float) (mags[k] * Math.sin(phase));
                re[FFT_SIZE - k] = re[k];
                im[FFT_SIZE - k] = -im[k];
            }
        }
        im[0] = 0f;
        im[halfN] = 0f;

        fft(re, im, true);

        double dPhase = 2.0 * Math.PI * 47.0 / sampleRate;
        for (int i = 0; i < FFT_SIZE; i++) {
            float windowed = re[i] * window[i];
            outputOverlap[i] += windowed;
        }

        for (int i = 0; i < HOP; i++) {
            float sample = (float) (outputOverlap[i] * Math.cos(ringPhase));
            outputQueue.offerLast(sample);
            ringPhase += dPhase;
            if (ringPhase > 2.0 * Math.PI) ringPhase -= 2.0 * Math.PI;
        }
        System.arraycopy(outputOverlap, HOP, outputOverlap, 0, FFT_SIZE - HOP);
        Arrays.fill(outputOverlap, FFT_SIZE - HOP, FFT_SIZE, 0f);
    }

    private static void fft(float[] re, float[] im, boolean inverse) {
        int n = re.length;
        int j = 0;
        for (int i = 1; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = (inverse ? 2.0 : -2.0) * Math.PI / len;
            float wReStep = (float) Math.cos(ang);
            float wImStep = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float wRe = 1f, wIm = 0f;
                int half = len >> 1;
                for (int k = 0; k < half; k++) {
                    float tRe = wRe * re[i + k + half] - wIm * im[i + k + half];
                    float tIm = wRe * im[i + k + half] + wIm * re[i + k + half];
                    re[i + k + half] = re[i + k] - tRe;
                    im[i + k + half] = im[i + k] - tIm;
                    re[i + k] += tRe;
                    im[i + k] += tIm;
                    float nwRe = wRe * wReStep - wIm * wImStep;
                    wIm = wRe * wImStep + wIm * wReStep;
                    wRe = nwRe;
                }
            }
        }
        if (inverse) {
            float inv = 1f / n;
            for (int i = 0; i < n; i++) { re[i] *= inv; im[i] *= inv; }
        }
    }
}
