package dev.voicebridge;

import android.content.*;
import androidx.work.*;
import java.io.*;
import java.util.*;

public final class MailWorker extends Worker {
    private static final Object SERIAL = new Object();
    private final MailStore store;
    private final Data job;
    private final String id;
    private final boolean auto;

    public MailWorker(Context context, WorkerParameters params) {
        super(context, params);
        store = new MailStore(context);
        job = getInputData();
        id = job.getString("id");
        auto = job.getBoolean("auto", false);
    }

    private boolean current() {
        return !isStopped() && store.configured() && store.from().equals(job.getString("from"))
                && store.prefs.contains(id + ".email")
                && store.prefs.getLong(id + ".generation", 0) == job.getLong("generation", -1)
                && (!auto || store.prefs.getInt(id + ".interval", 0) > 0);
    }

    @Override public Result doWork() {
        synchronized (SERIAL) {
            if (!current()) return Result.success();
            try { return deliver(); }
            catch (GmailSender.Uncertain unknown) {
                store.status(id, "결과 불명 · Gmail 보낸편지함 확인 필요. 해당 파일 자동 재발송 보류");
            } catch (GmailSender.AuthRequired | SecurityException denied) {
                store.status(id, "Google 계정 재연결 또는 Gmail 권한 확인 필요");
            } catch (IOException unavailable) {
                store.status(id, auto ? "발송 실패 · 다음 주기에 재시도" : "발송 실패 · 다시 시도하세요");
            } catch (Exception error) {
                store.status(id, "계정 연결과 네트워크를 확인하세요");
            }
            return Result.failure();
        }
    }

    private Result deliver() throws Exception {
        long end = job.getLong("until", System.currentTimeMillis());
        long since = auto ? store.prefs.getLong(id + ".since", end) : end - 3600000;
        SharedPreferences history = store.history(id);
        List<List<File>> parts = MailBatch.plan(store.inbox, job.getString("clip"), since, end,
                key -> auto && history.contains(key));
        if (parts.isEmpty()) {
            if (!auto) store.status(id, "해당 시간에 받은 녹음이 없습니다");
            return Result.success();
        }
        String sender = job.getString("from");
        String token = MailAuth.token(getApplicationContext(), sender);
        int count = 0;
        for (List<File> part : parts) {
            if (!current()) return Result.success();
            String recipient = store.new Agent(id).email;
            if (!GmailSender.valid(recipient)) return Result.failure();
            SharedPreferences.Editor claim = history.edit();
            Set<String> fresh = new HashSet<>();
            for (File f : part) {
                if (history.contains(f.getName())) continue;
                fresh.add(f.getName());
                claim.putString(f.getName(), "pending");
            }
            store.status(id, "발송 중 · 결과 미확인 시 보낸편지함을 확인하세요");
            if (!claim.commit()) throw new IOException();
            try {
                GmailSender.send(sender, token, recipient, part);
            } catch (GmailSender.Uncertain unknown) {
                throw unknown;
            } catch (IOException rejected) {
                SharedPreferences.Editor rollback = history.edit();
                for (String key : fresh) rollback.remove(key);
                rollback.commit();
                throw rejected;
            }
            SharedPreferences.Editor receipt = history.edit();
            for (File f : part) receipt.putString(f.getName(), "sent");
            receipt.commit();
            count += part.size();
        }
        store.status(id, "Gmail 발송 완료 · " + count + "개 녹음 / " + parts.size() + "통");
        return Result.success();
    }
}
