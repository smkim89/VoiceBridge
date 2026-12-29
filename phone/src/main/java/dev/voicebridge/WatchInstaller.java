package dev.voicebridge;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import java.io.*;
import java.security.*;
import java.security.cert.Certificate;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.security.auth.x500.X500Principal;

final class WatchInstaller implements AutoCloseable {
    private final Context context;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Link link;
    private volatile boolean prepared;
    private volatile FutureTask<Void> active;

    WatchInstaller(Context context) { this.context = context.getApplicationContext(); }

    private static final class Link extends AbsAdbConnectionManager {
        final KeyStore.PrivateKeyEntry identity;
        Link() throws Exception {
            identity = loadIdentity();
            setApi(30);
            setTimeout(18, TimeUnit.SECONDS);
            setThrowOnUnauthorised(true);
        }
        @Override protected PrivateKey getPrivateKey() { return identity.getPrivateKey(); }
        @Override protected Certificate getCertificate() { return identity.getCertificate(); }
        @Override protected String getDeviceName() { return "VoiceBridge"; }

        private static synchronized KeyStore.PrivateKeyEntry loadIdentity() throws Exception {
            String alias = "voicebridge.watch.v2";
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (!store.containsAlias(alias)) {
                KeyPairGenerator keys = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
                keys.initialize(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                        .setKeySize(2048)
                        .setCertificateSubject(new X500Principal("CN=VoiceBridge"))
                        .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256,
                                KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,
                                KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                        // Conscrypt supplies the encoded TLS 1.3 PSS block to the signing key.
                        // This key remains sign-only. See google/conscrypt issue 1201.
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
                keys.generateKeyPair();
            }
            return (KeyStore.PrivateKeyEntry) store.getEntry(alias, null);
        }
    }

    void pair(String endpoint, String code) throws IOException {
        WatchTransfer address = new WatchTransfer(endpoint);
        if (!code.matches("[0-9]{6}")) throw new IllegalArgumentException("워치의 6자리 코드를 확인하세요.");
        run(45, () -> {
            if (!link.pair(address.host, address.port, code)) throw new IOException();
            return null;
        });
    }

    void install(String endpoint, Consumer<String> progress) throws IOException {
        WatchTransfer address = new WatchTransfer(endpoint);
        run(180, () -> {
            if (!link.connect(address.host, address.port)) throw new IOException();
            progress.accept("워치 기기 확인 중…");
            try (AdbStream check = link.openStream("exec:cmd package has-feature android.hardware.type.watch")) {
                if (!"true".equals(WatchTransfer.response(check.openInputStream())))
                    throw new Notice("워치로 확인되지 않아 설치하지 않았습니다. 연결 주소를 확인하세요.");
            }
            if (closed.get()) throw new InterruptedIOException();
            try (AssetFileDescriptor asset = context.getAssets().openFd(WatchTransfer.ASSET);
                 InputStream input = asset.createInputStream();
                 AdbStream stream = link.openStream("exec:cmd package install -r -S " + asset.getLength())) {
                WatchTransfer.copy(input, asset.getLength(), stream.openOutputStream(), progress);
                progress.accept("워치에서 설치 결과 확인 중…");
                String reply = WatchTransfer.response(stream.openInputStream());
                try { WatchTransfer.checkInstall(reply); }
                catch (IOException failure) { throw new Notice(failure.getMessage()); }
            }
            return null;
        });
    }

    // Only expose locally authored messages, never raw remote or pairing errors.
    private static final class Notice extends IOException {
        Notice(String message) { super(message); }
    }

    private void run(int seconds, Callable<Void> operation) throws IOException {
        FutureTask<Void> task = new FutureTask<>(() -> {
            Link connection = new Link();
            link = connection;
            prepared = true;
            try {
                if (closed.get()) throw new InterruptedIOException();
                return operation.call();
            } finally {
                link = null;
                try { connection.disconnect(); } catch (IOException ignored) { }
            }
        });
        active = task;
        if (closed.get()) throw new InterruptedIOException();
        new Thread(task, "watch-transfer").start();
        try {
            task.get(seconds, TimeUnit.SECONDS);
        } catch (TimeoutException timeout) {
            throw new IOException("시간이 초과되었습니다. 워치의 화면과 Wi-Fi를 켜고 설치 상태를 확인하세요.");
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof Notice) throw (Notice) failure.getCause();
            throw new IOException(WatchFailure.explain(failure.getCause(), seconds == 45, !prepared));
        } catch (InterruptedException | CancellationException cancelled) {
            throw new InterruptedIOException();
        } finally { close(); }
    }

    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        FutureTask<Void> task = active;
        if (task != null) task.cancel(true);
        Link current = link;
        if (current != null) new Thread(() -> {
            try { current.disconnect(); } catch (IOException ignored) { }
        }, "watch-disconnect").start();
    }
}
