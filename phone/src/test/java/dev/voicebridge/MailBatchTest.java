package dev.voicebridge;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.List;
import java.util.UUID;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class MailBatchTest {
    @Rule public final TemporaryFolder inbox = new TemporaryFolder();

    private File clip(int id, long timestamp, long length) throws IOException {
        File file = inbox.newFile(new UUID(0, id) + ".m4a");
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.setLength(length);
        }
        assertTrue(file.setLastModified(timestamp));
        return file;
    }

    @Test public void timeWindowExcludesStartAndIncludesEnd() throws IOException {
        clip(1, 10000, 1);
        File middle = clip(2, 15000, 1);
        File end = clip(3, 20000, 1);
        clip(4, 21000, 1);
        assertEquals(List.of(List.of(middle, end)),
                MailBatch.plan(inbox.getRoot(), null, 10000, 20000, name -> false));
    }

    @Test public void lateArrivalIsIncludedWhenScanningSinceActivation() throws IOException {
        File sent = clip(1, 20000, 1);
        assertEquals(List.of(List.of(sent)),
                MailBatch.plan(inbox.getRoot(), null, 10000, 30000, name -> false));
        File late = clip(2, 15000, 1);
        File recent = clip(3, 40000, 1);
        assertEquals(List.of(List.of(late, recent)),
                MailBatch.plan(inbox.getRoot(), null, 10000, 50000, sent.getName()::equals));
    }

    @Test public void manualSelectionIgnoresTimeButRespectsSkip() throws IOException {
        File selected = clip(1, 10000, 1);
        clip(2, 25000, 1);
        assertEquals(List.of(List.of(selected)),
                MailBatch.plan(inbox.getRoot(), selected.getName(), 20000, 30000, name -> false));
        assertTrue(MailBatch.plan(inbox.getRoot(), selected.getName(), 0, 30000, name -> true).isEmpty());
    }

    @Test public void ordersByTimestampThenFilenameAndSplitsAfterExactCap() throws IOException {
        File c = clip(3, 20000, 4000000);
        File b = clip(2, 20000, 4000000);
        File a = clip(9, 10000, 4000000);
        File d = clip(4, 21000, MailBatch.CAP - 12000000);
        File e = clip(5, 22000, 1);
        assertEquals(List.of(List.of(a, b, c, d), List.of(e)),
                MailBatch.plan(inbox.getRoot(), null, 0, 30000, name -> false));
    }

    @Test public void rejectsInvalidNamesEmptyOversizedAndIncompleteFiles() throws IOException {
        clip(1, 10000, 0);
        clip(2, 11000, Recording.LIMIT + 1L);
        File invalid = clip(3, 12000, 1);
        assertTrue(invalid.renameTo(new File(inbox.getRoot(), "bad.m4a")));
        File partial = clip(4, 13000, 1);
        assertTrue(partial.renameTo(new File(inbox.getRoot(), partial.getName() + ".part")));
        assertTrue(MailBatch.plan(inbox.getRoot(), null, 0, 30000, name -> false).isEmpty());
    }
}
