package com.loguetown.pirateslive;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SignalTest {
    @TempDir Path dir;

    @Test void noReloadForValueAtStartup() throws Exception {   // 대조군: 켤 때 있던 값으로 다시 읽으면 켤 때마다 두 번 읽는다
        Path f = dir.resolve("s");
        Files.writeString(f, "2026-11-29.0627");
        Signal s = new Signal(f);
        assertNull(s.changed(), "켤 때 있던 신호로 다시 읽었다");
    }

    @Test void reloadOnceWhenChanged() throws Exception {
        Path f = dir.resolve("s");
        Files.writeString(f, "a");
        Signal s = new Signal(f);
        Files.writeString(f, "b\n");
        assertEquals("b", s.changed());
        assertNull(s.changed(), "같은 신호로 두 번 읽었다");
    }

    @Test void missingFileThenCreated() throws Exception {
        Path f = dir.resolve("s");
        Signal s = new Signal(f);
        assertNull(s.changed());
        Files.writeString(f, "x");
        assertEquals("x", s.changed());
    }

    @Test void emptyIgnored() throws Exception {
        Path f = dir.resolve("s");
        Signal s = new Signal(f);
        Files.writeString(f, "  ");
        assertNull(s.changed());
    }
}
