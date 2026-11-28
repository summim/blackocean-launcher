package pirates.launcher;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 마인크래프트 바닐라 + NeoForge 설치와 실행.
 *  폴더 모양은 공식 런처와 같다: <root>/versions · libraries · assets, 게임 폴더는 <root>/game.
 */
public final class Game {
    static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    static final String RESOURCES = "https://resources.download.minecraft.net/";

    final Path root, versions, libraries, assets, gameDir;

    Game(Path root) {
        this.root = root;
        versions = root.resolve("versions");
        libraries = root.resolve("libraries");
        assets = root.resolve("assets");
        gameDir = root.resolve("game");
    }

    static String nfId(String nf) { return "neoforge-" + nf; }

    // ───────────── 설치 ─────────────

    /** 바닐라 판 설치(판 정보 · 클라 jar · 라이브러리 · 에셋 · 기록 설정) */
    void installVanilla(String mc, Net.Progress pr) throws IOException {
        Path vjson = versions.resolve(mc).resolve(mc + ".json");
        Map<String, Object> v;
        if (Files.isRegularFile(vjson)) {
            v = Json.obj(Json.parse(Files.readString(vjson)));
        } else {
            pr.update(0, 0, "마인크래프트 판 정보 받는 중");
            Map<String, Object> man = Json.obj(Json.parse(Net.getText(MANIFEST)));
            Map<String, Object> entry = null;
            for (Object o : Json.arr(man.get("versions"))) {
                Map<String, Object> e = Json.obj(o);
                if (mc.equals(e.get("id"))) entry = e;
            }
            if (entry == null) throw new IOException("마인크래프트 " + mc + " 판을 못 찾음");
            Net.downloadAll(List.of(new Net.Job(Json.str(entry.get("url")), vjson, Json.str(entry.get("sha1")), -1)), "판 정보", pr);
            v = Json.obj(Json.parse(Files.readString(vjson)));
        }

        List<Net.Job> jobs = new ArrayList<>();
        Map<String, Object> client = Json.obj(Json.obj(v.get("downloads")).get("client"));
        jobs.add(job(client, versions.resolve(mc).resolve(mc + ".jar")));
        for (Object o : Json.arr(v.get("libraries"))) {
            Map<String, Object> lib = Json.obj(o);
            if (!libAllowed(lib)) continue;
            Map<String, Object> art = Json.obj(Json.obj(lib.get("downloads")).get("artifact"));
            if (art.get("path") != null && art.get("url") != null)
                jobs.add(job(art, libraries.resolve(Json.str(art.get("path")))));
        }
        Map<String, Object> logging = Json.obj(Json.obj(v.get("logging")).get("client"));
        Map<String, Object> logFile = Json.obj(logging.get("file"));
        if (logFile.get("url") != null)
            jobs.add(job(logFile, assets.resolve("log_configs").resolve(Json.str(logFile.get("id")))));
        Net.downloadAll(jobs, "마인크래프트 파일", pr);

        Map<String, Object> ai = Json.obj(v.get("assetIndex"));
        Path idx = assets.resolve("indexes").resolve(Json.str(ai.get("id")) + ".json");
        Net.downloadAll(List.of(job(ai, idx)), "에셋 목록", pr);
        List<Net.Job> aj = new ArrayList<>();
        for (var e : Json.obj(Json.obj(Json.parse(Files.readString(idx))).get("objects")).entrySet()) {
            Map<String, Object> ob = Json.obj(e.getValue());
            String h = Json.str(ob.get("hash"));
            String sub = h.substring(0, 2) + "/" + h;
            aj.add(new Net.Job(RESOURCES + sub, assets.resolve("objects").resolve(sub), h, Json.num(ob.get("size"), -1)));
        }
        Net.downloadAll(aj, "소리 · 그림(에셋)", pr);
    }

    private static Net.Job job(Map<String, Object> d, Path dest) {
        return new Net.Job(Json.str(d.get("url")), dest, Json.str(d.get("sha1")), Json.num(d.get("size"), -1));
    }

    /** NeoForge 설치. 이미 설치됐으면 건너뛴다. 설치기는 공식 메이븐에서 받아 이 런처의 자바로 돌린다. */
    void installNeoForge(String mc, String nf, Net.Progress pr) throws IOException {
        String id = nfId(nf);
        Path json = versions.resolve(id).resolve(id + ".json");
        Path done = versions.resolve(id).resolve(".pirates-installed");
        if (Files.isRegularFile(json) && Files.isRegularFile(done)) return;

        Path inst = root.resolve("cache").resolve("neoforge-" + nf + "-installer.jar");
        String url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/" + nf + "/neoforge-" + nf + "-installer.jar";
        String sha1 = Net.getText(url + ".sha1").trim();
        if (sha1.length() > 40) sha1 = sha1.substring(0, 40);
        Net.downloadAll(List.of(new Net.Job(url, inst, sha1, -1)), "NeoForge 설치기", pr);

        Path profiles = root.resolve("launcher_profiles.json");
        if (!Files.exists(profiles)) Files.writeString(profiles, "{\"profiles\":{}}");

        pr.update(0, 0, "NeoForge 설치 중 (처음 한 번, 1~3분)");
        Log.i("NeoForge 설치기 실행");
        ProcessBuilder pb = new ProcessBuilder(javaExe(false).toString(), "-jar", inst.toString(), "--install-client", root.toString());
        pb.directory(root.resolve("cache").toFile());
        pb.redirectErrorStream(true);
        Path out = root.resolve("cache").resolve("neoforge-install.log");
        pb.redirectOutput(out.toFile());
        try {
            int code = pb.start().waitFor();
            if (code != 0 || !Files.isRegularFile(json))
                throw new IOException("NeoForge 설치 실패(코드 " + code + ") — " + out);
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
        Files.writeString(done, nf);
        Log.i("NeoForge 설치 끝");
    }

    // ───────────── 규칙 ─────────────

    static String osName() {
        String o = System.getProperty("os.name").toLowerCase();
        return o.contains("win") ? "windows" : o.contains("mac") ? "osx" : "linux";
    }

    static boolean arm() { return System.getProperty("os.arch").toLowerCase().contains("aarch64"); }

    /** 공식 런처의 rules: 기능(features) 조건이 붙은 것은 안 켠다 */
    static boolean rulesOk(Object rulesObj) {
        if (rulesObj == null) return true;
        boolean allow = false;
        for (Object o : Json.arr(rulesObj)) {
            Map<String, Object> r = Json.obj(o);
            boolean match = true;
            if (r.get("features") != null) match = false;
            Map<String, Object> os = Json.obj(r.get("os"));
            if (os.get("name") != null && !osName().equals(os.get("name"))) match = false;
            if (os.get("arch") != null && !System.getProperty("os.arch").contains(Json.str(os.get("arch")))) match = false;
            if (match) allow = "allow".equals(r.get("action"));
        }
        return allow;
    }

    static boolean libAllowed(Map<String, Object> lib) {
        if (!rulesOk(lib.get("rules"))) return false;
        String n = Json.str(lib.get("name"));
        if (n != null && n.contains(":natives-")) {
            boolean isArm = n.endsWith("-arm64"), isX86 = n.endsWith("-x86");
            if (arm()) return isArm;
            return !isArm && !isX86;
        }
        return true;
    }

    /** group:artifact[:classifier] — 판만 다른 같은 라이브러리를 하나로 */
    static String libKey(String name) {
        String[] p = name.split(":");
        return p.length >= 4 ? p[0] + ":" + p[1] + ":" + p[3] : p[0] + ":" + p[1];
    }

    static String mavenPath(String name) {
        String[] p = name.split(":");
        String ext = "jar";
        String last = p[p.length - 1];
        if (last.contains("@")) { ext = last.substring(last.indexOf('@') + 1); p[p.length - 1] = last.substring(0, last.indexOf('@')); }
        String file = p[1] + "-" + p[2] + (p.length > 3 ? "-" + p[3] : "") + "." + ext;
        return p[0].replace('.', '/') + "/" + p[1] + "/" + p[2] + "/" + file;
    }

    // ───────────── 실행 ─────────────

    static Path javaExe(boolean windowless) {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        if (osName().equals("windows")) {
            Path w = bin.resolve(windowless ? "javaw.exe" : "java.exe");
            if (Files.exists(w)) return w;
            return bin.resolve("java.exe");
        }
        return bin.resolve("java");
    }

    public static String offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
    }

    Process launch(String mc, String nf, String name, int memGb, String quickServer) throws IOException {
        String id = nfId(nf);
        Map<String, Object> child = Json.obj(Json.parse(Files.readString(versions.resolve(id).resolve(id + ".json"))));
        Map<String, Object> parent = Json.obj(Json.parse(Files.readString(versions.resolve(mc).resolve(mc + ".json"))));

        // 공식 런처처럼 바닐라 jar 를 자식 판 이름으로 복사해 둔다(NeoForge ignoreList 가 그 이름을 본다)
        Path verJar = versions.resolve(id).resolve(id + ".jar");
        Path vanJar = versions.resolve(mc).resolve(mc + ".jar");
        if (!Files.exists(verJar) || Files.size(verJar) != Files.size(vanJar))
            Files.copy(vanJar, verJar, StandardCopyOption.REPLACE_EXISTING);

        Map<String, String> cp = new LinkedHashMap<>();
        for (Map<String, Object> v : List.of(child, parent)) {
            for (Object o : Json.arr(v.get("libraries"))) {
                Map<String, Object> lib = Json.obj(o);
                if (!libAllowed(lib)) continue;
                String n = Json.str(lib.get("name"));
                String path = Json.str(Json.obj(Json.obj(lib.get("downloads")).get("artifact")).get("path"));
                if (path == null) path = mavenPath(n);
                Path f = libraries.resolve(path);
                if (!Files.exists(f)) { Log.w("라이브러리 없음, 건너뜀: " + f); continue; }
                cp.putIfAbsent(libKey(n), f.toString());
            }
        }
        List<String> classpath = new ArrayList<>(cp.values());
        classpath.add(verJar.toString());

        Path natives = root.resolve("natives").resolve(id);
        Files.createDirectories(natives);
        Files.createDirectories(gameDir);

        Map<String, Object> ai = Json.obj(parent.get("assetIndex"));
        Map<String, String> vars = new LinkedHashMap<>();
        vars.put("auth_player_name", name);
        vars.put("version_name", id);
        vars.put("game_directory", gameDir.toString());
        vars.put("assets_root", assets.toString());
        vars.put("assets_index_name", Json.str(ai.get("id")));
        vars.put("auth_uuid", offlineUuid(name));
        vars.put("auth_access_token", "0");
        vars.put("clientid", "0");
        vars.put("auth_xuid", "0");
        vars.put("user_type", "legacy");
        vars.put("version_type", "release");
        vars.put("natives_directory", natives.toString());
        vars.put("launcher_name", "PiratesLauncher");
        vars.put("launcher_version", Launcher.VERSION);
        vars.put("classpath", String.join(File.pathSeparator, classpath));
        vars.put("library_directory", libraries.toString());
        vars.put("classpath_separator", File.pathSeparator);

        List<String> cmd = new ArrayList<>();
        cmd.add(javaExe(true).toString());
        cmd.add("-Xmx" + memGb + "G");
        cmd.add("-Xms1G");
        cmd.add("-XX:+UseG1GC");
        cmd.add("-Dfile.encoding=UTF-8");
        Map<String, Object> logging = Json.obj(Json.obj(parent.get("logging")).get("client"));
        Map<String, Object> logFile = Json.obj(logging.get("file"));
        if (logFile.get("id") != null) {
            Path lc = assets.resolve("log_configs").resolve(Json.str(logFile.get("id")));
            if (Files.exists(lc)) cmd.add(Json.str(logging.get("argument")).replace("${path}", lc.toString()));
        }
        for (Map<String, Object> v : List.of(parent, child)) addArgs(cmd, Json.obj(v.get("arguments")).get("jvm"), vars);
        cmd.add(Json.str(child.get("mainClass") != null ? child.get("mainClass") : parent.get("mainClass")));
        for (Map<String, Object> v : List.of(parent, child)) addArgs(cmd, Json.obj(v.get("arguments")).get("game"), vars);
        if (quickServer != null && !quickServer.isBlank()) { cmd.add("--quickPlayMultiplayer"); cmd.add(quickServer); }

        Log.i("게임 실행: " + name + " · 메모리 " + memGb + "GB · 라이브러리 " + classpath.size() + "개"
                + (quickServer == null ? "" : " · 바로 접속 " + quickServer));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(gameDir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(root.resolve("game-output.log").toFile());
        return pb.start();
    }

    private static void addArgs(List<String> cmd, Object list, Map<String, String> vars) {
        for (Object o : Json.arr(list)) {
            if (o instanceof String s) cmd.add(sub(s, vars));
            else {
                Map<String, Object> m = Json.obj(o);
                if (!rulesOk(m.get("rules"))) continue;
                Object val = m.get("value");
                if (val instanceof String s) cmd.add(sub(s, vars));
                else for (Object x : Json.arr(val)) cmd.add(sub(Json.str(x), vars));
            }
        }
    }

    private static String sub(String s, Map<String, String> vars) {
        for (var e : vars.entrySet()) s = s.replace("${" + e.getKey() + "}", e.getValue());
        return s;
    }
}
