package dev.voicebridge;

import com.google.android.gms.wearable.DataEvent;
import com.google.android.gms.wearable.DataEventBuffer;
import com.google.android.gms.wearable.WearableListenerService;

public final class SyncListener extends WearableListenerService {
    @Override public void onMessageReceived(com.google.android.gms.wearable.MessageEvent event) {
        boolean stop = "/vb/stop".equals(event.getPath());
        if (!stop && !"/vb/state".equals(event.getPath())) return;
        String nonce = new String(event.getData(), java.nio.charset.StandardCharsets.UTF_8);
        if (!nonce.matches("[a-zA-Z0-9_-]{1,80}")) return;
        String node = event.getSourceNodeId();
        new android.os.Handler(getMainLooper()).post(() -> {
            if (stop) RecorderService.requestStop(getApplicationContext());
            String answer = nonce + "|" + RecorderService.state;
            com.google.android.gms.wearable.Wearable.getMessageClient(getApplicationContext())
                    .sendMessage(node, "/vb/status", answer.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
    }

    @Override public void onDataChanged(DataEventBuffer events) {
        for (DataEvent event : events) {
            if (event.getType() == DataEvent.TYPE_CHANGED) {
                Outbox.enqueue(this);
                return;
            }
        }
    }
}
