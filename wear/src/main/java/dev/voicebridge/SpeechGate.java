package dev.voicebridge;

import java.io.IOException;
import java.util.Arrays;

/** Confined to the capture worker. Sink consumes each borrowed frame synchronously. */
final class SpeechGate {
    interface Sink {
        void write(short[] frame) throws IOException;
        void finish() throws IOException;
    }

    private static final int SAMPLES = 320;
    private static final int PREROLL = 50;
    private static final int QUIET = 150;
    private static final int LIMIT = 6000;
    private static final int WINDOW = (1 << 10) - 1;
    private final Sink sink;
    // Idle uses 50 slots. Across a split, defer up to 3 s until speech resumes.
    private final short[][] buffer = new short[QUIET][SAMPLES];
    private int head, count, votes, quiet, written;
    private boolean active;

    SpeechGate(Sink sink) { this.sink = sink; }

    boolean recording() { return active; }

    void accept(short[] frame, boolean voice) throws IOException {
        if (frame.length != SAMPLES) throw new IllegalArgumentException("Expected 320 PCM samples");
        if (!active) {
            votes = ((votes << 1) | (voice ? 1 : 0)) & WINDOW;
            if (Integer.bitCount(votes) < 5) {
                remember(frame, PREROLL);
                return;
            }
            active = true;
        }
        quiet = voice ? 0 : quiet + 1;
        if (written == 0 && !voice) {
            // The previous clip ended exactly at the size limit. Never open a silent clip.
            if (quiet == QUIET) stop();
            else remember(frame, QUIET);
            return;
        }
        while (count > 0) {
            short[] pending = buffer[head];
            sink.write(pending);
            Arrays.fill(pending, (short) 0);
            written++;
            head = (head + 1) % QUIET;
            count--;
        }
        sink.write(frame);
        written++;
        if (quiet == QUIET) stop();
        else if (written == LIMIT) {
            written = 0;
            sink.finish();
        }
    }

    private void remember(short[] frame, int capacity) {
        if (count == capacity) {
            Arrays.fill(buffer[head], (short) 0);
            head = (head + 1) % QUIET;
            count--;
        }
        System.arraycopy(frame, 0, buffer[(head + count) % QUIET], 0, SAMPLES);
        count++;
    }

    void stop() throws IOException {
        boolean open = written > 0;
        active = false;
        head = count = votes = quiet = written = 0;
        for (short[] frame : buffer) Arrays.fill(frame, (short) 0);
        if (open) sink.finish();
    }
}
