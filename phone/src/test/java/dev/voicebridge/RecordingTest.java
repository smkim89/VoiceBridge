package dev.voicebridge;

import java.io.*;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class RecordingTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private File dest;
    private final byte[] bytes = {3, 1, 4};
    private byte[] hash;

    @Before public void setup() throws IOException {
        dest = new File(folder.getRoot(), "clip.m4a");
        File source = folder.newFile("source");
        Files.write(source.toPath(), bytes);
        hash = Recording.hash(source);
    }

    @Test public void validIdsOnly() {
        assertTrue(Recording.valid(UUID.randomUUID().toString()));
        assertFalse(Recording.valid("../clip"));
        assertFalse(Recording.valid(null));
        assertFalse(Recording.valid("1-2-3-4-5"));
    }

    @Test public void repeatedDeliveryPublishesOneFile() throws IOException {
        for (int i = 0; i < 2; i++) Recording.save(dest, new ByteArrayInputStream(bytes), hash, 123000);
        assertTrue(Recording.matches(dest, hash));
        assertEquals(123000, dest.lastModified());
        assertEquals(2, folder.getRoot().list().length);
        assertFalse(Recording.matches(dest, new byte[32]));
    }

    @Test public void corruptDeliveryPreservesOriginal() throws IOException {
        Files.write(dest.toPath(), bytes);
        reject(new byte[]{1});
        assertArrayEquals(bytes, Files.readAllBytes(dest.toPath()));
    }

    @Test public void oversizedFileRejected() { reject(new byte[Recording.LIMIT + 1]); }
    @Test public void emptyFileRejected() { reject(new byte[0]); }

    private void reject(byte[] input) {
        assertThrows(IOException.class, () -> Recording.save(dest, new ByteArrayInputStream(input), hash, 0));
        assertFalse(new File(dest.getPath() + ".part").exists());
    }
}
