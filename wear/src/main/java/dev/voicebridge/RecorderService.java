package dev.voicebridge;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.*;
import android.os.*;
import com.konovalov.vad.webrtc.VadWebRTC;
import com.konovalov.vad.webrtc.config.*;
import java.io.*;
import java.util.Arrays;

public final class RecorderService extends Service {
    static final String STOP = "dev.voicebridge.STOP";
    static volatile boolean active;
    static volatile long startMs;
    static volatile String message = "자동 감지 꺼짐", state = "IDLE";
    private static RecorderService current; // Main looper only
    private final HandlerThread thread = new HandlerThread("VoiceBridgeAudio");
    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler worker;
    private PowerManager.WakeLock wake;
    private volatile boolean stopping;
    private int failures;
    private static final int[] RETRY_SECONDS = {3, 10, 30, 60, 120, 180};

    @Override public void onCreate() {
        super.onCreate();
        thread.start();
        worker = new Handler(thread.getLooper());
        wake = getSystemService(PowerManager.class).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "VoiceBridge:capture");
        wake.setReferenceCounted(false);
    }

    private Notification notification() {
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, RecorderService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return ResumeReminder.base(this).setContentTitle("VoiceBridge · " + message)
                .setContentText("마이크 사용 중 · 말소리를 감지하면 저장합니다")
                .setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "감지 끄기", stop).build()).build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (stopping || (intent != null && STOP.equals(intent.getAction()))
                || (intent == null && !ResumeReminder.wanted(this))) {
            requestStop(this);
            if (current == null) stopSelf();
            return START_NOT_STICKY;
        }
        if (active) return START_STICKY;
        try {
            message = "마이크 준비 중";
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            ResumeReminder.enable(this, true);
            current = this;
            active = true;
            state = "RECOVERING";
            worker.post(this::capture);
            return START_STICKY;
        } catch (RuntimeException denied) {
            message = "마이크 권한 확인";
            ResumeReminder.show(this, message);
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    static void requestStop(Context context) {
        ResumeReminder.enable(context, false);
        if (current != null) current.shutdown("자동 감지 꺼짐", false);
    }

    private void shutdown(String reason, boolean notify) {
        if (stopping) return;
        stopping = true;
        state = "STOPPING";
        startMs = 0;
        message = "감지 종료 중";
        // The capture loop releases the mic and commits its last clip before this runs.
        worker.post(() -> main.post(() -> {
            if (current != this) return;
            message = reason;
            active = false;
            state = "IDLE";
            current = null;
            stopForeground(STOP_FOREGROUND_REMOVE);
            if (notify) ResumeReminder.show(this, reason);
            stopSelf();
        }));
    }

    private void publish(String next, String label) {
        main.post(() -> {
            if (stopping || current != this) return;
            startMs = "RECORDING".equals(next) ? SystemClock.elapsedRealtime() : 0;
            message = label;
            state = next;
            if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                getSystemService(NotificationManager.class).notify(1, notification());
            }
        });
    }

    private final class ClipSink implements SpeechGate.Sink {
        private AacClip clip;
        @Override public void write(short[] frame) throws IOException {
            if (clip == null) {
                if (getFilesDir().getUsableSpace() < 16L * 1024 * 1024) throw new Full();
                clip = new AacClip(new File(getFilesDir(), "outbox"));
            }
            clip.write(frame);
        }
        @Override public void finish() throws IOException {
            if (clip == null) return;
            AacClip last = clip;
            clip = null;
            last.finish();
            try { Outbox.enqueue(RecorderService.this); }
            catch (RuntimeException unavailable) { /* Final file remains in the outbox. */ }
        }
        void abort() { if (clip != null) clip.abort(); }
    }

    private static final class Full extends IOException { }

    private void capture() {
        if (stopping) return;
        try {
            wake.acquire(180_000);
            listen();
        } catch (Full full) {
            main.post(() -> shutdown("저장 공간 부족", true));
        } catch (SecurityException denied) {
            main.post(() -> shutdown("마이크 권한 확인", true));
        } catch (LinkageError unsupported) {
            main.post(() -> shutdown("음성 감지 초기화 실패", true));
        } catch (IOException | RuntimeException error) {
            if (stopping) return;
            if (failures >= RETRY_SECONDS.length) {
                main.post(() -> shutdown("자동 감지 중단", true));
                return;
            }
            int delay = RETRY_SECONDS[failures++];
            publish("RECOVERING", delay + "초 후 재시도");
            worker.postDelayed(this::capture, delay * 1000L);
        } finally {
            if (wake.isHeld()) wake.release();
        }
    }

    private void listen() throws IOException {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            throw new SecurityException();
        int channel = AudioFormat.CHANNEL_IN_MONO;
        int pcm = AudioFormat.ENCODING_PCM_16BIT;
        int minimum = AudioRecord.getMinBufferSize(16000, channel, pcm);
        if (minimum <= 0) throw new IOException();
        ClipSink sink = new ClipSink();
        SpeechGate gate = new SpeechGate(sink);
        VoiceLevel level = new VoiceLevel();
        short[] frame = new short[320];
        AudioRecord input = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, channel, pcm,
                Math.max(minimum, 128000));
        try (VadWebRTC vad = new VadWebRTC(SampleRate.SAMPLE_RATE_16K, FrameSize.FRAME_SIZE_320,
                Mode.AGGRESSIVE, 0, 0)) {
            input.startRecording();
            if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException();
            publish("WAITING", "말소리 대기 중");
            long refresh = SystemClock.elapsedRealtime() + 60_000;
            int offset = 0;
            int checkFrames = 0;
            boolean muted = false;
            while (!stopping) {
                int n = input.read(frame, offset, frame.length - offset, AudioRecord.READ_BLOCKING);
                if (n <= 0) throw new IOException();
                offset += n;
                if (offset < frame.length) continue;
                offset = 0;
                if (stopping) break;
                if (++checkFrames == 50) {
                    checkFrames = 0;
                    AudioRecordingConfiguration config = input.getActiveRecordingConfiguration();
                    boolean blocked = config != null && config.isClientSilenced();
                    if (blocked != muted) {
                        muted = blocked;
                        level.reset();
                        gate.stop();
                        if (muted) publish("MUTED", "마이크 사용 제한");
                        else publish("WAITING", "말소리 대기 중");
                    }
                }
                boolean before = gate.recording();
                if (!muted) {
                    boolean voice = vad.isSpeech(frame);
                    level.process(frame, voice);
                    gate.accept(frame, voice);
                }
                if (gate.recording() != before) {
                    if (before) publish("WAITING", "말소리 대기 중");
                    else publish("RECORDING", "대화 저장 중");
                }
                if (SystemClock.elapsedRealtime() >= refresh) {
                    failures = 0;
                    wake.acquire(180_000);
                    refresh = SystemClock.elapsedRealtime() + 60_000;
                }
            }
        } finally {
            input.release();
            Arrays.fill(frame, (short) 0);
            try { gate.stop(); } finally { sink.abort(); }
        }
    }

    @Override public void onDestroy() {
        stopping = true;
        thread.quitSafely();
        if (current == this) {
            current = null;
            active = false;
            state = "IDLE";
            startMs = 0;
            message = "자동 감지 중단";
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
