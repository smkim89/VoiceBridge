package dev.voicebridge;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class GmailSenderTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void multipartPreservesAllBytesAndOrder() throws Exception {
        File a = folder.newFile("private-id.m4a"), b = folder.newFile("second.m4a");
        byte[] sample = new byte[40001];
        new Random(12).nextBytes(sample);
        Files.write(a.toPath(), sample);
        Files.write(b.toPath(), new byte[]{1, 2, 3});
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        GmailSender.writeMessage(out, "person@gmail.com", "my+agent@dotmail.com", Arrays.asList(a, b));
        String message = out.toString("US-ASCII");
        assertTrue(message.contains("\r\nTo: my+agent@dotmail.com\r\n"));
        assertFalse(message.contains("private-id"));
        assertFalse(message.contains("\r\n.\r\n"));
        assertTrue(message.contains("filename=\"001-"));
        assertTrue(message.contains("filename=\"002-"));
        String[] parts = message.split("Content-Transfer-Encoding: base64\r\n\r\n");
        assertEquals(3, parts.length);
        assertArrayEquals(sample, Base64.getMimeDecoder().decode(parts[1].split("\r\n--")[0]));
        assertTrue(parts[2].startsWith("AQID\r\n--"));
    }

    @Test public void rejectsExtraRecipients() {
        assertFalse(GmailSender.valid("a@a.com\r\nBcc: b@b.com"));
        assertFalse(GmailSender.valid("a@a.com,b@b.com"));
        assertFalse(GmailSender.valid("<a@a.com>"));
        assertTrue(GmailSender.valid("a-b.c+tag@account.example.com"));
    }

    @Test public void finalResponseDistinguishesLostAcknowledgement() throws Exception {
        GmailSender.checkStatus(200);
        for (int code : new int[]{401, 403}) {
            assertThrows(GmailSender.AuthRequired.class, () -> GmailSender.checkStatus(code));
        }
        for (int code : new int[]{-1, 302, 408, 503}) {
            assertThrows(GmailSender.Uncertain.class, () -> GmailSender.checkStatus(code));
        }
        IOException rejection = assertThrows(IOException.class, () -> GmailSender.checkStatus(413));
        assertEquals("Gmail HTTP 413", rejection.getMessage());
    }
}
