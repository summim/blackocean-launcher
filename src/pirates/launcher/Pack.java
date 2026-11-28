package pirates.launcher;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 서버 묶음(모드 · 설정 · 리소스팩) 맞추기. 업데이트 주소의 manifest.json 을 읽는다.
 *   mode "sync" = 늘 서버 것과 똑같이(다르면 다시 받음) · "once" = 없을 때만 넣고 그 뒤로는 유저 것을 둔다
 *   managedDirs(예: mods) 안에서 목록에 없는 파일은 <폴더>-removed 로 옮긴다(지우지 않음)
 */
public final class Pack {
    final Map<String, Object> m;
    final String base;

    private Pack(Map<String, Object> m, String base) { this.m = m; this.base = base; }

    /** 업데이트 주소에서 목록을 받는다. 받은 것은 cache 에 남겨 다음에 서버가 안 닿을 때 쓴다. */
    static Pack fetch(String manifestUrl, Path cacheFile) throws IOException {
        String text = Net.getText(manifestUrl);
        Pack p = new Pack(Json.obj(Json.parse(text)), manifestUrl);
        Files.createDirectories(cacheFile.getParent());
        Files.writeString(cacheFile, text);
        return p;
    }

    static Pack cached(Path cacheFile, String manifestUrl) throws IOException {
        if (!Files.isRegularFile(cacheFile)) return null;
        return new Pack(Json.obj(Json.parse(Files.readString(cacheFile))), manifestUrl);
    }

    String s(String k, String def) { Object o = m.get(k); return o == null ? def : o.toString(); }
    String mc() { return s("minecraft", "1.21.1"); }
    String neoforge() { return s("neoforge", "21.1.265"); }
    String server() { return s("server", ""); }
    String version() { return s("packVersion", "?"); }
    String name() { return s("name", "해적 서버"); }
    int memDefault() { return (int) Json.num(m.get("memoryDefaultGB"), 6); }
    Map<String, Object> launcher() { return Json.obj(m.get("launcher")); }
    String notice() { return s("notice", ""); }
    /** 런처 첫 화면 소식 [{title, body, date, tag}] — 없으면 빈 목록 */
    java.util.List<Object> news() { return Json.arr(m.get("news")); }

    /** 파일 경로가 게임 폴더 밖으로 나가지 않게 */
    private static Path safe(Path gameDir, String rel) throws IOException {
        Path p = gameDir.resolve(rel).normalize();
        if (!p.startsWith(gameDir.normalize()) || rel.contains(".."))
            throw new IOException("목록에 잘못된 경로: " + rel);
        return p;
    }

    void sync(Path gameDir, Net.Progress pr) throws IOException {
        List<Net.Job> jobs = new ArrayList<>();
        Set<Path> listed = new HashSet<>();
        for (Object o : Json.arr(m.get("files"))) {
            Map<String, Object> f = Json.obj(o);
            String rel = Json.str(f.get("path"));
            Path dest = safe(gameDir, rel);
            listed.add(dest);
            String mode = Json.str(f.get("mode"));
            if ("once".equals(mode) && Files.exists(dest)) continue;
            String url = URI.create(base).resolve(Json.str(f.get("url"))).toString();
            jobs.add(new Net.Job(url, dest, Json.str(f.get("sha1")), Json.num(f.get("size"), -1)));
        }
        Net.downloadAll(jobs, "서버 파일", pr);

        for (Object o : Json.arr(m.get("managedDirs"))) {
            Path dir = safe(gameDir, Json.str(o));
            if (!Files.isDirectory(dir)) continue;
            List<Path> extra;
            try (Stream<Path> st = Files.list(dir)) {
                extra = st.filter(Files::isRegularFile).filter(p -> !listed.contains(p.normalize())).toList();
            }
            for (Path p : extra) {
                Path to = dir.resolveSibling(dir.getFileName() + "-removed").resolve(p.getFileName());
                Files.createDirectories(to.getParent());
                Files.move(p, to, StandardCopyOption.REPLACE_EXISTING);
                Log.i("목록에 없는 파일을 뺐음: " + gameDir.relativize(p) + " → " + gameDir.relativize(to));
            }
        }
    }
}
