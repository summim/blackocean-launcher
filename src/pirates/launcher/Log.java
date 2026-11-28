package pirates.launcher;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** 런처 기록 — <데이터 폴더>/launcher.log (켤 때마다 새로 씀) */
public final class Log {
    private static Path file;
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("HH:mm:ss");

    static synchronized void open(Path f) {
        file = f;
        try { Files.createDirectories(f.getParent()); Files.writeString(f, ""); } catch (IOException ignored) {}
    }

    static Path file() { return file; }

    private static synchronized void put(String lv, String m) {
        String line = "[" + LocalDateTime.now().format(F) + "] [" + lv + "] " + m;
        System.out.println(line);
        if (file != null) {
            try { Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.APPEND); }
            catch (IOException ignored) {}
        }
    }

    public static void i(String m) { put("정보", m); }
    public static void w(String m) { put("경고", m); }
    public static void e(String m, Throwable t) {
        StringWriter sw = new StringWriter();
        if (t != null) t.printStackTrace(new PrintWriter(sw));
        put("오류", m + (t == null ? "" : System.lineSeparator() + sw));
    }
}
