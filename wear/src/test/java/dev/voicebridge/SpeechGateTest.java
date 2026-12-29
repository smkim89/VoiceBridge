package dev.voicebridge;

import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class SpeechGateTest {
    private final List<Integer> samples = new ArrayList<>();
    private final List<Integer> ends = new ArrayList<>();
    private final short[] frame = new short[320];
    private int sequence;
    private final SpeechGate gate = new SpeechGate(new SpeechGate.Sink() {
        public void write(short[] pcm) {
            assertEquals(pcm[0], pcm[319]);
            samples.add((int) pcm[0]);
        }
        public void finish() { ends.add(samples.size()); }
    });

    private void feed(int count, boolean voice) throws IOException {
        for (int i = 0; i < count; i++) {
            Arrays.fill(frame, (short) ++sequence);
            gate.accept(frame, voice);
        }
    }

    private void contiguous(int first, int last) {
        assertEquals(last - first + 1, samples.size());
        for (int i = first; i <= last; i++) assertEquals(i, samples.get(i - first).intValue());
    }

    @Test public void idleKeepsOnlyLatestSecondDespiteReusedInput() throws IOException {
        feed(500, false);
        feed(4, true);
        assertTrue(samples.isEmpty());
        assertFalse(gate.recording());
        feed(1, true);
        assertTrue(gate.recording());
        contiguous(455, 505);
    }

    @Test public void countsFiveVotesWithinSlidingTenFrameWindow() throws IOException {
        feed(1, true);
        feed(6, false);
        feed(4, true);
        assertFalse(gate.recording());
        feed(5, false);
        feed(1, true);
        assertTrue(gate.recording());
        contiguous(1, 17);
    }

    @Test public void silenceRequiresThreeUnbrokenSeconds() throws IOException {
        feed(5, true);
        feed(149, false);
        feed(1, true);
        feed(149, false);
        assertTrue(ends.isEmpty());
        feed(1, false);
        assertFalse(gate.recording());
        feed(600, false);
        gate.stop();
        assertEquals(List.of(305), ends);
        contiguous(1, 305);
    }

    @Test public void continuousSpeechRotatesWithoutLossOrOverlap() throws IOException {
        feed(12005, true);
        gate.stop();
        gate.stop();
        assertEquals(List.of(6000, 12000, 12005), ends);
        contiguous(1, 12005);
    }

    @Test public void pauseAcrossSplitIsPreservedIfSpeechResumes() throws IOException {
        feed(5980, true);
        feed(149, false);
        assertEquals(6000, samples.size());
        feed(1, true);
        gate.stop();
        assertEquals(List.of(6000, 6130), ends);
        contiguous(1, 6130);
    }

    @Test public void silenceAcrossSplitNeverCreatesSilentFile() throws IOException {
        feed(5990, true);
        feed(150, false);
        assertFalse(gate.recording());
        gate.stop();
        assertEquals(List.of(6000), ends);
        contiguous(1, 6000);
    }

    @Test public void stopForgetsOldInputAndVotes() throws IOException {
        feed(4, true);
        gate.stop();
        feed(4, true);
        assertTrue(samples.isEmpty());
        feed(1, true);
        gate.stop();
        contiguous(5, 9);
        assertEquals(List.of(5), ends);
    }

    @Test public void invalidFrameRejectedBeforeStateChanges() {
        assertThrows(IllegalArgumentException.class, () -> gate.accept(new short[319], true));
        assertFalse(gate.recording());
    }

    @Test public void failedFinishLeavesGateClosed() throws IOException {
        SpeechGate failing = new SpeechGate(new SpeechGate.Sink() {
            public void write(short[] pcm) { }
            public void finish() throws IOException { throw new IOException(); }
        });
        for (int i = 0; i < 5; i++) failing.accept(frame, true);
        assertThrows(IOException.class, failing::stop);
        assertFalse(failing.recording());
        failing.stop();
    }
}
