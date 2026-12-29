package dev.voicebridge;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import androidx.work.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class MailStore {
    final Context app;
    final SharedPreferences prefs;
    final File inbox;

    MailStore(Context c) {
        app = c.getApplicationContext();
        prefs = app.getSharedPreferences("agents", Context.MODE_PRIVATE);
        inbox = new File(app.getFilesDir(), "inbox");
    }

    final class Agent {
        final String id, name, email;
        final int minutes;
        Agent(String key) {
            id = key;
            name = prefs.getString(id + ".name", "");
            email = prefs.getString(id + ".email", "");
            minutes = prefs.getInt(id + ".interval", 0);
        }
    }

    String from() { return prefs.getString("from", ""); }
    boolean configured() { return !from().isEmpty(); }
    void link(String email) {
        if (!email.equals(from())) clearSender();
        prefs.edit().putString("from", email).apply();
    }
    void clearSender() {
        prefs.edit().remove("from").apply();
        for (Agent a : agents()) interval(a.id, 0);
    }

    List<Agent> agents() {
        List<Agent> list = new ArrayList<>();
        for (String key : prefs.getAll().keySet())
            if (key.endsWith(".email")) list.add(new Agent(key.substring(0, key.length() - 6)));
        list.sort(Comparator.comparing(a -> a.name));
        return list;
    }

    void add(String name, String email) {
        name = name.trim();
        email = email.trim();
        if (name.isEmpty() || !GmailSender.valid(email)) throw new IllegalArgumentException();
        for (Agent a : agents()) if (email.equalsIgnoreCase(a.email)) throw new IllegalArgumentException();
        String id = UUID.randomUUID().toString();
        prefs.edit().putString(id + ".name", name).putString(id + ".email", email).apply();
    }

    void remove(String id) {
        interval(id, 0);
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : prefs.getAll().keySet()) if (key.startsWith(id + ".")) edit.remove(key);
        edit.apply();
        history(id).edit().clear().apply();
    }

    SharedPreferences history(String id) {
        return app.getSharedPreferences("sent_" + id, Context.MODE_PRIVATE);
    }
    String status(String id) { return prefs.getString(id + ".status", "아직 발송 이력이 없습니다"); }
    void status(String id, String message) {
        prefs.edit().putString(id + ".status", android.text.format.DateFormat.format("MM/dd HH:mm", System.currentTimeMillis()) + "  " + message).apply();
    }

    private Data.Builder job(String id) {
        return new Data.Builder().putString("id", id).putString("from", from())
                .putLong("generation", prefs.getLong(id + ".generation", 0));
    }
    private Constraints network() {
        return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    }

    void interval(String id, int minutes) {
        WorkManager manager = WorkManager.getInstance(app);
        if (!configured()) minutes = 0;
        long now = System.currentTimeMillis();
        prefs.edit().putLong(id + ".generation", now).putLong(id + ".since", now)
                .putInt(id + ".interval", minutes).apply();
        manager.cancelAllWorkByTag(id);
        if (minutes == 0) { status(id, "자동 발송 꺼짐"); return; }
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(MailWorker.class, minutes, TimeUnit.MINUTES)
                .setInitialDelay(minutes, TimeUnit.MINUTES).setConstraints(network()).addTag(id)
                .setInputData(job(id).putBoolean("auto", true).build()).build();
        manager.enqueueUniquePeriodicWork("agent-" + id, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE, request);
        status(id, "새 녹음부터 자동 발송 대기");
    }

    void send(String id, String clip) {
        status(id, "발송 대기 중");
        WorkManager.getInstance(app).enqueue(new OneTimeWorkRequest.Builder(MailWorker.class)
                .setInputData(job(id).putString("clip", clip).putLong("until", System.currentTimeMillis()).build())
                .addTag(id).setConstraints(network()).build());
    }

    void compose(Activity a, String id, String clip) {
        long end = System.currentTimeMillis();
        List<List<File>> parts = MailBatch.plan(inbox, clip, end - 3600000, end, n -> false);
        if (parts.size() != 1) {
            Toast.makeText(a, parts.isEmpty() ? "해당 녹음이 없습니다." : "첨부 용량 초과 · 직접 발송을 이용하세요.", Toast.LENGTH_LONG).show();
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : parts.get(0)) uris.add(FileProvider.getUriForFile(a, "dev.voicebridge.files", f));
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE).setPackage("com.google.android.gm")
                .setType("audio/mp4").putExtra(Intent.EXTRA_EMAIL, new String[]{new Agent(id).email})
                .putExtra(Intent.EXTRA_SUBJECT, "[VoiceBridge] 워치 녹음")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(intent);
    }
}
