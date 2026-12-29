package dev.voicebridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.LinkedHashMap;
import java.util.Map;

public final class MailActivity extends Activity {
    private static final int INK = 0xff102f32, TEAL = 0xff00695f, MUTED = 0xff496366;
    private static final int MINT = 0xffddf3ec, WHITE = 0xffffffff;
    private static final int[] MINUTES = {0, 15, 30, 60, 180, 1440};
    private static final String[] PERIODS = {"수동 전송", "15분마다", "30분마다", "1시간마다", "3시간마다", "24시간마다"};
    private final Map<String, TextView> statuses = new LinkedHashMap<>();
    private LinearLayout content;
    private MailStore store;
    private String clip;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            statuses.forEach((id, label) -> label.setText(store.status(id)));
            content.postDelayed(this, 3000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new MailStore(this);
        clip = getIntent().getStringExtra("clip");
        getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xfff2f7f6);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            view.setPadding(dp(16) + bars.left, bars.top, dp(16) + bars.right, bars.bottom);
            return insets;
        });
        content = column();
        content.setPadding(0, dp(12), 0, dp(28));
        scroll.addView(content);
        setContentView(scroll);
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        getWindow().getInsetsController().setSystemBarsAppearance(light, light);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        refresh.run();
    }

    @Override protected void onPause() {
        content.removeCallbacks(refresh);
        super.onPause();
    }

    private String selection() {
        return clip == null ? "최근 1시간 녹음" : "선택한 녹음 1개";
    }

    private void render() {
        content.removeAllViews();
        statuses.clear();
        action(content, "‹  녹음 목록", false, v -> finish());
        text(content, "에이전트 메일", 27, INK);
        text(content, "Gmail 발신 계정을 설정하고 에이전트별 전송 주기를 고르면 새 녹음을 원본 M4A로 자동 발송합니다. 기본값은 수동입니다.", 14, MUTED);
        text(content, selection() + "을 한 번만 보내려면 직접 발송하거나 Gmail 앱에서 확인 후 보내세요.", 14, MUTED);
        LinearLayout sender = card();
        text(sender, "자동 발송 계정", 17, INK);
        text(sender, store.configured() ? store.from() : "Google 계정을 연결하고 Gmail 전송 권한을 허용하세요.", 14, MUTED);
        LinearLayout controls = row(sender);
        action(controls, store.configured() ? "계정 변경" : "Google 계정 연결", true, v -> MailAuth.connect(this));
        if (store.configured()) action(controls, "연결 해제", false, v ->
                confirm("Gmail 연결 해제", "이 기기에서 발신 계정 연결을 해제합니다.", "해제", () -> {
                    store.clearSender();
                    render();
                }));
        text(content, "받는 에이전트", 19, INK);
        text(content, "Dots, Grok Bot, Pickle 등에서 발급받은 이메일 주소를 등록하세요. 수신 서비스에서 허용한 발신 계정을 사용하세요.", 14, MUTED);
        action(content, "＋  에이전트 추가", true, v -> addAgent());
        for (MailStore.Agent agent : store.agents()) agentCard(agent);
    }

    private void agentCard(MailStore.Agent agent) {
        LinearLayout box = card();
        text(box, agent.name, 19, INK);
        text(box, agent.email, 15, MUTED);
        statuses.put(agent.id, text(box, store.status(agent.id), 13, TEAL));
        action(box, "자동 전송  ·  " + PERIODS[index(agent.minutes)], true, v -> interval(agent));
        LinearLayout actions = row(box);
        action(actions, "Gmail 앱", false, v -> {
            try { store.compose(this, agent.id, clip); }
            catch (Exception problem) { toast("파일과 Gmail 앱 설치 상태를 확인하세요."); }
        });
        action(actions, "직접 발송", false, v -> {
            if (!store.configured()) { MailAuth.connect(this); return; }
            confirm("원본 녹음 보내기", "보내는 주소\n" + store.from() + "\n\n받는 주소\n" + agent.email
                    + "\n\n" + selection() + "을 첨부합니다." + (clip == null ? "" : "\n" + clip), "보내기",
                    () -> store.send(agent.id, clip));
        });
        action(box, "삭제", false, v -> confirm("에이전트 삭제", agent.email + " 주소를 목록에서 삭제합니다.", "삭제", () -> {
            store.remove(agent.id);
            render();
        }));
    }

    private int index(int minutes) {
        for (int i = 0; i < MINUTES.length; i++) if (minutes == MINUTES[i]) return i;
        return 0;
    }

    private void interval(MailStore.Agent agent) {
        new AlertDialog.Builder(this).setTitle("자동 전송 주기")
                .setSingleChoiceItems(PERIODS, index(agent.minutes), (dialog, i) -> {
                    dialog.dismiss();
                    if (i == 0) {
                        store.interval(agent.id, 0);
                        render();
                    } else if (!store.configured()) MailAuth.connect(this);
                    else confirm("자동 전송 켜기", store.from() + " → " + agent.email + "\n\n" + PERIODS[i]
                            + " 새 녹음 전체를 원본으로 보냅니다. 다른 사람의 목소리도 포함될 수 있어요. 배터리와 연결 상태에 따라 전송이 늦어질 수 있습니다.",
                            "자동 전송 켜기", () -> {
                                store.interval(agent.id, MINUTES[i]);
                                render();
                            });
                }).setNegativeButton("취소", null).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        MailAuth.result(this, requestCode, resultCode, data);
    }

    private void addAgent() {
        LinearLayout fields = column();
        fields.setPadding(dp(20), dp(8), dp(20), dp(4));
        EditText first = field(fields, "에이전트 이름", InputType.TYPE_CLASS_TEXT);
        EditText second = field(fields, "받는 이메일 주소",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("에이전트 추가")
                .setView(fields).setPositiveButton("저장", null).setNegativeButton("취소", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String a = first.getText().toString().trim(), b = second.getText().toString().trim();
            if (a.isEmpty() || b.isEmpty()) { toast("두 항목을 모두 입력하세요."); return; }
            try {
                store.add(a, b);
                dialog.dismiss();
                render();
            } catch (Exception invalid) {
                toast("이름과 이메일 주소, 중복 등록 여부를 확인하세요.");
            }
        });
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setSingleLine();
        edit.setInputType(type);
        parent.addView(edit, -1, -2);
        return edit;
    }

    private interface Action { void run() throws Exception; }

    private void confirm(String title, String body, String button, Action task) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(body)
                .setPositiveButton(button, (d, i) -> {
                    try { task.run(); }
                    catch (Exception failure) { toast("처리할 수 없습니다. 설정과 녹음을 확인하세요."); }
                }).setNegativeButton("취소", null).show();
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        parent.addView(row, -1, -2);
        return row;
    }

    private GradientDrawable background(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(16));
        return shape;
    }

    private LinearLayout card() {
        LinearLayout box = column();
        box.setBackground(background(WHITE));
        box.setPadding(dp(15), dp(8), dp(15), dp(12));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(12);
        content.addView(box, layout);
        return box;
    }

    private TextView text(LinearLayout parent, String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setPadding(0, dp(8), 0, dp(3));
        if (size > 16) label.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(label);
        return label;
    }

    private void action(LinearLayout parent, String title, boolean primary, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setPadding(dp(5), dp(6), dp(5), dp(6));
        button.setTextColor(primary ? WHITE : TEAL);
        button.setBackground(background(primary ? TEAL : MINT));
        button.setOnClickListener(click);
        boolean horizontal = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = horizontal ? new LinearLayout.LayoutParams(0, -2, 1)
                : new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(8);
        if (horizontal && parent.getChildCount() > 0) p.leftMargin = dp(8);
        parent.addView(button, p);
    }
}
