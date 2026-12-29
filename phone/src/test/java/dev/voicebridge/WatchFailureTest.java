package dev.voicebridge;

import java.io.*;
import java.net.*;
import java.security.InvalidKeyException;
import javax.net.ssl.SSLHandshakeException;
import org.junit.Test;
import static org.junit.Assert.*;

public class WatchFailureTest {
    @Test public void distinguishesRefusalAndTimeout() {
        assertTrue(WatchFailure.explain(new ConnectException(), true, false).startsWith("P05"));
        assertTrue(WatchFailure.explain(new SocketTimeoutException(), true, false).startsWith("P04"));
    }
    @Test public void unwrapsKeyFailureInsideTls() {
        SSLHandshakeException error = new SSLHandshakeException("secret");
        assertTrue(WatchFailure.explain(error, true, false).startsWith("P06"));
        error.initCause(new InvalidKeyException());
        assertTrue(WatchFailure.explain(error, true, false).startsWith("P03"));
    }
    @Test public void distinguishesCodeExchangeFromInstallation() {
        IOException error = new IOException("Could not exchange peer info.");
        assertTrue(WatchFailure.explain(error, true, false).startsWith("P07"));
        assertFalse(WatchFailure.explain(error, false, false).startsWith("P07"));
    }
    @Test public void hidesRawMessages() {
        IOException error = new IOException("private 123456");
        String hint = WatchFailure.explain(error, true, true);
        assertTrue(hint.startsWith("P10"));
        assertFalse(hint.contains("123456"));
        assertFalse(hint.contains("private"));
    }
}
