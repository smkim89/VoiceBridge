package dev.voicebridge;

import android.app.Activity;
import android.content.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int INK = 0xFF102F32, MUTED = 0xFF496366, TEAL = 0xFF00695F;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat date = new SimpleDateFormat("M월 d일 (E)  HH:mm:ss", Locale.KOREA);
    private final Recordings rows = new Recordings();
    private File[] files = {};
    private TextView summary, elapsed;
    private SeekBar seek;
    private LinearLayout controls;
    private MediaPlayer player;
    private LoudnessEnhancer enhancer;
    private Button boost;
    private File selected;
    private boolean ready, dragging, visible;
    private int epoch;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        int appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().setDecorFitsSystemWindows(false);
        LinearLayout root = column();
        root.post(() -> {
            WindowInsetsController controller = root.getWindowInsetsController();
            if (controller != null) controller.setSystemBarsAppearance(appearance, appearance);
        });
        root.setBackgroundColor(0xFFF2F7F6);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left + dp(18), bars.top + dp(18), bars.right + dp(18), bars.bottom + dp(8));
            return insets;
        });
        root.addView(label("VOICE BRIDGE", 13, TEAL, true));
        LinearLayout header = row();
        header.addView(label("워치 녹음", 29, INK, true), weight());
        Button sync = button("동기화", TEAL, 0xFFFFFFFF);
        sync.setOnClickListener(v -> {
            Inbox.enqueue(this);
            toast("워치에서 보낸 녹음을 확인합니다.");
        });
        header.addView(sync);
        root.addView(header);
        root.addView(new WatchControl(this));
        Button watch = button("워치 앱 설치 · 업데이트", INK, 0xFFFFFFFF);
        watch.setOnClickListener(v -> startActivity(new Intent(this, WatchSetupActivity.class)));
        root.addView(watch);
        Button mail = button("에이전트 메일  ·  최근 1시간 보내기 및 설정", 0xFFDDF3EC, TEAL);
        mail.setOnClickListener(v -> startActivity(new Intent(this, MailActivity.class)));
        root.addView(mail);
        summary = label("녹음 확인 중…", 14, MUTED, false);
        summary.setPadding(0, dp(6), 0, dp(18));
        root.addView(summary);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(dp(9));
        list.setAdapter(rows);
        TextView empty = label("아직 받은 녹음이 없어요\n\n워치에서 자동 감지를 켜고 말해 보세요.\n대화가 끝나면 녹음이 전송됩니다.", 16, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setEmptyView(empty);
        controls = row();
        controls.setVisibility(View.GONE);
        elapsed = label("", 14, INK, true);
        seek = new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(TEAL));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (ready) player.seekTo(s.getProgress());
            }
            public void onProgressChanged(SeekBar s, int pos, boolean user) {
                elapsed.setText(time(pos) + " / " + time(s.getMax()));
            }
        });
        controls.addView(elapsed);
        controls.addView(seek, new LinearLayout.LayoutParams(0, dp(56), 1));
        boost = button("음량 증폭", 0xFFDDF3EC, TEAL);
        boost.setAllCaps(false);
        boost.setTextSize(13);
        boost.setOnClickListener(v -> chooseGain());
        controls.addView(boost);
        root.addView(controls);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        Inbox.enqueue(this);
        scan();
        tick.run();
    }

    private void scan() {
        int token = epoch;
        File inbox = new File(getFilesDir(), "inbox");
        io.execute(() -> {
            File[] next = inbox.listFiles((dir, name) -> name.endsWith(".m4a"));
            if (next != null) {
                Arrays.sort(next, Comparator.comparingLong(File::lastModified).reversed()
                        .thenComparing(File::getName));
            }
            ui.post(() -> {
                if (!visible || token != epoch) return;
                files = next == null ? new File[0] : next;
                summary.setText("이 휴대폰에 저장된 녹음 " + files.length + "개");
                rows.notifyDataSetChanged();
                ui.postDelayed(this::scan, 5000);
            });
        });
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (ready && !dragging) seek.setProgress(player.getCurrentPosition());
            ui.postDelayed(this, 500);
        }
    };

    @Override protected void onPause() {
        visible = false;
        epoch++;
        ui.removeCallbacksAndMessages(null);
        release();
        super.onPause();
    }

    @Override protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void release() {
        resetGain();
        if (player != null) player.release();
        player = null;
        selected = null;
        ready = dragging = false;
        controls.setVisibility(View.GONE);
        rows.notifyDataSetChanged();
    }

    private void toggle(File file) {
        if (file.equals(selected)) {
            if (!ready) return;
            if (player.isPlaying()) player.pause();
            else player.start();
            rows.notifyDataSetChanged();
            return;
        }
        release();
        selected = file;
        player = new MediaPlayer();
        player.setOnCompletionListener(p -> { if (p == player) release(); });
        player.setOnErrorListener((p, what, extra) -> {
            if (p == player) playbackError();
            return true;
        });
        player.setOnPreparedListener(p -> {
            if (p != player) return;
            ready = true;
            seek.setMax(p.getDuration());
            seek.setProgress(0);
            elapsed.setText("0:00 / " + time(p.getDuration()));
            controls.setVisibility(View.VISIBLE);
            p.start();
            rows.notifyDataSetChanged();
        });
        try {
            player.setDataSource(file.getAbsolutePath());
            player.prepareAsync();
            rows.notifyDataSetChanged();
        } catch (IOException | IllegalArgumentException | IllegalStateException e) {
            playbackError();
        }
    }

    private void chooseGain() {
        MediaPlayer session = player;
        if (!ready || session == null) return;
        PopupMenu menu = new PopupMenu(this, boost);
        for (int db : new int[]{0, 6, 12, 18}) {
            String title = db == 0 ? "원본 음량" : "+" + db + " dB";
            menu.getMenu().add(title).setOnMenuItemClickListener(item -> {
                if (ready && session == player) applyGain(session, db);
                return true;
            });
        }
        menu.show();
    }

    private void applyGain(MediaPlayer session, int db) {
        if (db == 0) {
            resetGain();
            return;
        }
        try {
            int id = session.getAudioSessionId();
            if (id <= 0) throw new IllegalStateException();
            if (enhancer == null) enhancer = new LoudnessEnhancer(id);
            enhancer.setTargetGain(db * 100);
            if (enhancer.setEnabled(true) != AudioEffect.SUCCESS || !enhancer.getEnabled())
                throw new IllegalStateException();
            boost.setText("+" + db + " dB");
        } catch (RuntimeException | LinkageError unavailable) {
            resetGain();
            toast("현재 기기에서 음량 증폭을 사용할 수 없어 원본으로 재생합니다.");
        }
    }

    private void resetGain() {
        if (enhancer != null) {
            try { enhancer.release(); } catch (RuntimeException ignored) { }
            enhancer = null;
        }
        boost.setText("음량 증폭");
    }

    private void playbackError() {
        release();
        toast("녹음을 재생할 수 없습니다.");
    }

    private void share(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(this, "dev.voicebridge.files", file);
            Intent send = new Intent(Intent.ACTION_SEND).setType("audio/mp4")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri("녹음", uri));
            startActivity(Intent.createChooser(send, "녹음 공유"));
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            toast("이 녹음을 공유할 수 없습니다.");
        }
    }

    private final class Recordings extends BaseAdapter {
        public int getCount() { return files.length; }
        public File getItem(int i) { return files[i]; }
        public long getItemId(int i) { return i; }
        public View getView(int i, View recycled, ViewGroup parent) {
            LinearLayout card = recycled == null ? column() : (LinearLayout) recycled;
            if (recycled == null) {
                card.setPadding(dp(16), dp(16), dp(16), dp(10));
                card.setBackground(pill(0xFFFFFFFF, 18));
                card.addView(label("", 17, INK, true));
                LinearLayout actions = row();
                actions.setPadding(0, dp(8), 0, 0);
                actions.addView(label("", 14, MUTED, false), weight());
                actions.addView(button("메일", 0xFFFFFFFF, TEAL));
                actions.addView(button("", 0xFFDDF3EC, TEAL));
                card.addView(actions);
            }
            File f = files[i];
            ((TextView) card.getChildAt(0)).setText(date.format(new Date(f.lastModified())));
            LinearLayout actions = (LinearLayout) card.getChildAt(1);
            ((TextView) actions.getChildAt(0)).setText(android.text.format.Formatter.formatFileSize(MainActivity.this, f.length()));
            actions.getChildAt(1).setOnClickListener(v -> startActivity(
                    new Intent(MainActivity.this, MailActivity.class).putExtra("clip", f.getName())));
            card.setOnLongClickListener(v -> { share(f); return true; });
            Button play = (Button) actions.getChildAt(2);
            play.setText(!f.equals(selected) ? "재생" : !ready ? "준비 중" : player.isPlaying() ? "일시 정지" : "계속 재생");
            play.setOnClickListener(v -> toggle(f));
            return card;
        }
    }

    private String time(int ms) {
        return String.format(Locale.ROOT, "%d:%02d", ms / 60000, ms / 1000 % 60);
    }
    private void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_SHORT).show(); }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }
    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    private GradientDrawable pill(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }
    private TextView label(String value, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }
    private Button button(String value, int bg, int fg) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setBackground(pill(bg, 24));
        b.setStateListAnimator(null);
        return b;
    }
}
