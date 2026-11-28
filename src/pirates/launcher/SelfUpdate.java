package pirates.launcher;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 런처 스스로 바꾸기.
 * 목록(manifest)의 launcher.version 이 지금보다 새것이고 launcher.jar(새 런처 jar · 확인값)가 있으면:
 *   1) 새 jar 를 app/PiratesLauncher.jar.new 로 받아 확인값을 맞춰 보고
 *   2) 지금 jar 를 cache/updater.jar 로 복사해 그걸로 「바꿔치기 일꾼」을 따로 띄운 뒤 이 런처는 끈다
 *   3) 일꾼은 이 런처가 꺼지길 기다렸다가(윈도우는 켜진 jar 를 못 바꾼다) jar 를 바꾸고, 같은 방법(exe 면 exe)으로 다시 켠다.
 * 자바 런타임(runtime/) 은 바꾸지 않는다 — 런타임까지 바뀌는 판은 지금처럼 새 zip 을 받아야 한다(목록에 jar 를 안 넣으면 그 길로 간다).
 */
final class SelfUpdate {
    private SelfUpdate() {}

    /** 이 jar 의 자리(개발 중 classes 폴더면 null) */
    static Path currentJar() {
        try {
            Path p = Path.of(SelfUpdate.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isRegularFile(p) && p.toString().endsWith(".jar") ? p : null;
        } catch (Exception e) { return null; }
    }

    /** 스스로 바꿀 수 있는 새 판이 있나 */
    static boolean available(Pack pk) {
        Map<String, Object> l = pk.launcher();
        String v = Json.str(l.get("version"));
        return v != null && Launcher.compare(v, Launcher.VERSION) > 0 && Json.str(l.get("jar")) != null && currentJar() != null
                && Files.isWritable(currentJar().getParent());
    }

    /**
     * 새 jar 를 받고 일꾼을 띄운다. 성공하면 true — 부른 쪽은 곧 꺼져야 한다(System.exit).
     * relaunchArgs: 다시 켤 때 넘길 인자(무인 시험용; 화면 모드는 빈 배열).
     */
    static boolean apply(Pack pk, Path root, String[] relaunchArgs, Net.Progress pr) {
        Path jar = currentJar();
        if (!available(pk)) return false;
        Map<String, Object> l = pk.launcher();
        String v = Json.str(l.get("version"));
        try {
            String url = URI.create(pk.base).resolve(Json.str(l.get("jar"))).toString();
            Path fresh = jar.resolveSibling(jar.getFileName() + ".new");
            Net.Job job = new Net.Job(url, fresh, Json.str(l.get("jarSha1")), Json.num(l.get("jarSize"), 0));
            pr.update(0, job.size(), "새 런처 " + v + " 받는 중");
            Net.download(job, new AtomicLong());
            Path updater = root.resolve("cache").resolve("updater.jar");
            Files.createDirectories(updater.getParent());
            Files.copy(jar, updater, StandardCopyOption.REPLACE_EXISTING);

            Path javaw = Path.of(System.getProperty("java.home"), "bin", isWindows() ? "javaw.exe" : "java");
            List<String> cmd = new ArrayList<>(List.of(javaw.toString(), "-cp", updater.toString(), SelfUpdate.class.getName(),
                    "--apply", String.valueOf(ProcessHandle.current().pid()), fresh.toString(), jar.toString()));
            cmd.addAll(relaunchCommand(jar, relaunchArgs));
            new ProcessBuilder(cmd).directory(jar.getParent().toFile()).redirectErrorStream(true)
                    .redirectOutput(root.resolve("cache").resolve("updater.log").toFile()).start();
            Log.i("런처 " + Launcher.VERSION + " → " + v + " : 새 jar 를 받았고 바꿔치기 일꾼을 띄웠다");
            return true;
        } catch (Exception e) {
            Log.e("런처 스스로 바꾸기 실패 — 이번엔 지금 판으로 켭니다", e);
            return false;
        }
    }

    static boolean isWindows() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }

    /** 다시 켤 명령: exe 로 켰으면 exe, 아니면 같은 자바로 -jar */
    static List<String> relaunchCommand(Path jar, String[] args) {
        List<String> c = new ArrayList<>();
        String exe = System.getProperty("jpackage.app-path");
        boolean headless = List.of(args).contains("--headless");
        if (exe != null && Files.isRegularFile(Path.of(exe)) && !headless) {
            c.add(exe);
        } else {
            c.add(Path.of(System.getProperty("java.home"), "bin", isWindows() && !headless ? "javaw.exe" : (isWindows() ? "java.exe" : "java")).toString());
            c.add("-Dfile.encoding=UTF-8");
            String home = System.getProperty("pirates.home");
            if (home != null) c.add("-Dpirates.home=" + home);
            c.add("-jar");
            c.add(jar.toString());
        }
        c.addAll(List.of(args));
        return c;
    }

    /** 일꾼: --apply <부모 pid> <새 jar> <바꿀 jar> <다시 켤 명령…> */
    public static void main(String[] a) throws Exception {
        if (a.length < 4 || !a[0].equals("--apply")) return;
        long pid = Long.parseLong(a[1]);
        Path fresh = Path.of(a[2]), jar = Path.of(a[3]);
        List<String> relaunch = List.of(a).subList(4, a.length);
        ProcessHandle.of(pid).ifPresent(h -> { try { h.onExit().get(60, TimeUnit.SECONDS); } catch (Exception ignored) {} });
        IOException last = null;
        for (int i = 0; i < 60; i++) {                       // 바이러스 검사 등으로 잠깐 잠겨 있을 수 있어 몇 번 다시 해 본다
            try {
                Files.move(fresh, jar, StandardCopyOption.REPLACE_EXISTING);
                last = null;
                break;
            } catch (IOException e) { last = e; Thread.sleep(500); }
        }
        System.out.println(last == null ? "바꿈: " + jar : "못 바꿈: " + last);
        if (!relaunch.isEmpty()) new ProcessBuilder(relaunch).directory(jar.getParent().toFile()).start();
    }
}
