package dev.voicebridge;

/** Per-microphone level control for 20 ms mono PCM16. Run VAD before processing. */
final class VoiceLevel {
    private static final double TARGET_RMS = 3600; // about -19 dBFS
    private static final double MAX_GAIN = 8.0;    // +18 dB
    private static final double KNEE = 23500;
    private static final double HEADROOM = 6500;
    private double gain = 1;
    private int hold;

    void reset() {
        hold = 0;
        gain = 1;
    }

    void process(short[] frame, boolean speech) {
        if (!speech && hold == 0 && gain == 1) return;
        long energy = 0;
        int peak = 0;
        for (short sample : frame) {
            energy += sample * sample;
            peak = Math.max(peak, Math.abs((int) sample));
        }
        double rms = Math.sqrt((double) energy / frame.length);
        double desired;
        if (speech && rms >= 32) {
            // Raise only detected speech, never hunt for gain in a quiet room.
            desired = Math.max(1, Math.min(MAX_GAIN, TARGET_RMS / rms));
            hold = 12;
        } else if (hold > 0) {
            hold--;
            desired = gain;
        } else {
            desired = 1;
        }
        desired = Math.min(desired, Math.max(1, KNEE / Math.max(1, peak)));
        double next = gain + (desired - gain) * (desired < gain ? 0.82 : 0.22);
        if (desired == 1 && next < 1.001) next = 1;
        // Reduce gain quickly for a sudden loud speaker. Smooth increases across the frame.
        int ramp = next < gain ? Math.min(32, frame.length) : frame.length;
        double delta = (next - gain) / ramp;
        for (int i = 0; i < frame.length; i++) {
            double value = frame[i] * (i < ramp ? gain + delta * (i + 1) : next);
            double over = Math.abs(value) - KNEE;
            if (over > 0) value = Math.copySign(KNEE + HEADROOM * over / (HEADROOM + over), value);
            frame[i] = (short) Math.round(value);
        }
        gain = next;
    }
}
