package dev.voicebridge;

import java.io.EOFException;
import java.net.*;
import java.security.*;
import javax.net.ssl.SSLException;

final class WatchFailure {
    // Do not surface exception messages, which may include device or credential data.
    static String explain(Throwable failure, boolean pairing, boolean preparing) {
        String hint = null;
        Throwable leaf = failure;
        for (int depth = 0; leaf != null && depth < 12; depth++) {
            if (leaf instanceof LinkageError) return "P01 · 폰의 페어링 라이브러리를 불러오지 못했습니다.";
            if (leaf instanceof SecurityException) return "P02 · 폰에서 접근이 차단됐습니다. 앱의 로컬 네트워크 권한을 확인하세요.";
            if (leaf instanceof GeneralSecurityException || leaf instanceof ProviderException)
                return "P03 · 폰의 인증키를 사용할 수 없습니다. 폰 잠금을 해제한 뒤 다시 시도하세요.";
            if (leaf instanceof NoRouteToHostException || leaf instanceof SocketTimeoutException)
                return "P04 · 워치에 도달하지 못했습니다. 게스트 Wi-Fi와 기기 간 통신 차단을 확인하세요.";
            if (leaf instanceof ConnectException)
                return pairing ? "P05 · 연결 거부. 새 기기 페어링 화면을 열어 두고 코드 옆 포트를 입력하세요."
                        : "P05 · 연결 거부. 무선 디버깅 기본 화면의 현재 포트를 확인하세요.";
            if (leaf instanceof SSLException)
                hint = "P06 · 보안 연결 실패. 페어링 포트와 설치 포트가 바뀌지 않았는지 확인하세요.";
            else if (pairing && "Could not exchange peer info.".equals(leaf.getMessage()))
                hint = "P07 · 코드 확인 실패. 새 코드와 그 화면의 포트를 함께 입력하세요.";
            else if (pairing && "Exchanging message wasn't successful.".equals(leaf.getMessage()))
                hint = "P08 · 페어링 응답이 맞지 않습니다. 6자리 코드 화면의 주소인지 확인하세요.";
            else if (hint == null && (leaf instanceof SocketException || leaf instanceof EOFException))
                hint = "P09 · 워치가 연결을 중단했습니다. 워치 화면을 켜고 주소와 포트를 다시 확인하세요.";
            if (leaf.getCause() == null || leaf.getCause() == leaf) break;
            leaf = leaf.getCause();
        }
        if (hint == null) hint = preparing ? "P10 · 폰의 연결 준비 실패"
                : pairing ? "P11 · 워치 페어링 실패" : "P12 · 워치 연결 또는 설치 확인 실패";
        return hint + " (" + leaf.getClass().getSimpleName() + ")";
    }
}
