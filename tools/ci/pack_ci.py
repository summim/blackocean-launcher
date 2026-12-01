"""런처 묶음 자동 배포 도우미(GitHub Actions 가 부른다 — .github/workflows/pack.yml).

  python tools/ci/pack_ci.py check   <out/pack/manifest.json>            — 목록 검사(겹친 경로 · 빠진 파일)
  python tools/ci/pack_ci.py pack2   <out/pack/manifest.json> <출력폴더>   — 새 런처(Electron)용 format 2 목록 만들기
  python tools/ci/pack_ci.py diff    <out/pack/manifest.json>            — 지금 올라가 있는 pack 목록과 무엇이 다른지 출력

토큰은 환경 변수 GH_TOKEN 에서만 읽고 출력하지 않는다.
"""
import json, os, sys, urllib.request

REPO = "summim/blackocean-launcher"
REL = f"https://github.com/{REPO}/releases/download/pack/"
API = f"https://api.github.com/repos/{REPO}"


def api(url, accept="application/vnd.github+json"):
    req = urllib.request.Request(url, headers={"Accept": accept, "User-Agent": "pirates-pack-ci"})
    tok = os.environ.get("GH_TOKEN")
    if tok:
        req.add_header("Authorization", "Bearer " + tok)
    with urllib.request.urlopen(req, timeout=120) as r:
        return r.read()


def release_assets(tag):
    rel = json.loads(api(f"{API}/releases/tags/{tag}"))
    names, page = {}, 1
    while True:
        lst = json.loads(api(f"{API}/releases/{rel['id']}/assets?per_page=100&page={page}"))
        for a in lst:
            names[a["name"]] = a["id"]
        if len(lst) < 100:
            return names
        page += 1


def live_manifest(tag="pack"):
    aid = release_assets(tag)["manifest.json"]
    return json.loads(api(f"{API}/releases/assets/{aid}", "application/octet-stream"))


def load(p):
    return json.load(open(p, encoding="utf-8"))


def check(man_path):
    m = load(man_path)
    out_dir = os.path.dirname(man_path)
    paths = [f["path"] for f in m["files"]]
    dup = sorted({p for p in paths if paths.count(p) > 1})
    if dup:
        sys.exit(f"[실패] 같은 경로가 두 번 들어 있다 — pack/client 와 pack/pack.json externals 에 둘 다 넣었는지 보세요: {dup}")
    have = set(release_assets("pack"))
    missing = []
    for f in m["files"]:
        u = f["url"]
        if u.startswith("http"):
            continue
        if not os.path.exists(os.path.join(out_dir, u)) and u not in have:
            missing.append(f["path"])
    if missing:
        sys.exit(f"[실패] 받을 곳이 없는 파일: {missing} — externals 의 큰 jar 는 pack 릴리스에 먼저 올라가 있어야 합니다")
    mods = [p for p in paths if p.startswith("mods/")]
    if len(mods) < 20:
        sys.exit(f"[실패] 모드가 {len(mods)}개뿐 — 폴더를 통째로 지운 커밋 아닌지 확인하세요(안전장치, 기준 20개)")
    print(f"[검사 통과] 파일 {len(paths)}개 · 모드 {len(mods)}개 · 겹침 0 · 받을 곳 없는 파일 0")


def pack2(man_path, out):
    m = load(man_path)
    files = []
    for f in m["files"]:
        url = f["url"] if f["url"].startswith("http") else REL + f["url"]
        e = {"path": f["path"], "sha1": f["sha1"], "size": f["size"], "url": url}
        if f.get("mode") == "once":
            e["mode"] = "once"
        files.append(e)
    man = {"format": 2, "channel": "main", "version": m.get("packVersion", "0"),
           "managed": m.get("managedDirs", ["mods"]), "files": files}
    os.makedirs(out, exist_ok=True)
    json.dump(man, open(os.path.join(out, "manifest.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print(f"pack2 목록 v{man['version']}: 파일 {len(files)}개")


def diff(man_path):
    new = load(man_path)
    old = live_manifest()
    a = {f["path"]: f["sha1"] for f in old["files"]}
    b = {f["path"]: f["sha1"] for f in new["files"]}
    added = sorted(set(b) - set(a)); gone = sorted(set(a) - set(b))
    changed = sorted(p for p in set(a) & set(b) if a[p] != b[p])
    head = [k for k in new if k not in ("files", "packVersion") and new.get(k) != old.get(k)]
    print(f"지금 올라간 판 {old.get('packVersion')} → 새 판 {new.get('packVersion')}")
    for name, lst in (("새로 들어감", added), ("빠짐", gone), ("바뀜", changed)):
        print(f"  {name} {len(lst)}개")
        for p in lst:
            print("    -", p)
    print(f"  머리 칸(이름 · 배너 · 런처 판 등) 바뀜: {head or '없음'}")
    with open(os.environ.get("GITHUB_STEP_SUMMARY", os.devnull), "a", encoding="utf-8") as s:
        s.write(f"### 런처 묶음 {old.get('packVersion')} → {new.get('packVersion')}\n\n")
        for name, lst in (("새로 들어감", added), ("빠짐", gone), ("바뀜", changed)):
            s.write(f"- {name} {len(lst)}개" + "".join(f"\n  - `{p}`" for p in lst) + "\n")
        s.write(f"- 머리 칸 바뀜: {head or '없음'}\n")


if __name__ == "__main__":
    cmd = sys.argv[1]
    {"check": lambda: check(sys.argv[2]), "pack2": lambda: pack2(sys.argv[2], sys.argv[3]),
     "diff": lambda: diff(sys.argv[2])}[cmd]()
