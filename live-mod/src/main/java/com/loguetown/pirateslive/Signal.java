package com.loguetown.pirateslive;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 런처가 쓰는 신호 파일(한 줄 = 묶음 판). 게임이 켜질 때 내용을 기억해 두고, 내용이 바뀌면 한 번 알린다.
 * 켜질 때 이미 있던 내용으로는 다시 읽지 않는다(켤 때 이미 그 파일로 읽었으니까).
 */
final class Signal {
    private final Path file;
    private String seen;

    Signal(Path file) { this.file = file; this.seen = read(); }

    String read() {
        try { return Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8).trim() : ""; }
        catch (Exception e) { return null; }       // 쓰는 중이라 못 읽으면 다음에
    }

    /** 바뀌었으면 새 내용, 아니면 null */
    String changed() {
        String now = read();
        if (now == null || now.isEmpty() || now.equals(seen)) return null;
        seen = now;
        return now;
    }
}
