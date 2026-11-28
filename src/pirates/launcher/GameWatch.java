package pirates.launcher;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 켜 둔 게임 지켜보기.
 * 서버가 「[PIRATES-UPDATE]」 표식을 단 이유로 내보내면(운영자: /kick @a [PIRATES-UPDATE] …) 게임은 「연결 끊김」 화면에 멈춘다 —
 * 클라 기록(game/logs/latest.log)의 「Client disconnected with reason: [PIRATES-UPDATE] …」 줄을 보고 런처가 게임을 닫고,
 * 업데이트를 맞춘 뒤 다시 켜서 자동 접속한다. 유저는 아무것도 안 눌러도 된다.
 */
final class GameWatch {
    private GameWatch() {}

    static final String MARK = "[PIRATES-UPDATE]";
    static final String DISCONNECT = "disconnected with reason:";

    interface Tick { void run(); }

    /**
     * 게임이 끝나거나 업데이트 표식으로 내보내질 때까지 기다린다. 업데이트로 내보내졌으면 게임을 닫고 true.
     * tick 은 1초마다(업데이트 미리 알림 등).
     */
    static boolean waitForExitOrUpdateKick(Process p, Path gameLog, long launchedAt, Tick tick) throws InterruptedException {
        // 지금 있는 기록 파일은 지난 게임 것이다(새 게임이 켜지면서 새 파일로 갈아 끼운다).
        // 머리 부분이 바뀌어야 새 파일로 보고 처음부터 읽는다 — 지난 게임의 「내보냄」 줄을 다시 읽으면 또 껐다 켜게 된다.
        String oldHead = head(gameLog);
        long offset = -1;
        StringBuilder carry = new StringBuilder();
        while (p.isAlive()) {
            Thread.sleep(1000);
            if (tick != null) try { tick.run(); } catch (Exception ignored) {}
            try {
                if (!Files.isRegularFile(gameLog)) continue;
                if (offset < 0) {
                    String h = head(gameLog);
                    if (h.isEmpty() || h.equals(oldHead)) continue;
                    offset = 0;
                }
                long size = Files.size(gameLog);
                if (size < offset) offset = 0;
                if (size == offset) continue;
                byte[] buf;
                try (RandomAccessFile f = new RandomAccessFile(gameLog.toFile(), "r")) {
                    f.seek(offset);
                    buf = new byte[(int) Math.min(size - offset, 1 << 20)];
                    f.readFully(buf);
                }
                offset += buf.length;
                carry.append(new String(buf, StandardCharsets.UTF_8));
                int nl;
                while ((nl = carry.indexOf("\n")) >= 0) {
                    String line = carry.substring(0, nl);
                    carry.delete(0, nl + 1);
                    if (line.contains(DISCONNECT) && line.contains(MARK)) {
                        Log.i("서버가 업데이트 표식으로 내보냄: " + line.trim());
                        p.destroy();
                        for (int i = 0; i < 16 && p.isAlive(); i++) Thread.sleep(500);
                        if (p.isAlive()) p.destroyForcibly();
                        return true;
                    }
                }
            } catch (IOException ignored) {}
        }
        return false;
    }

    /** 기록 파일 머리 200바이트(새 파일인지 가리는 데 쓴다) */
    static String head(Path f) {
        try (var in = Files.newInputStream(f)) { return new String(in.readNBytes(200), StandardCharsets.ISO_8859_1); }
        catch (IOException e) { return ""; }
    }

    /** 서버 포트가 열릴 때까지 기다린다(재시작 중일 수 있다). 열렸으면 true */
    static boolean waitServer(String hostPort, long timeoutMs, Net.Progress pr) throws InterruptedException {
        if (hostPort == null || hostPort.isBlank()) return true;
        String host = hostPort, port = "25565";
        int c = hostPort.lastIndexOf(':');
        if (c > 0) { host = hostPort.substring(0, c); port = hostPort.substring(c + 1); }
        long end = System.currentTimeMillis() + timeoutMs;
        Thread.sleep(8000);                                   // 서버가 끄는 중일 수 있다 — 바로 묻지 않는다
        while (System.currentTimeMillis() < end) {
            // 앞단 터널은 서버가 꺼져 있어도 연결은 받아 준다 — 포트가 아니라 마인크래프트 상태 응답(핑)이 와야 켜진 것
            if (statusPing(host, Integer.parseInt(port))) return true;
            pr.update(0, 0, "서버가 다시 켜지길 기다리는 중…");
            Thread.sleep(3000);
        }
        return false;
    }

    /** 마인크래프트 서버 목록 핑: 핸드셰이크(상태) + 상태 요청 → JSON 응답이 오면 true */
    static boolean statusPing(String host, int port) { return statusJson(host, port) != null; }

    /** 서버 목록 핑의 JSON(접속자 수 등), 안 오면 null */
    static String statusJson(String host, int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), 4000);
            s.setSoTimeout(4000);
            java.io.ByteArrayOutputStream hs = new java.io.ByteArrayOutputStream();
            varInt(hs, 0x00);                                   // 핸드셰이크
            varInt(hs, 767);                                    // 1.21.1 프로토콜
            byte[] h = host.getBytes(StandardCharsets.UTF_8);
            varInt(hs, h.length); hs.write(h);
            hs.write((port >> 8) & 0xFF); hs.write(port & 0xFF);
            varInt(hs, 1);                                      // 다음 = 상태
            var out = s.getOutputStream();
            java.io.ByteArrayOutputStream pkt = new java.io.ByteArrayOutputStream();
            varInt(pkt, hs.size()); pkt.write(hs.toByteArray());
            varInt(pkt, 1); pkt.write(0x00);                    // 상태 요청
            out.write(pkt.toByteArray());
            out.flush();
            var in = s.getInputStream();
            int len = readVarInt(in), id = readVarInt(in);
            if (len <= 0 || id != 0x00) return null;
            int n = readVarInt(in);                             // JSON 문자열 길이
            if (n <= 2 || n > 1 << 20) return null;
            return new String(in.readNBytes(n), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static void varInt(java.io.ByteArrayOutputStream o, int v) {
        while ((v & ~0x7F) != 0) { o.write((v & 0x7F) | 0x80); v >>>= 7; }
        o.write(v);
    }

    static int readVarInt(java.io.InputStream in) throws IOException {
        int v = 0, n = 0, b;
        do {
            b = in.read();
            if (b < 0) throw new IOException("끊김");
            v |= (b & 0x7F) << (7 * n++);
            if (n > 5) throw new IOException("varint 너무 김");
        } while ((b & 0x80) != 0);
        return v;
    }
}
