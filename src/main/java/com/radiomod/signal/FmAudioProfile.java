package com.radiomod.signal;

/** One reception-to-audio curve for scanners, handhelds and world speakers. */
public final class FmAudioProfile {
    public static final double STATIC_FLOOR = .12;
    public record Mix(double audio, double noise, double distortion) { }
    private FmAudioProfile() { }
    public static Mix sample(boolean signal, double strength, double snr, int bandwidth, double multipath) {
        if (!signal) return new Mix(0, .68, 0);
        double audio, noise;
        if (snr >= 24) { audio = 1; noise = .015; }
        else if (snr >= 16) { double f=(24-snr)/8; audio=lerp(f,1,.88); noise=lerp(f,.015,.04); }
        else if (snr >= 8) { double f=(16-snr)/8; audio=lerp(f,.88,.58); noise=lerp(f,.04,.12); }
        else if (snr >= 4) { double f=(8-snr)/4; audio=lerp(f,.58,.24); noise=lerp(f,.12,.34); }
        else { double f=clamp((4-snr)/6); audio=lerp(f,.24,0); noise=lerp(f,.34,.68); }
        double fade=clamp((strength-5)/15);
        double narrow=clamp((180.0-bandwidth)/130), wide=clamp((bandwidth-200.0)/200)*clamp((30-strength)/35);
        double mp=clamp(multipath/5);
        double minimum=Math.max(clamp(.015+narrow*.46+wide*.45),mp*.3);
        audio*=lerp(fade,.18,1)*clamp(1-narrow*.25-wide*.15-mp*.25);
        noise=Math.max(STATIC_FLOOR,Math.max(minimum,Math.max(noise,lerp(fade,.62,.08))));
        return new Mix(audio,noise,mp);
    }
    public static double distort(double sample, double amount) {
        double n=sample/32768.0;
        return 32768*(n*(1+amount*.55)-amount*.55*n*n*n);
    }
    /** Stereo analogue coloration; digital samples bypass every processing stage. */
    public static final class Processor {
        private final double[] bass = new double[2], treble = new double[2];
        public double process(double sample, int channel, boolean analogue, double multipath) {
            if (!analogue) {
                bass[channel] = treble[channel] = 0;
                return sample;
            }
            // A gentle low shelf and high-frequency roll-off at 44.1 kHz.
            bass[channel] += .025 * (sample - bass[channel]);
            treble[channel] += .72 * (sample - treble[channel]);
            double warm = .94 * (treble[channel] + .12 * bass[channel]);
            return distort(warm, multipath);
        }
    }
    private static double clamp(double v) { return Math.clamp(v,0,1); }
    private static double lerp(double f,double a,double b) { return a+clamp(f)*(b-a); }
}
