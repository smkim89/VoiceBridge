package dev.voicebridge;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WatchSetupActivity extends Activity {
    private static final int INK = 0xff102f32, TEAL = 0xff00695f, MUTED = 0xff496366;
    private static final int MINT = 0xffddf3ec, WHITE = 0xffffffff, ERROR = 0xff9d3020;
    private LinearLayout page;
    private EditText pairingAddress, code, deviceAddress;
    private Button pair, install;
    private TextView pairStatus, installStatus;
    private Session session;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xfff2f7f6);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            view.setPadding(dp(16) + bars.left, bars.top, dp(16) + bars.right, bars.bottom);
            return insets;
        });
        page = column();
        page.setPadding(0, dp(12), 0, dp(28));
        scroll.addView(page);
        setContentView(scroll);
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        scroll.post(() -> {
            WindowInsetsController controller = scroll.getWindowInsetsController();
            if (controller != null) controller.setSystemBarsAppearance(light, light);
        });
        session = (Session) getLastNonConfigurationInstance();
        if (session == null) session = new Session(getApplicationContext());
        build();
        if (state != null) {
            pairingAddress.setText(state.getString("pair", ""));
            deviceAddress.setText(state.getString("device", ""));
        }
        session.screen = this;
        render();
    }

    private void build() {
        button(page, "‹  녹음 목록", false, v -> finish());
        text(page, "워치 앱 설치", 27, INK);
        text(page, "폰과 워치를 같은 개인 Wi-Fi에 연결하세요. 공용 네트워크는 피하세요. 이 버전에서 이미 페어링했다면 2단계로 이동하세요.", 15, MUTED);
        LinearLayout first = card();
        text(first, "01   워치 페어링", 19, TEAL);
        text(first, "v0.3.1에서 처음 연결할 때는 새로 페어링하세요. 코드와 함께 표시된 포트를 사용하세요.", 14, MUTED);
        text(first, "워치 설정 → 워치 정보 → 소프트웨어 정보에서 소프트웨어 버전을 개발자 모드가 켜질 때까지 여러 번 누르세요.", 14, INK);
        text(first, "개발자 옵션에서 ADB 디버깅과 무선 디버깅을 켜세요. 무선 디버깅 → 새 기기 페어링을 누르고 화면을 열어 두세요.", 14, INK);
        pairingAddress = field(first, "페어링 IP 주소와 포트", "예시  192.168.0.15:37841", false);
        code = field(first, "Wi-Fi 페어링 코드", "숫자 6자리", true);
        pair = button(first, "이 워치와 페어링", true, v -> startPair());
        pairStatus = status(first);
        LinearLayout second = card();
        text(second, "02   설치 및 업데이트", 19, TEAL);
        text(second, "워치의 무선 디버깅 기본 화면에서 IP 주소와 포트를 확인하세요. 페어링 화면과 포트 번호가 다릅니다.", 14, INK);
        deviceAddress = field(second, "연결 IP 주소와 포트", "예시  192.168.0.15:41937", false);
        install = button(second, "VoiceBridge 설치 또는 업데이트", true, v -> confirmInstall());
        installStatus = status(second);
        text(page, "설치가 끝나면 워치의 무선 디버깅과 ADB 디버깅을 끄세요. 녹음과 동기화에는 필요하지 않습니다.", 14, MUTED);
    }

    private void startPair() {
        String address = pairingAddress.getText().toString().trim();
        String digits = code.getText().toString();
        if (address.isEmpty()) { pairingAddress.setError("워치의 페어링 주소를 입력하세요."); return; }
        if (!digits.matches("[0-9]{6}")) { code.setError("6자리 코드를 입력하세요."); return; }
        code.setText("");
        hideKeyboard();
        session.start(address, digits);
    }

    private void confirmInstall() {
        String address = deviceAddress.getText().toString().trim();
        if (address.isEmpty() || address.equals(pairingAddress.getText().toString().trim())) {
            deviceAddress.setError("무선 디버깅 기본 화면의 연결 주소를 입력하세요.");
            return;
        }
        hideKeyboard();
        new AlertDialog.Builder(this).setTitle("워치 앱을 설치할까요?")
                .setMessage("연결 주소\n" + address + "\n\n내 워치 주소인지 확인하세요. 이 폰 앱에 포함된 VoiceBridge만 설치합니다. 업데이트 전에는 녹음을 종료하세요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("설치 진행", (d, i) -> session.start(address, null)).show();
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(page.getWindowToken(), 0);
    }

    private void render() {
        boolean busy = session.busy;
        for (View view : new View[]{pairingAddress, deviceAddress, code, pair, install}) {
            view.setEnabled(!busy);
            view.setAlpha(busy ? 0.6f : 1f);
        }
        page.setKeepScreenOn(busy);
        pairStatus.setText(session.pairMessage);
        installStatus.setText(session.installMessage);
        pairStatus.setTextColor(session.pairError ? ERROR : TEAL);
        installStatus.setTextColor(session.installError ? ERROR : TEAL);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pair", pairingAddress.getText().toString());
        state.putString("device", deviceAddress.getText().toString());
    }

    @Override public Object onRetainNonConfigurationInstance() { return session; }

    @Override protected void onDestroy() {
        session.screen = null;
        if (!isChangingConfigurations()) session.stop();
        super.onDestroy();
    }

    // One worker per setup screen. Only the main looper touches the attached activity.
    private static final class Session {
        final Context app;
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final Handler main = new Handler(Looper.getMainLooper());
        WatchSetupActivity screen;
        volatile WatchInstaller active;
        volatile boolean stopped;
        boolean busy, pairError, installError;
        String pairMessage = "", installMessage = "";

        Session(Context app) { this.app = app; }

        void start(String address, String digits) {
            if (busy || stopped) return;
            boolean pairing = digits != null;
            update(pairing, pairing ? "워치와 페어링 중…" : "워치에 연결 중…", true, false);
            worker.execute(() -> {
                try (WatchInstaller task = new WatchInstaller(app)) {
                    active = task;
                    if (stopped) return;
                    if (pairing) task.pair(address, digits);
                    else task.install(address, message -> main.post(() -> update(false, message, true, false)));
                    main.post(() -> update(pairing, pairing ? "페어링 완료 · 2단계에서 설치하세요."
                            : "설치 완료 · 워치에서 VoiceBridge를 열어 마이크 권한을 허용하세요.", false, false));
                } catch (Exception failure) {
                    String reason = failure instanceof IOException || failure instanceof IllegalArgumentException
                            ? failure.getMessage() : null;
                    String message = reason == null || reason.trim().isEmpty()
                            ? "연결에 실패했어요. Wi-Fi와 워치의 주소, 포트 번호를 확인하세요." : reason;
                    main.post(() -> update(pairing, message, false, true));
                } finally { active = null; }
            });
        }

        void update(boolean pairing, String message, boolean running, boolean error) {
            if (stopped) return;
            busy = running;
            if (pairing) { pairMessage = message; pairError = error; }
            else { installMessage = message; installError = error; }
            if (screen != null) screen.render();
        }

        void stop() {
            stopped = true;
            worker.shutdownNow();
            WatchInstaller task = active;
            if (task != null) task.close();
        }
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private GradientDrawable shape(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(16));
        return bg;
    }

    private LinearLayout card() {
        LinearLayout box = column();
        box.setBackground(shape(WHITE));
        box.setPadding(dp(16), dp(8), dp(16), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(14);
        page.addView(box, p);
        return box;
    }

    private TextView text(LinearLayout parent, String label, int size, int color) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(0, dp(8), 0, dp(3));
        if (size > 16) view.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(view, -1, -2);
        return view;
    }

    private TextView status(LinearLayout parent) {
        TextView view = text(parent, "", 14, TEAL);
        view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        return view;
    }

    private EditText field(LinearLayout parent, String title, String hint, boolean secret) {
        TextView label = text(parent, title, 13, MUTED);
        EditText input = new EditText(this);
        input.setId(View.generateViewId());
        label.setLabelFor(input.getId());
        input.setTextColor(INK);
        input.setHintTextColor(0xff607577);
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(TEAL));
        input.setSingleLine();
        input.setHint(hint);
        input.setMinHeight(dp(48));
        input.setInputType(secret ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(secret ? 6 : 64)});
        parent.addView(input, -1, -2);
        return input;
    }

    private Button button(LinearLayout box, String label, boolean primary, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextColor(primary ? WHITE : TEAL);
        view.setBackground(shape(primary ? TEAL : MINT));
        view.setPadding(dp(8), dp(8), dp(8), dp(8));
        view.setAllCaps(false);
        view.setMinHeight(dp(48));
        view.setOnClickListener(action);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(10);
        box.addView(view, p);
        return view;
    }
}
