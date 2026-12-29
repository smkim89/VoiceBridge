package dev.voicebridge;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.NodeClient;
import com.google.android.gms.wearable.Wearable;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** All UI and request state is confined to the main looper. */
final class WatchControl extends LinearLayout implements MessageClient.OnMessageReceivedListener {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final NodeClient nodes;
    private final MessageClient messages;
    private final TextView status;
    private final Button stop;
    private boolean visible, listening, waitingForStop;
    private String node, nonce;
    private int lifecycle;
    private final Runnable poll = () -> request(false);
    private final Runnable timeout = () -> unavailable(waitingForStop
            ? "종료 확인 불가 · 워치를 확인하세요" : "워치 상태 확인 불가");

    WatchControl(Activity screen) {
        super(screen);
        nodes = Wearable.getNodeClient(screen.getApplicationContext());
        messages = Wearable.getMessageClient(screen.getApplicationContext());
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(10), dp(6), dp(4), dp(6));
        LinearLayout info = new LinearLayout(screen);
        info.setOrientation(VERTICAL);
        status = new TextView(screen);
        status.setTextSize(15);
        status.setTextColor(0xff00695f);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setMinHeight(dp(25));
        status.setOnClickListener(v -> { if (!waitingForStop) request(false); });
        info.addView(status);
        TextView note = new TextView(screen);
        note.setTextSize(12);
        note.setTextColor(0xff496366);
        note.setText("감지를 꺼도 저장된 녹음은 예약 발송됩니다.");
        info.addView(note);
        addView(info, new LayoutParams(0, -2, 1));
        stop = new Button(screen);
        stop.setText("감지 끄기");
        stop.setMinHeight(dp(48));
        stop.setTextSize(14);
        stop.setTextColor(0xff8a3029);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xffffe6df);
        bg.setCornerRadius(dp(24));
        stop.setBackground(bg);
        stop.setStateListAnimator(null);
        stop.setOnClickListener(v -> request(true));
        addView(stop);
        render("워치 확인 중…", false);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private void render(String text, boolean canStop) {
        status.setText(text);
        stop.setEnabled(canStop);
        stop.setAlpha(canStop ? 1f : .45f);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        visibility(getWindowVisibility() == VISIBLE);
    }

    @Override protected void onWindowVisibilityChanged(int state) {
        super.onWindowVisibilityChanged(state);
        visibility(isAttachedToWindow() && state == VISIBLE);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && visible && listening && nonce == null) request(false);
    }

    @Override protected void onDetachedFromWindow() {
        visibility(false);
        super.onDetachedFromWindow();
    }

    private void visibility(boolean show) {
        if (visible == show) return;
        visible = show;
        lifecycle++;
        if (show) {
            render("워치 확인 중…", false);
            register();
        } else {
            ui.removeCallbacksAndMessages(null);
            nonce = node = null;
            waitingForStop = listening = false;
            messages.removeListener(this);
        }
    }

    private void register() {
        int generation = lifecycle;
        messages.addListener(this).addOnCompleteListener(result -> {
            if (!visible || generation != lifecycle) return;
            listening = result.isSuccessful();
            if (listening) request(false);
            else {
                render("워치 연결 확인 필요", false);
                ui.postDelayed(this::register, 8000);
            }
        });
    }

    private void request(boolean stopping) {
        if (!visible || !listening) return;
        String expected = stopping ? node : null;
        if (stopping && (expected == null || !stop.isEnabled())) return;
        if (stopping) {
            waitingForStop = true;
            render("감지 종료 요청 중…", false);
        }
        ui.removeCallbacks(poll);
        ui.removeCallbacks(timeout);
        ui.postDelayed(timeout, 5500);
        String token = UUID.randomUUID().toString();
        nonce = token;
        nodes.getConnectedNodes().addOnCompleteListener(found -> {
            if (!token.equals(nonce)) return;
            if (!found.isSuccessful() || found.getResult().isEmpty()) {
                unavailable(waitingForStop ? "종료 확인 불가 · 연결 끊김" : "워치 상태 확인 불가");
                return;
            }
            if (found.getResult().size() != 1) {
                unavailable("여러 기기 연결됨 · 워치에서 종료하세요");
                return;
            }
            String target = found.getResult().get(0).getId();
            if (expected != null && !expected.equals(target)) {
                unavailable("연결 기기가 변경되었습니다");
                return;
            }
            if (!target.equals(node)) render("워치 확인 중…", false);
            node = target;
            messages.sendMessage(target, stopping ? "/vb/stop" : "/vb/state",
                    token.getBytes(StandardCharsets.UTF_8)).addOnFailureListener(error -> {
                if (token.equals(nonce)) unavailable(waitingForStop
                        ? "종료 확인 불가 · 워치를 확인하세요" : "워치 상태 확인 불가");
            });
        });
    }

    private void unavailable(String message) {
        nonce = node = null;
        waitingForStop = false;
        ui.removeCallbacks(timeout);
        render(message, false);
        ui.postDelayed(poll, 8000);
    }

    @Override public void onMessageReceived(MessageEvent event) {
        if (!visible || nonce == null || !"/vb/status".equals(event.getPath())
                || !event.getSourceNodeId().equals(node) || event.getData().length > 128) return;
        String reply = new String(event.getData(), StandardCharsets.UTF_8);
        if (!reply.startsWith(nonce + "|")) return;
        String state = reply.substring(nonce.length() + 1);
        nonce = null;
        ui.removeCallbacks(timeout);
        boolean requested = waitingForStop;
        waitingForStop = "STOPPING".equals(state);
        switch (state) {
            case "IDLE": render("감지 꺼짐 · 워치에서 시작", false); break;
            case "WAITING": render("말소리 대기 중", true); break;
            case "RECORDING": render("대화 저장 중", true); break;
            case "RECOVERING": render("마이크 복구 중", true); break;
            case "MUTED": render("워치 마이크 사용 제한", true); break;
            case "STOPPING": render("워치 종료 확인 중…", false); break;
            default: unavailable("워치 상태 확인 불가"); return;
        }
        if (requested && stop.isEnabled()) render("감지 켜짐 · 종료 재시도", true);
        ui.postDelayed(poll, waitingForStop ? 1200 : 8000);
    }
}
