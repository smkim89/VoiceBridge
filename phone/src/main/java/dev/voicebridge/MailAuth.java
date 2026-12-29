package dev.voicebridge;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.content.*;
import android.widget.Toast;
import com.google.android.gms.auth.api.identity.*;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

final class MailAuth {
    private static final int PICK = 441, GRANT = 442;
    private static final String SEND = "https://www.googleapis.com/auth/gmail.send";
    private static SharedPreferences pending(Context c) {
        return c.getSharedPreferences("account_picker", Context.MODE_PRIVATE);
    }

    static void connect(Activity a) {
        try {
            a.startActivityForResult(AccountManager.newChooseAccountIntent(null, null,
                    new String[]{"com.google"}, null, null, null, null), PICK);
        } catch (ActivityNotFoundException e) { failed(a); }
    }

    private static AuthorizationRequest request(String email) {
        return AuthorizationRequest.builder().setAccount(new Account(email, "com.google"))
                .setRequestedScopes(Collections.singletonList(new Scope(SEND))).build();
    }

    static void result(Activity a, int code, int status, Intent data) {
        if (code != PICK && code != GRANT) return;
        if (status != Activity.RESULT_OK || data == null) {
            pending(a).edit().clear().apply();
            return;
        }
        AuthorizationClient client = Identity.getAuthorizationClient(a);
        if (code == PICK) {
            String email = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME);
            if (!GmailSender.valid(email)) { failed(a); return; }
            pending(a).edit().putString("email", email).apply();
            client.authorize(request(email)).addOnSuccessListener(a, result -> {
                try {
                    if (result.hasResolution()) {
                        a.startIntentSenderForResult(result.getPendingIntent().getIntentSender(),
                                GRANT, null, 0, 0, 0);
                    } else finish(a, result);
                } catch (Exception error) { failed(a); }
            }).addOnFailureListener(a, error -> failed(a));
        } else {
            try { finish(a, client.getAuthorizationResultFromIntent(data)); }
            catch (Exception error) { failed(a); }
        }
    }

    private static void failed(Activity a) {
        pending(a).edit().clear().apply();
        Toast.makeText(a, "Google 계정 연결 실패 · 앱의 OAuth 등록과 Gmail 발송 동의를 확인하세요.", Toast.LENGTH_LONG).show();
    }

    private static void finish(Activity a, AuthorizationResult result) {
        String email = pending(a).getString("email", "");
        if (email.isEmpty() || result.getAccessToken() == null || !result.getGrantedScopes().contains(SEND)) {
            failed(a);
            return;
        }
        new MailStore(a).link(email);
        pending(a).edit().clear().apply();
        a.recreate();
    }

    static String token(Context c, String email) throws Exception {
        AuthorizationResult result = Tasks.await(Identity.getAuthorizationClient(c)
                .authorize(request(email)), 45, TimeUnit.SECONDS);
        if (result.hasResolution() || result.getAccessToken() == null
                || !result.getGrantedScopes().contains(SEND)) throw new SecurityException();
        return result.getAccessToken();
    }
}
