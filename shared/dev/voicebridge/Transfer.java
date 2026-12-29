package dev.voicebridge;

import android.content.Context;
import android.net.Uri;
import androidx.work.*;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.android.gms.wearable.*;
import java.util.concurrent.TimeUnit;
import java.util.*;

abstract class Transfer extends Worker {
    final DataClient client;
    static final String AUDIO = "/vb/audio/", ACK = "/vb/ack/";
    Transfer(Context c, WorkerParameters p) {
        super(c, p);
        client = Wearable.getDataClient(c);
    }
    static void schedule(Context c, Class<? extends Worker> type) {
        WorkManager.getInstance(c).enqueueUniqueWork("transfer", ExistingWorkPolicy.APPEND_OR_REPLACE,
                new OneTimeWorkRequest.Builder(type).build());
    }
    static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 45, TimeUnit.SECONDS);
    }
    Map<String, DataItem> items(String prefix) throws Exception {
        DataItemBuffer data = await(client.getDataItems(Uri.parse("wear://*" + prefix), DataClient.FILTER_PREFIX));
        Map<String, DataItem> result = new HashMap<>();
        try {
            for (DataItem item : data) {
                String id = item.getUri().getLastPathSegment();
                if (Recording.valid(id) && (prefix + id).equals(item.getUri().getPath()))
                    result.put(id, item.freeze());
            }
        } finally { data.release(); }
        return result;
    }
    static DataMap map(DataItem item) { return DataMapItem.fromDataItem(item).getDataMap(); }
    abstract boolean sync() throws Exception;
    @Override public Result doWork() {
        try { if (sync()) return Result.success(); }
        catch (Exception failure) { android.util.Log.w("VoiceBridge", "Sync unavailable", failure); }
        return getRunAttemptCount() < 4 ? Result.retry() : Result.success();
    }
}
