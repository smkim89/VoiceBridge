package dev.voicebridge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class WatchTransferTest {
    @Test public void acceptsPrivateIpv4AndPortBoundaries() {
        for (String host : Arrays.asList("10.0.7.8", "172.16.0.1", "172.31.255.1", "192.168.0.15")) {
            for (int port : new int[]{1024, 37841, 65535}) {
                WatchTransfer value = new WatchTransfer(host + ":" + port);
                assertEquals(host, value.host);
                assertEquals(port, value.port);
            }
        }
    }

    @Test public void rejectsNonPrivateAndMalformedEndpoints() {
        for (String endpoint : Arrays.asList("", "watch:4096", "127.0.0.1:4096", "8.8.8.8:4096",
                "172.15.0.1:4096", "172.32.0.1:4096", "192.169.0.1:4096", "10.0.0.256:4096",
                "10.0.01.2:4096", "10..0.2:4096", "10.0.0.2", "10.0.0.2:", "10.0.0.2:1023",
                "10.0.0.2:65536", "10.0.0.2:1234:5678", "10.0.0.2:4000\n")) {
            assertThrows(endpoint, IllegalArgumentException.class, () -> new WatchTransfer(endpoint));
        }
    }

    @Test public void fragmentedReplyEndsAtFirstLine() throws IOException {
        InputStream input = new ByteArrayInputStream("Success\r\nignored\n".getBytes(StandardCharsets.UTF_8)) {
            @Override public int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(2, length));
            }
        };
        assertEquals("Success", WatchTransfer.response(input));
    }

    @Test public void rejectsTruncatedAndOversizedReply() {
        for (byte[] reply : Arrays.asList(new byte[0], "Success".getBytes(StandardCharsets.UTF_8), new byte[4097])) {
            assertThrows(IOException.class, () -> WatchTransfer.response(new ByteArrayInputStream(reply)));
        }
    }

    @Test public void copiesOnlyDeclaredBytesAndReportsCompletion() throws IOException {
        byte[] data = new byte[70002];
        new Random(37).nextBytes(data);
        ByteArrayInputStream input = new ByteArrayInputStream(data);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        List<String> progress = new ArrayList<>();
        WatchTransfer.copy(input, 70001, output, progress::add);
        assertArrayEquals(Arrays.copyOf(data, 70001), output.toByteArray());
        assertEquals(1, input.available());
        assertTrue(progress.get(progress.size() - 1).endsWith("100%"));
    }

    @Test public void rejectsShortAndEmptyApk() {
        for (int size : new int[]{0, 8}) {
            assertThrows(IOException.class, () -> WatchTransfer.copy(new ByteArrayInputStream(new byte[7]),
                    size, new ByteArrayOutputStream(), status -> assertFalse(status.endsWith("100%"))));
        }
    }

    @Test public void onlyExactSuccessConfirmsInstallation() throws IOException {
        WatchTransfer.checkInstall("Success");
        for (String line : Arrays.asList("", "Success pending", "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]",
                "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]", "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]")) {
            assertThrows(IOException.class, () -> WatchTransfer.checkInstall(line));
        }
    }
}
