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

    /** 게임을 켠 채로 바꾸는 리소스 폴더(클라 모드 pirates_live 가 늘 켜진 리소스팩으로 쓴다) */
    static final String LIVE = "pirates-live/";
    static boolean isLive(String rel) { return rel != null && rel.replace('\\', '/').startsWith(LIVE); }

    List<Map<String, Object>> files() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : Json.arr(m.get("files"))) out.add(Json.obj(o));
        return out;
    }

    Net.Job job(Map<String, Object> f, Path dest) {
        return new Net.Job(URI.create(base).resolve(Json.str(f.get("url"))).toString(), dest, Json.str(f.get("sha1")), Json.num(f.get("size"), -1));
    }

    /**
     * 게임 중 받을 것 고르기: have(경로 → 지금 깔린 sha1)와 다른 파일 중
     * 실시간 폴더 것은 게임 폴더에 바로(live), 나머지는 미리 받아 둘 곳(staged/<sha1>)으로(pre). once 파일은 건드리지 않는다.
     */
    record Plan(List<Net.Job> live, List<Path> liveRemoved, List<Net.Job> pre, Map<String, String> liveSha) {}
    Plan plan(Path gameDir, Path staged, Map<String, String> have) throws IOException {
        List<Net.Job> live = new ArrayList<>(), pre = new ArrayList<>();
        List<Path> removed = new ArrayList<>();
        Map<String, String> liveSha = new java.util.LinkedHashMap<>();
        Set<String> now = new HashSet<>();
        for (Map<String, Object> f : files()) {
            String rel = Json.str(f.get("path")), sha = Json.str(f.get("sha1"));
            now.add(rel);
            if (sha != null && sha.equalsIgnoreCase(have.get(rel))) continue;
            if ("once".equals(Json.str(f.get("mode")))) continue;
            if (isLive(rel)) { live.add(job(f, safe(gameDir, rel))); liveSha.put(rel, sha); }
            else if (sha != null) pre.add(job(f, staged.resolve(sha.toLowerCase())));
        }
        for (String rel : have.keySet()) if (isLive(rel) && !now.contains(rel)) removed.add(safe(gameDir, rel));
        return new Plan(live, removed, pre, liveSha);
    }

    /** 경로 → sha1 (이 묶음이 깔린 상태) */
    Map<String, String> shaMap() {
        Map<String, String> out = new java.util.HashMap<>();
        for (Map<String, Object> f : files()) out.put(Json.str(f.get("path")), Json.str(f.get("sha1")));
        return out;
    }

    void sync(Path gameDir, Net.Progress pr) throws IOException { sync(gameDir, null, pr); }

    /** staged: 게임 중에 미리 받아 둔 파일(이름 = sha1)이 있는 곳 — 있으면 받지 않고 옮겨 쓴다 */
    void sync(Path gameDir, Path staged, Net.Progress pr) throws IOException {
        List<Net.Job> jobs = new ArrayList<>();
        Set<Path> listed = new HashSet<>();
        int fromStaged = 0;
        for (Object o : Json.arr(m.get("files"))) {
            Map<String, Object> f = Json.obj(o);
            String rel = Json.str(f.get("path"));
            Path dest = safe(gameDir, rel);
            listed.add(dest);
            String mode = Json.str(f.get("mode"));
            if ("once".equals(mode) && Files.exists(dest)) continue;
            String sha = Json.str(f.get("sha1"));
            long size = Json.num(f.get("size"), -1);
            if (staged != null && sha != null) {
                Path st = staged.resolve(sha.toLowerCase());
                if (Files.isRegularFile(st) && !Net.ok(dest, sha, size) && Net.ok(st, sha, size)) {
                    Files.createDirectories(dest.getParent());
                    Files.move(st, dest, StandardCopyOption.REPLACE_EXISTING);
                    fromStaged++;
                }
            }
            jobs.add(job(f, dest));
        }
        if (fromStaged > 0) Log.i("게임 중에 미리 받아 둔 파일 " + fromStaged + "개를 옮겨 씀");
        Net.downloadAll(jobs, "서버 파일", pr);
        if (staged != null && Files.isDirectory(staged)) {          // 남은 것은 지난 판 것 — 비운다
            try (Stream<Path> st = Files.list(staged)) { for (Path p : st.toList()) Files.deleteIfExists(p); }
        }
        // 실시간 폴더는 안쪽까지(assets/...) 목록에 없는 파일을 지운다 — 다시 받을 수 있는 서버 파일뿐이다. pack.mcmeta 는 모드가 만든다
        Path liveDir = safe(gameDir, LIVE);
        if (Files.isDirectory(liveDir)) {
            List<Path> stale;
            try (Stream<Path> st = Files.walk(liveDir)) {
                stale = st.filter(Files::isRegularFile).filter(p -> !listed.contains(p.normalize()))
                        .filter(p -> !p.getFileName().toString().equals("pack.mcmeta") || !p.getParent().equals(liveDir)).toList();
            }
            for (Path p : stale) { Files.deleteIfExists(p); Log.i("실시간 리소스에서 뺌: " + gameDir.relativize(p)); }
        }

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
