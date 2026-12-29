package dev.voicebridge;

import android.content.Context;
import androidx.work.WorkerParameters;
import com.google.android.gms.wearable.*;
import java.io.*;
import java.nio.file.Files;
import java.util.Map;

public final class Outbox extends Transfer {
    public Outbox(Context context, WorkerParameters p) { super(context, p); }
    static void enqueue(Context context) { schedule(context, Outbox.class); }

    @Override boolean sync() throws Exception {
        File dir = new File(getApplicationContext().getFilesDir(), "outbox");
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        Map<String, DataItem> audio = items(AUDIO);
        Map<String, DataItem> acks = items(ACK);
        boolean ok = true;
        for (String id : acks.keySet()) {
            if (isStopped()) return false;
            File file = new File(dir, id + ".m4a");
            if (file.exists()) {
                if (!Recording.matches(file, map(acks.get(id)).getByteArray("hash"))) continue;
                if (!file.delete()) { ok = false; continue; }
            }
            if (audio.containsKey(id)) await(client.deleteDataItems(audio.get(id).getUri()));
            await(client.deleteDataItems(acks.get(id).getUri()));
        }
        File[] files = dir.listFiles((d, name) -> name.endsWith(".m4a"));
        if (files == null) return false;
        for (File file : files) {
            if (isStopped()) return false;
            String id = file.getName().replace(".m4a", "");
            if (!Recording.valid(id) || audio.containsKey(id) || file.length() > Recording.LIMIT) continue;
            PutDataMapRequest request = PutDataMapRequest.create(AUDIO + id);
            request.getDataMap().putLong("time", file.lastModified());
            request.getDataMap().putByteArray("hash", Recording.hash(file));
            request.getDataMap().putAsset("clip", Asset.createFromBytes(Files.readAllBytes(file.toPath())));
            await(client.putDataItem(request.asPutDataRequest().setUrgent()));
        }
        return ok;
    }
}
