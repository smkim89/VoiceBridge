package dev.voicebridge;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;

public final class ResumeReminder extends BroadcastReceiver {
    static final String CHANNEL = "voice-status";
    static boolean wanted(Context c) {
        return c.getSharedPreferences("capture", 0).getBoolean("enabled", false);
    }
    static void enable(Context c, boolean value) {
        c.getSharedPreferences("capture", 0).edit().putBoolean("enabled", value).apply();
        c.getSystemService(NotificationManager.class).cancel(2);
    }
    static Notification.Builder base(Context c) {
        c.getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "자동 감지 상태", NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));
    }
    static void show(Context c, String reason) {
        if (!wanted(c)) return;
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        c.getSystemService(NotificationManager.class).notify(2, base(c)
                .setContentTitle("VoiceBridge · 자동 감지 중단")
                .setContentText(reason + " · 워치에서 다시 켜세요").setAutoCancel(true).build());
    }
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        if (!RecorderService.active) show(context, "워치 재시작 또는 업데이트");
    }
}
