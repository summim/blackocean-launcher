package pirates.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/** 내려받기. 확인값(sha1)이 있으면 맞을 때만 받은 것으로 친다. 받는 중에는 .part 에 쓰고 다 받으면 바꿔치기. */
public final class Net {
    static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    static final String UA = "PiratesLauncher/" + Launcher.VERSION;

    public record Job(String url, Path dest, String sha1, long size) {}

    public interface Progress { void update(long done, long total, String what); }

    public static String getText(String url) throws IOException {
        try {
            HttpRequest rq = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", UA)
                    .header("Cache-Control", "no-cache").timeout(Duration.ofSeconds(30)).GET().build();
            HttpResponse<String> r = CLIENT.send(rq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode() + " — " + url);
            return r.body();
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
    }

    public static String sha1(Path p) throws IOException {
        try (InputStream in = Files.newInputStream(p)) {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    /** 이미 있고 확인값이 맞으면 true (확인값이 없으면 있기만 하면 true) */
    public static boolean ok(Path p, String sha1, long size) throws IOException {
        if (!Files.isRegularFile(p)) return false;
        if (size > 0 && Files.size(p) != size) return false;
        return sha1 == null || sha1.isEmpty() || sha1.equalsIgnoreCase(sha1(p));
    }

    public static void download(Job j, AtomicLong done) throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            long before = done.get();
            Path part = j.dest.resolveSibling(j.dest.getFileName() + ".part");
            try {
                Files.createDirectories(j.dest.getParent());
                HttpRequest rq = HttpRequest.newBuilder(URI.create(j.url)).header("User-Agent", UA)
                        .timeout(Duration.ofMinutes(10)).GET().build();
                HttpResponse<InputStream> r = CLIENT.send(rq, HttpResponse.BodyHandlers.ofInputStream());
                if (r.statusCode() != 200) { r.body().close(); throw new IOException("HTTP " + r.statusCode() + " — " + j.url); }
                try (InputStream in = r.body(); OutputStream out = Files.newOutputStream(part)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); done.addAndGet(n); }
                }
                if (j.sha1 != null && !j.sha1.isEmpty()) {
                    String got = sha1(part);
                    if (!got.equalsIgnoreCase(j.sha1)) throw new IOException("확인값이 다름 " + j.dest.getFileName() + " (" + got + ")");
                }
                Files.move(part, j.dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException e) {
                last = e;
                done.set(before);
                try { Files.deleteIfExists(part); } catch (IOException ignored) {}
                Log.w("받기 실패(" + attempt + "/3) " + j.url + " : " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }
        throw last;
    }

    /** 여러 개를 동시에 받는다. 이미 맞는 파일은 건너뛴다. */
    public static void downloadAll(List<Job> jobs, String label, Progress pr) throws IOException {
        List<Job> need = new ArrayList<>();
        long total = 0;
        for (Job j : jobs) {
            if (!ok(j.dest, j.sha1, j.size)) { need.add(j); total += Math.max(j.size, 0); }
        }
        if (need.isEmpty()) return;
        Log.i(label + ": " + need.size() + "개 받기");
        AtomicLong done = new AtomicLong();
        ExecutorService ex = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> fs = new ArrayList<>();
            for (Job j : need) fs.add(ex.submit(() -> { download(j, done); return null; }));
            final long tot = total;
            int finished = 0;
            for (Future<?> f : fs) {
                while (true) {
                    try { f.get(200, java.util.concurrent.TimeUnit.MILLISECONDS); break; }
                    catch (java.util.concurrent.TimeoutException te) { pr.update(done.get(), tot, label + " (" + finished + "/" + need.size() + ")"); }
                }
                finished++;
                pr.update(done.get(), tot, label + " (" + finished + "/" + need.size() + ")");
            }
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause();
            throw c instanceof IOException io ? io : new IOException(c);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        } finally {
            ex.shutdownNow();
        }
    }
}
