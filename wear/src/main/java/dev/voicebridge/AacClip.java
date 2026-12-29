package dev.voicebridge;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Owned exclusively by the recorder thread. Only finalized .m4a files enter sync. */
final class AacClip {
    private static final int RATE = 16_000;
    private static final long POLL_US = 10_000;
    private final File partial, target;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private MediaCodec codec;
    private MediaMuxer muxer;
    private int track = -1;
    private long samples;
    private long firstTimestamp;
    private boolean hasAudio;

    AacClip(File outbox) throws IOException {
        String id = UUID.randomUUID().toString();
        partial = new File(outbox, id + ".part");
        target = new File(outbox, id + ".m4a");
        if (!outbox.isDirectory() && !outbox.mkdirs()) throw new IOException("Cannot create outbox");
        try {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 32_000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2048);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(partial.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } catch (IOException | RuntimeException failure) {
            abort();
            throw new IOException("Cannot initialize AAC recording", failure);
        }
    }

    void write(short[] frame) throws IOException {
        if (frame == null || frame.length != 320) throw new IOException("Expected 20 ms PCM frame");
        try {
            long deadline = SystemClock.elapsedRealtime() + 2_000;
            int offset = 0;
            while (offset < frame.length) {
                int index = acquireInput(deadline);
                ByteBuffer input = codec.getInputBuffer(index);
                if (input == null || input.capacity() < 2) throw new IOException("Missing PCM buffer");
                input.clear();
                int count = Math.min(frame.length - offset, input.remaining() / 2);
                input.order(ByteOrder.nativeOrder()).asShortBuffer().put(frame, offset, count);
                codec.queueInputBuffer(index, 0, count * 2, timestamp(), 0);
                samples += count;
                offset += count;
                drain(false, deadline);
            }
        } catch (IOException | RuntimeException failure) {
            abort();
            throw new IOException("Cannot encode PCM", failure);
        }
    }

    private long timestamp() { return samples * 1_000_000L / RATE; }

    private int acquireInput(long deadline) throws IOException {
        if (codec == null) throw new IOException("Recording closed");
        while (SystemClock.elapsedRealtime() < deadline) {
            int index = codec.dequeueInputBuffer(POLL_US);
            if (index >= 0) return index;
            drain(false, deadline);
        }
        throw new IOException("AAC input timeout");
    }

    private void drain(boolean finishing, long deadline) throws IOException {
        while (SystemClock.elapsedRealtime() < deadline) {
            int index = codec.dequeueOutputBuffer(info, finishing ? POLL_US : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!finishing) return;
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (track >= 0) throw new IOException("Unexpected AAC format change");
                track = muxer.addTrack(codec.getOutputFormat());
                muxer.start();
            } else if (index >= 0) {
                try {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0)
                        append(index);
                } finally {
                    codec.releaseOutputBuffer(index, false);
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    if (!finishing) throw new IOException("Unexpected AAC end of stream");
                    return;
                }
            }
        }
        throw new IOException("AAC drain timeout");
    }

    private void append(int index) throws IOException {
        ByteBuffer output = codec.getOutputBuffer(index);
        if (output == null || track < 0) throw new IOException("Missing AAC output or track");
        if (!hasAudio) firstTimestamp = info.presentationTimeUs;
        info.presentationTimeUs -= firstTimestamp;
        muxer.writeSampleData(track, output, info);
        hasAudio = true;
    }

    File finish() throws IOException {
        try {
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            int index = acquireInput(deadline);
            codec.queueInputBuffer(index, 0, 0, timestamp(), MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            drain(true, deadline);
            if (!hasAudio || samples == 0) throw new IOException("Empty recording");
            muxer.stop();
            muxer.release();
            muxer = null;
            if (partial.length() == 0) throw new IOException("Empty M4A file");
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            return target;
        } catch (RuntimeException failure) {
            throw new IOException("Cannot finalize M4A", failure);
        } finally {
            abort();
        }
    }

    void abort() {
        if (codec != null) {
            try { codec.release(); } catch (RuntimeException ignored) { }
            codec = null;
        }
        if (muxer != null) {
            try { muxer.release(); } catch (RuntimeException ignored) { }
            muxer = null;
        }
        try { partial.delete(); } catch (SecurityException ignored) { }
    }
}
