package dev.voicebridge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

final class WatchTransfer {
    static final String ASSET = "voicebridge-watch.apk";
    final String host;
    final int port;

    WatchTransfer(String endpoint) {
        String[] parts = endpoint.split(":", -1);
        if (parts.length != 2 || !parts[1].matches("[1-9][0-9]{0,4}")) throw invalid();
        host = parts[0];
        port = Integer.parseInt(parts[1]);
        if (port > 65535 || port < 1024) throw invalid();
        String[] ip = host.split("[.]", -1);
        if (ip.length != 4) throw invalid();
        for (String octet : ip) {
            if (!octet.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(octet) > 255) throw invalid();
        }
        int a = Integer.parseInt(ip[0]), b = Integer.parseInt(ip[1]);
        if (!(a == 10 || (a == 172 && b >= 16 && b <= 31) || (a == 192 && b == 168))) throw invalid();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("워치에 표시된 사설 IPv4 주소와 포트를 입력하세요. 예: 192.168.0.15:37841");
    }

    static String response(InputStream input) throws IOException {
        byte[] buffer = new byte[4096];
        int size = 0;
        while (size < buffer.length) {
            int n = input.read(buffer, size, buffer.length - size);
            if (n < 0) break;
            for (int i = size; i < size + n; i++) {
                if (buffer[i] == 10) return new String(buffer, 0, i, StandardCharsets.UTF_8).trim();
            }
            size += n;
        }
        throw new IOException("워치 응답이 끊겼습니다. 설치 상태와 Wi-Fi를 확인하세요.");
    }

    static void copy(InputStream apk, long total, OutputStream out, Consumer<String> update) throws IOException {
        if (total <= 0) throw new IOException("워치 설치 파일이 비어 있습니다.");
        byte[] block = new byte[32768];
        long sent = 0;
        int last = -1;
        while (sent < total) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int n = apk.read(block, 0, (int) Math.min(block.length, total - sent));
            if (n < 0) throw new EOFException("워치 설치 파일이 손상되었습니다.");
            out.write(block, 0, n);
            sent += n;
            int percent = (int) (sent * 100 / total);
            if (percent != last) update.accept("워치 앱 전송 중 · " + percent + "%");
            last = percent;
        }
    }

    static void checkInstall(String line) throws IOException {
        if ("Success".equals(line)) return;
        if (line.contains("UPDATE_INCOMPATIBLE") || line.contains("VERSION_DOWNGRADE"))
            throw new IOException("워치의 기존 앱과 서명 또는 버전이 다릅니다. 기존 앱은 유지됩니다.");
        if (line.contains("INSUFFICIENT_STORAGE")) throw new IOException("워치 저장 공간이 부족합니다.");
        throw new IOException("워치가 설치를 완료하지 못했습니다. 워치의 승인 알림과 저장 공간을 확인하세요.");
    }
}
