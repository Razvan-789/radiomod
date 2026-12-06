package com.radiomod.client.screen;

final class DigitalSpectrumShape {
    private DigitalSpectrumShape() {}

    static double sampledOffset(double frequency, int center, double binWidth) {
        return Math.max(0, Math.abs(frequency - center) - binWidth * .5);
    }

    static double envelope(double offset, double halfWidth) {
        double skirt = (offset - halfWidth * .92) / (halfWidth * .07);
        return skirt <= 0 ? 1 : Math.exp(-skirt * skirt);
    }

    static double[] echoPositions(int center, int width, int overhead, long time) {
        int count = overhead == 0 ? 0 : 2 + Math.min(2, overhead / 8);
        var positions = new double[count];
        double speed = .000065 + center % 7 * .000006;
        for (int i = 0; i < count; i++) {
            double phase = (time * speed + center * .000371 + i * .37) % 1;
            positions[i] = center - width / 2.0 + phase * width;
        }
        return positions;
    }

    static double multipath(double frequency, double binWidth, int width, int overhead, double[] positions) {
        double strongest = 0;
        for (int i = 0; i < positions.length; i++) {
            boolean hole = (i & 1) == 0;
            double spikeWidth = Math.max(binWidth * (hole ? 1.3 : .9), width * (hole ? .055 : .035));
            double ridge = Math.max(0, 1 - Math.abs(frequency - positions[i]) / spikeWidth);
            double effect = (hole ? -(4 + overhead * .25) : 2.5 + overhead * .16) * ridge * ridge;
            if (Math.abs(effect) > Math.abs(strongest)) strongest = effect;
        }
        return strongest;
    }
}
