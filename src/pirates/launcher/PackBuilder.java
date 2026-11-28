package pirates.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 업데이트 묶음 만들기 (운영자용).
 *   java -cp PiratesLauncher.jar pirates.launcher.PackBuilder <클라폴더> <pack.json> <내보낼 폴더>
 *
 * 클라폴더 = 유저 게임 폴더에 들어갈 모양 그대로(mods/ · config/ · resourcepacks/ …).
 * pack.json = 묶음 설정(name · server · launcher · 공식 받기 주소 목록 externals · 모드 목록 파일 경로 modsList · once 경로).
 * 공식 사이트(Modrinth 등)에 같은 확인값의 파일이 있으면 그 주소를 쓰고, 없는 것만 <내보낼 폴더>/files 에 복사한다.
 * 내보낼 폴더를 그대로 웹에 올리면 된다(manifest.json 이 입구).
 */
public final class PackBuilder {
    public static void main(String[] a) throws IOException {
        if (a.length < 3) { System.out.println("쓰는 법: PackBuilder <클라폴더> <pack.json> <내보낼 폴더>"); System.exit(2); }
        Path src = Path.of(a[0]).toAbsolutePath(), out = Path.of(a[2]).toAbsolutePath();
        Map<String, Object> cfg = Json.obj(Json.parse(Files.readString(Path.of(a[1]))));

        // 공식 받기 주소: sha1 → url
        Map<String, String> official = new HashMap<>();
        String modsList = Json.str(cfg.get("modsList"));
        if (modsList != null && Files.exists(Path.of(modsList))) {
            for (Object o : Json.arr(Json.obj(Json.parse(Files.readString(Path.of(modsList)))).get("mods"))) {
                Map<String, Object> mo = Json.obj(o);
                if (mo.get("url") != null && mo.get("sha1") != null)
                    official.put(Json.str(mo.get("sha1")).toLowerCase(), Json.str(mo.get("url")));
            }
        }
        List<String> once = new ArrayList<>();
        for (Object o : Json.arr(cfg.get("once"))) once.add(Json.str(o));

        List<Object> files = new ArrayList<>();
        long hosted = 0, external = 0;
        List<Path> all;
        try (Stream<Path> st = Files.walk(src)) { all = st.filter(Files::isRegularFile).sorted().toList(); }
        Path filesOut = out.resolve("files");
        boolean flat = Json.bool(cfg.get("flat"), false);
        for (Path p : all) {
            String rel = src.relativize(p).toString().replace('\\', '/');
            if (!rel.contains("/") && rel.endsWith(".txt") && !rel.equals("options.txt")) continue;   // 맨 위 안내문은 안 넣는다
            String sha1 = Net.sha1(p);
            long size = Files.size(p);
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("path", rel);
            f.put("sha1", sha1);
            f.put("size", size);
            String url = official.get(sha1);
            if (url != null) { f.put("url", url); external += size; }
            else if (flat) {
                // GitHub 릴리스처럼 폴더가 없는 곳: 확인값을 이름으로 manifest 옆에 둔다(이름 겹침 · 특수문자 걱정 없음)
                String ext = rel.contains(".") ? rel.substring(rel.lastIndexOf('.')) : "";
                String name = sha1 + ext;
                Path to = out.resolve(name);
                Files.createDirectories(out);
                if (!Files.exists(to)) Files.copy(p, to, StandardCopyOption.REPLACE_EXISTING);
                f.put("url", name);
                hosted += size;
            } else {
                Path to = filesOut.resolve(rel);
                Files.createDirectories(to.getParent());
                if (!Files.exists(to) || !Net.sha1(to).equals(sha1)) Files.copy(p, to, StandardCopyOption.REPLACE_EXISTING);
                f.put("url", "files/" + encode(rel));
                hosted += size;
            }
            f.put("mode", once.contains(rel) ? "once" : "sync");
            files.add(f);
        }
        for (Object o : Json.arr(cfg.get("externals"))) {
            Map<String, Object> e = Json.obj(o);
            files.add(e);
            external += Json.num(e.get("size"), 0);
        }

        Map<String, Object> man = new LinkedHashMap<>();
        man.put("name", cfg.getOrDefault("name", "해적 서버"));
        man.put("packVersion", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd.HHmmss")));
        man.put("minecraft", cfg.getOrDefault("minecraft", "1.21.1"));
        man.put("neoforge", cfg.getOrDefault("neoforge", "21.1.265"));
        man.put("server", cfg.getOrDefault("server", ""));
        man.put("memoryDefaultGB", cfg.getOrDefault("memoryDefaultGB", 6L));
        man.put("notice", cfg.getOrDefault("notice", ""));
        if (cfg.get("news") != null) man.put("news", cfg.get("news"));   // 런처 첫 화면 소식 카드 [{title, body, date, tag}]
        if (cfg.get("hero") != null) man.put("hero", cfg.get("hero"));   // 런처 배너 글 {kicker, title, red, sub}
        // 런처 새 판: jarFile(이 PC 의 새 PiratesLauncher.jar)이 있으면 묶음 옆에 PiratesLauncher-<판>.jar 로 두고
        // 확인값을 적는다 — 유저 런처가 이걸 받아 스스로 바꾼다. 없으면 받는 곳(url)만 알린다(옛 방식).
        Map<String, Object> lc = new LinkedHashMap<>(Json.obj(cfg.getOrDefault("launcher", new LinkedHashMap<>())));
        String jarFile = Json.str(lc.remove("jarFile"));
        if (jarFile != null && Files.isRegularFile(Path.of(jarFile))) {
            String name = "PiratesLauncher-" + Json.str(lc.get("version")) + ".jar";
            Files.createDirectories(out);
            Files.copy(Path.of(jarFile), out.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            lc.put("jar", name);
            lc.put("jarSha1", Net.sha1(out.resolve(name)));
            lc.put("jarSize", Files.size(out.resolve(name)));
            System.out.println("런처 jar: " + name + " (" + lc.get("jarSha1") + ")");
        }
        man.put("launcher", lc);
        man.put("managedDirs", cfg.getOrDefault("managedDirs", List.of("mods")));
        man.put("files", files);
        Files.createDirectories(out);
        Files.writeString(out.resolve("manifest.json"), Json.write(man));
        System.out.printf("만듦: %s — 파일 %d개 · 우리가 올릴 것 %.1f MB · 공식 주소에서 받는 것 %.1f MB%n",
                out.resolve("manifest.json"), files.size(), hosted / 1048576.0, external / 1048576.0);
    }

    static String encode(String rel) {
        StringBuilder b = new StringBuilder();
        for (String seg : rel.split("/")) {
            if (b.length() > 0) b.append('/');
            b.append(java.net.URLEncoder.encode(seg, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return b.toString();
    }
}
