package pirates.launcher;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * GitHub 릴리스에 올리기 (운영자용). 토큰은 파일에서 읽고 어디에도 찍지 않는다.
 *   upload  <토큰파일> <owner/repo> <태그> <폴더> [바꿔 올릴 이름…]   — 폴더의 파일 중 릴리스에 없는 것만 올림.
 *                                                                     manifest.json 과 뒤에 적은 이름은 늘 새로 올림
 *   wipe    <토큰파일> <owner/repo>                                   — 릴리스 · 태그를 전부 지움(되돌릴 수 없음)
 */
public final class GhPublish {
    static String token;
    static final String API = "https://api.github.com/repos/";

    public static void main(String[] a) throws Exception {
        token = Files.readString(Path.of(a[1])).trim();
        String repo = a[2];
        switch (a[0]) {
            case "upload" -> upload(repo, a[3], Path.of(a[4]), List.of(a).subList(5, a.length));
            case "wipe" -> wipe(repo);
            default -> throw new IllegalArgumentException(a[0]);
        }
    }

    static HttpResponse<String> call(String method, String url, HttpRequest.BodyPublisher body, String type) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", Net.UA)
                .timeout(Duration.ofMinutes(30))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : body);
        if (type != null) b.header("Content-Type", type);
        return Net.CLIENT.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> json(String method, String url, String body) throws Exception {
        return call(method, url, body == null ? null : HttpRequest.BodyPublishers.ofString(body), body == null ? null : "application/json");
    }

    static void must(HttpResponse<String> r, String what) throws IOException {
        if (r.statusCode() / 100 != 2) throw new IOException(what + " 실패: HTTP " + r.statusCode() + " " + r.body().substring(0, Math.min(300, r.body().length())));
    }

    static List<Map<String, Object>> pages(String url) throws Exception {
        List<Map<String, Object>> all = new ArrayList<>();
        for (int page = 1; ; page++) {
            HttpResponse<String> r = json("GET", url + (url.contains("?") ? "&" : "?") + "per_page=100&page=" + page, null);
            must(r, "목록");
            List<Object> l = Json.arr(Json.parse(r.body()));
            for (Object o : l) all.add(Json.obj(o));
            if (l.size() < 100) return all;
        }
    }

    static void wipe(String repo) throws Exception {
        for (Map<String, Object> rel : pages(API + repo + "/releases")) {
            must(json("DELETE", API + repo + "/releases/" + Json.num(rel.get("id"), 0), null), "릴리스 지우기");
            System.out.println("릴리스 지움: " + rel.get("tag_name"));
        }
        for (Map<String, Object> t : pages(API + repo + "/tags")) {
            must(json("DELETE", API + repo + "/git/refs/tags/" + t.get("name"), null), "태그 지우기");
            System.out.println("태그 지움: " + t.get("name"));
        }
    }

    static void upload(String repo, String tag, Path dir, List<String> replace) throws Exception {
        HttpResponse<String> r = json("GET", API + repo + "/releases/tags/" + tag, null);
        Map<String, Object> rel;
        if (r.statusCode() == 404) {
            String body = Json.write(Map.of("tag_name", tag, "name", tag, "target_commitish", "main",
                    "body", tag.equals("pack") ? "런처가 받아 가는 업데이트 묶음입니다. 손으로 받을 필요 없습니다." : "해적 서버 런처"));
            r = json("POST", API + repo + "/releases", body);
            must(r, "릴리스 만들기");
            System.out.println("릴리스 만듦: " + tag);
        } else must(r, "릴리스 찾기");
        rel = Json.obj(Json.parse(r.body()));
        long id = Json.num(rel.get("id"), 0);

        Map<String, Long> have = new HashMap<>();
        for (Map<String, Object> as : pages(API + repo + "/releases/" + id + "/assets"))
            have.put(Json.str(as.get("name")), Json.num(as.get("id"), 0));

        List<Path> files;
        try (Stream<Path> st = Files.list(dir)) { files = st.filter(Files::isRegularFile).sorted().toList(); }
        int up = 0, skip = 0;
        for (Path f : files) {
            String name = f.getFileName().toString();
            boolean always = name.equals("manifest.json") || replace.contains(name);
            if (have.containsKey(name)) {
                if (!always) { skip++; continue; }
                must(json("DELETE", API + repo + "/releases/assets/" + have.get(name), null), "옛 파일 지우기");
            }
            String url = "https://uploads.github.com/repos/" + repo + "/releases/" + id + "/assets?name="
                    + URLEncoder.encode(name, StandardCharsets.UTF_8);
            System.out.printf("올리는 중: %s (%.1f MB)%n", name, Files.size(f) / 1048576.0);
            must(call("POST", url, HttpRequest.BodyPublishers.ofFile(f), "application/octet-stream"), "올리기 " + name);
            up++;
        }
        System.out.println("끝: 올림 " + up + "개 · 이미 있어 건너뜀 " + skip + "개 — https://github.com/" + repo + "/releases/tag/" + tag);
    }
}
