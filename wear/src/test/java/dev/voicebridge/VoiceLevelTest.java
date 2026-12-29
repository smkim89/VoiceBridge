package dev.voicebridge;

import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class VoiceLevelTest {
    private final VoiceLevel level = new VoiceLevel();

    private static short[] signal(int amplitude) {
        short[] frame = new short[320];
        for (int i = 0; i < frame.length; i++)
            frame[i] = (short) Math.round(amplitude * Math.sin(2 * Math.PI * 250 * i / 16000));
        return frame;
    }

    private static double rms(short[] frame) {
        long sum = 0;
        for (short sample : frame) sum += sample * sample;
        return Math.sqrt((double) sum / frame.length);
    }

    private double gainDb(int amplitude) {
        short[] raw = signal(amplitude);
        short[] out = raw.clone();
        for (int i = 0; i < 50; i++) {
            System.arraycopy(raw, 0, out, 0, raw.length);
            level.process(out, true);
        }
        double gain = 20 * Math.log10(rms(out) / rms(raw));
        System.out.println("PCM peak " + amplitude + ", gain dB " + gain);
        return gain;
    }

    @Test public void quietVoiceIsRaisedWithinBound() {
        assertEquals(18.06, gainDb(300), 0.05);
    }

    @Test public void ordinarySpeechGetsLessBoost() {
        assertEquals(8.12, gainDb(2000), 0.1);
        assertEquals(0, gainDb(12000), 0.01);
    }

    @Test public void suddenLoudSignalDoesNotWrapOrClip() {
        gainDb(300);
        short[] loud = new short[320];
        for (int i = 0; i < 320; i++) loud[i] = i % 2 == 0 ? Short.MIN_VALUE : Short.MAX_VALUE;
        level.process(loud, true);
        for (int i = 0; i < 320; i++) {
            assertEquals(i % 2 == 0, loud[i] < 0);
            assertTrue(Math.abs((int) loud[i]) <= 30000);
        }
    }

    @Test public void quietRoomStaysQuietAndPauseClearsBoost() {
        short[] noise = signal(150);
        short[] copy = noise.clone();
        level.process(copy, false);
        assertArrayEquals(noise, copy);
        gainDb(300);
        Arrays.fill(copy, (short) 0);
        for (int i = 0; i < 30; i++) level.process(copy, false);
        assertEquals(0, rms(copy), 0);
        short[] after = noise.clone();
        level.process(after, false);
        assertArrayEquals(noise, after);
    }

    @Test public void resetDropsPreviousSpeakerGain() {
        gainDb(300);
        level.reset();
        short[] raw = signal(80), out = raw.clone();
        level.process(out, false);
        assertArrayEquals(raw, out);
    }
}
