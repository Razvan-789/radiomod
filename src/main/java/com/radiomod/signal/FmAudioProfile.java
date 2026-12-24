package com.radiomod.signal;

/** Analogue reception and PCM processing shared by handhelds, scanners and world speakers. */
public final class FmAudioProfile {
    public static final double FULL_STATIC = 0.68;
    public record Mix(double audio, double noise, double distortion, boolean mono) { }

    private FmAudioProfile() { }

    public static Mix sample(boolean signal, double strength, double snr, int bandwidth, double multipath) {
        if (!signal) return new Mix(0, FULL_STATIC, 1, true);
        double weak = Math.max(unit((20 - strength) / 25), unit((16 - snr) / 18));
        double narrow = unit((180.0 - bandwidth) / 130);
        double wide = unit((bandwidth - 200.0) / 200) * unit((35 - strength) / 35);
        // Make reflections subtle under strong reception and more audible near the capture limit.
        double reflections = unit(multipath / 5) * (0.10 + 0.25 * weak);
        // Keep programme level steady through weak reception. Only blend it out at the capture limit.
        double capture = unit(Math.min((strength + 5) / 5, (snr + 2) / 5));
        double background = 0.20 * Math.pow(unit((50 - strength) / 50), 1.4);
        double interference = 0.35 * weak * weak + 0.20 * narrow + 0.24 * wide + 0.16 * reflections;
        double noise = Math.min(FULL_STATIC, Math.max(background + interference, FULL_STATIC * (1 - capture)));
        double distortion = unit(0.82 * weak + 0.35 * narrow + 0.25 * wide + 0.65 * reflections);
        return new Mix(Math.sqrt(capture), noise, distortion, strength <= 5);
    }

    /** 44.1 kHz PCM. Keep both channel histories warm so mono selection never restarts decoding. */
    public static final class Processor {
        private static final int TAPS = 95;
        private static final double[] LOW_PASS = lowPass();
        private final double[][] history = new double[2][TAPS * 2];
        private final double[] bass = new double[2];
        private final double[] warmth = new double[2];
        private int cursor;
        private int noiseState = 0x2468ACE1;
        private double lastNoise;
        private boolean analogue;

        public void mix(int left, int right, byte[] output, int offset, boolean analogue, boolean mono,
                        double audio, double noise, double distortion, double leftGain, double rightGain) {
            if (!analogue) {
                this.analogue = false;
                write(output, offset, left * audio * leftGain);
                write(output, offset + 2, right * audio * rightGain);
                return;
            }
            if (!this.analogue) {
                for (double[] channel : history) java.util.Arrays.fill(channel, 0);
                java.util.Arrays.fill(bass, 0);
                java.util.Arrays.fill(warmth, 0);
                lastNoise = 0;
                this.analogue = true;
            }
            noiseState = noiseState * 1103515245 + 12345;
            double random = ((noiseState >>> 16) - 32768) / 32768.0;
            double crackle = random * random * random;
            double staticSample = 32768 * noise * (0.25 * (random - 0.42 * lastNoise)
                    + 0.18 * distortion * crackle);
            lastNoise = random;
            double l = shape(left, 0, random, distortion, audio, staticSample);
            double r = shape(right, 1, random, distortion, audio, staticSample);
            cursor = (cursor + 1) % TAPS;
            double center = (l + r) * 0.5;
            write(output, offset, (mono ? center : l) * leftGain);
            write(output, offset + 2, (mono ? center : r) * rightGain);
        }

        private double shape(int sample, int channel, double random, double distortion,
                             double audio, double staticSample) {
            bass[channel] += 0.027 * (sample - bass[channel]);
            warmth[channel] += 0.40 * (sample - warmth[channel]);
            double warm = (0.58 * sample + 0.42 * warmth[channel] + 0.28 * bass[channel]) / 32768;
            // Weak analogue capture adds flutter and clipping before the receiver's audio low-pass.
            double drive = 1.05 + 3.2 * distortion;
            double driven = drive * warm * (1 + 0.42 * distortion * random);
            double coloured = 32768 * driven / Math.sqrt(1 + driven * driven) / Math.sqrt(drive);
            double[] buffer = history[channel];
            buffer[cursor] = buffer[cursor + TAPS] = coloured * audio + staticSample;
            double filtered = 0;
            int index = cursor + TAPS;
            for (int tap = 0; tap < TAPS; tap++) filtered += LOW_PASS[tap] * buffer[index - tap];
            return filtered;
        }

        private static double[] lowPass() {
            double[] taps = new double[TAPS];
            double cutoff = 15_000.0 / 44_100;
            double sum = 0;
            for (int tap = 0; tap < TAPS; tap++) {
                int offset = tap - TAPS / 2;
                double ideal = offset == 0 ? 2 * cutoff : Math.sin(2 * Math.PI * cutoff * offset) / (Math.PI * offset);
                double angle = 2 * Math.PI * tap / (TAPS - 1);
                taps[tap] = ideal * (0.42 - 0.50 * Math.cos(angle) + 0.08 * Math.cos(2 * angle));
                sum += taps[tap];
            }
            for (int tap = 0; tap < TAPS; tap++) taps[tap] /= sum;
            return taps;
        }

        public static int read(byte[] samples, int offset) {
            return (short) ((samples[offset + 1] << 8) | (samples[offset] & 255));
        }

        private static void write(byte[] output, int offset, double sample) {
            int value = (int) Math.round(Math.clamp(sample, Short.MIN_VALUE, Short.MAX_VALUE));
            output[offset] = (byte) value;
            output[offset + 1] = (byte) (value >> 8);
        }
    }

    private static double unit(double value) { return Math.clamp(value, 0, 1); }
}
