package dev.voicebridge;

import android.content.Context;
import androidx.work.WorkerParameters;
import com.google.android.gms.wearable.*;
import java.io.*;
import java.nio.file.Files;
import java.util.Map;

public final class Inbox extends Transfer {
    public Inbox(Context context, WorkerParameters p) { super(context, p); }
    static void enqueue(Context context) { schedule(context, Inbox.class); }

    @Override boolean sync() throws Exception {
        File dir = new File(getApplicationContext().getFilesDir(), "inbox");
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        Map<String, DataItem> audio = items(AUDIO);
        Map<String, DataItem> acks = items(ACK);
        boolean ok = true;
        for (String id : audio.keySet()) {
            if (isStopped()) return false;
            try {
                DataMap data = map(audio.get(id));
                File dest = new File(dir, id + ".m4a");
                byte[] hash = data.getByteArray("hash");
                if (!Recording.matches(dest, hash)) {
                    DataClient.GetFdForAssetResponse response = await(client.getFdForAsset(data.getAsset("clip")));
                    try (InputStream in = response.getInputStream()) {
                        Recording.save(dest, in, hash, data.getLong("time"));
                    } finally { response.release(); }
                }
                if (acks.containsKey(id) && java.util.Arrays.equals(hash, map(acks.get(id)).getByteArray("hash"))) continue;
                PutDataMapRequest ack = PutDataMapRequest.create(ACK + id);
                ack.getDataMap().putByteArray("hash", hash);
                await(client.putDataItem(ack.asPutDataRequest().setUrgent()));
            } catch (Exception failure) {
                android.util.Log.w("VoiceBridge", "Pending recording", failure);
                ok = false;
            }
        }
        return ok;
    }
}
