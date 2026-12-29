package dev.voicebridge;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.Locale;

public final class MainActivity extends Activity {
    private TextView status, queue;
    private Button control;
    private String hint;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            status.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (getActionBar() != null) getActionBar().hide();
        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setBackgroundColor(0xff090e15);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER);
        body.setPadding(dp(20), dp(19), dp(20), dp(19));
        scroller.addView(body);
        TextView brand = label(body, 12, 0xff8ae8cc);
        brand.setText("VoiceBridge");
        status = label(body, 14, 0xfff0f4ff);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        control = button(body);
        control.setOnClickListener(v -> {
            hint = null;
            if (RecorderService.active) {
                startService(new Intent(this, RecorderService.class).setAction(RecorderService.STOP));
            } else if (!has(Manifest.permission.RECORD_AUDIO)) {
                requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            } else {
                startCapture();
            }
        });
        queue = label(body, 12, 0xffbdc8da);
        Button retry = button(body);
        retry.setText("다시 전송");
        retry.setTextColor(0xffc6d8f3);
        retry.setBackgroundColor(0x00000000);
        retry.setOnClickListener(v -> {
            Outbox.enqueue(this);
            android.widget.Toast.makeText(this, "전송 요청 완료", android.widget.Toast.LENGTH_SHORT).show();
        });
        setContentView(scroller);
        Outbox.enqueue(this);
    }

    private int dp(int size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private TextView label(LinearLayout body, int size, int color) {
        TextView view = new TextView(this);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(size);
        view.setTextColor(color);
        body.addView(view);
        return view;
    }

    private Button button(LinearLayout body) {
        Button button = new Button(this);
        button.setTextSize(14);
        button.setPadding(0, 0, 0, 0);
        button.setMinWidth(0);
        body.addView(button, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        return button;
    }

    private boolean has(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void startCapture() {
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)
                && !getPreferences(0).getBoolean("asked", false)) {
            getPreferences(0).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            return;
        }
        try {
            startForegroundService(new Intent(this, RecorderService.class));
        } catch (RuntimeException unavailable) {
            hint = "시작 실패 · 다시 시도";
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (has(Manifest.permission.RECORD_AUDIO)) startCapture();
        else hint = "마이크 권한 필요";
    }

    private void render() {
        boolean active = RecorderService.active;
        long start = RecorderService.startMs;
        long seconds = Math.max(0, (SystemClock.elapsedRealtime() - start) / 1000);
        status.setText(active && start > 0
                ? String.format(Locale.KOREA, "대화 저장 중 %02d:%02d", seconds / 60, seconds % 60)
                : active || hint == null ? RecorderService.message : hint);
        control.setText(active ? "감지 끄기" : "자동 감지 켜기");
        control.setTextColor(0xff09151b);
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(dp(22));
        fill.setColor(active ? 0xffff978c : 0xff8ae8cc);
        control.setBackground(fill);
        File directory = new File(getFilesDir(), "outbox");
        String[] pending = directory.list((dir, name) -> name.endsWith(".m4a"));
        queue.setText("수신 확인 대기 " + (pending == null ? 0 : pending.length) + "건");
    }

    @Override protected void onResume() {
        super.onResume();
        refresh.run();
    }

    @Override protected void onPause() {
        status.removeCallbacks(refresh);
        super.onPause();
    }
}
