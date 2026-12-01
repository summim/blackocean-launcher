#!/usr/bin/env python3
"""해적 서버 자동 업데이트 감시 일꾼(geumu, systemd 타이머가 1분마다 한 번 부른다).

  저장소 summim/blackocean-launcher 의 pack/server/mods 가 바뀌면
  1) 그 push 의 런처 묶음 배포(Actions pack.yml)가 성공했고 push 한 사람이 allowed.txt 에 있는지 확인
  2) 새 jar 를 받아 검사(zip · neoforge.mods.toml)하고 대기
  3) 접속한 op 에게 채팅 버튼 [지금 재시작] [30분 뒤] — op 가 누르면 update_restart.sh 로 jar 교체 + 재시작
  4) 서버가 안 켜지면(또는 켜진 뒤 1분 안에 죽으면) 옛 jar 로 되돌리고 다시 켬

  python3 autoupdate.py [--config config.json]   — 한 번 돌기(타이머)
  python3 autoupdate.py status                    — 지금 상태 출력
  python3 autoupdate.py restart-now               — 대기 중인 업데이트를 지금 적용(op 버튼과 같음)
  python3 autoupdate.py unblock                   — 허용 명단 밖 · 실패로 막힌 판을 다시 보게(allowed.txt 를 고친 뒤)

바꾸는 것은 pack/server/mods 의 jar 뿐이다(설정 · 월드는 안 건드림). 저장소에서 jar 가 빠져도 서버에서 지우지 않는다.
같은 모드의 옛 jar 는 「이름 앞부분(판 번호 앞)」 이 같은 것으로 찾는다 — piratepvp-0.18.4.jar 는 piratepvp-*.jar 를 바꾼다.
"""
import fcntl, json, os, re, shutil, socket, struct, subprocess, sys, time, urllib.request, zipfile
from datetime import datetime
from pathlib import Path

HOME = Path(__file__).resolve().parent
CFG = json.load(open(sys.argv[sys.argv.index("--config") + 1] if "--config" in sys.argv else HOME / "config.json", encoding="utf-8"))
NAME = CFG["name"]                         # main · sandbox
SERVER = Path(CFG["server_dir"])
UNIT = CFG["unit"]
REPO_URL = CFG.get("repo_url", "https://github.com/summim/blackocean-launcher.git")
API = "https://api.github.com/repos/summim/blackocean-launcher"
BRANCH = CFG.get("branch", "main")
WORK = HOME / NAME
REPO = WORK / "repo"
STATE = WORK / "state.json"
LOG = WORK / "autoupdate.log"
ALLOWED = Path(CFG.get("allowed", HOME / "allowed.txt"))
OBJ = "pirates_update"
REMIND_SEC = CFG.get("remind_sec", 900)
SNOOZE_SEC = CFG.get("snooze_sec", 1800)
VER = re.compile(r"^(.+?)-(\d[\w.+\-]*)\.jar$")


def log(msg):
    WORK.mkdir(parents=True, exist_ok=True)
    line = f"{datetime.now():%Y-%m-%d %H:%M:%S} {msg}"
    print(line)
    with open(LOG, "a", encoding="utf-8") as f:
        f.write(line + "\n")


def load_state():
    try:
        return json.load(open(STATE, encoding="utf-8"))
    except FileNotFoundError:
        return {}


def save_state(s):
    tmp = STATE.with_suffix(".tmp")
    json.dump(s, open(tmp, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    os.replace(tmp, STATE)


def sh(*a, check=True, **kw):
    return subprocess.run(a, check=check, capture_output=True, text=True, **kw)


# ---------- RCON ----------
def props():
    return dict(l.split("=", 1) for l in (SERVER / "server.properties").read_text().splitlines() if "=" in l and not l.startswith("#"))


def rcon(*cmds):
    p = props()
    out = []
    def pkt(i, t, body):
        b = body.encode("utf-8") + b"\x00\x00"
        return struct.pack("<iii", len(b) + 8, i, t) + b
    def recv(s):
        n = struct.unpack("<i", s.recv(4))[0]
        data = b""
        while len(data) < n:
            data += s.recv(n - len(data))
        return struct.unpack("<i", data[:4])[0], data[8:-2].decode("utf-8", "replace")
    with socket.create_connection(("127.0.0.1", int(p["rcon.port"])), timeout=10) as s:
        s.sendall(pkt(1, 3, p["rcon.password"].strip()))
        if recv(s)[0] == -1:
            raise RuntimeError("rcon 인증 실패")
        for k, c in enumerate(cmds, 2):
            s.sendall(pkt(k, 2, c))
            out.append(recv(s)[1])
    return out


def online_ops():
    try:
        lst = rcon("list")[0]
    except Exception:
        return []
    names = lst.split(":", 1)[1].split(",") if ":" in lst else []
    names = [n.strip() for n in names if n.strip()]
    ops = {o["name"] for o in json.load(open(SERVER / "ops.json", encoding="utf-8"))}
    return [n for n in names if n in ops]


def tell(names, parts):
    if not names:
        return
    j = json.dumps(parts, ensure_ascii=False)
    try:
        rcon(*[f"tellraw {n} {j}" for n in names])
    except Exception as e:
        log(f"알림 못 보냄: {e}")


def head(txt):
    return [{"text": "[업데이트] ", "color": "gold", "bold": True}, {"text": txt, "color": "white", "bold": False}]


def ask(names, pend):
    jars = ", ".join(n for n, _ in pend["plan"])
    parts = head(f"새 서버 모드가 준비됐습니다 — {jars} (올린 사람 {pend['actor']}). 재시작할까요? ")
    parts += [
        {"text": "[지금 재시작]", "color": "green", "bold": True,
         "clickEvent": {"action": "run_command", "value": f"/trigger {OBJ} set 1"},
         "hoverEvent": {"action": "show_text", "contents": "30초 예고 뒤 서버를 재시작하고 jar 를 바꿉니다"}},
        {"text": " "},
        {"text": "[30분 뒤]", "color": "gray",
         "clickEvent": {"action": "run_command", "value": f"/trigger {OBJ} set 2"},
         "hoverEvent": {"action": "show_text", "contents": "30분 동안 묻지 않습니다"}},
    ]
    try:
        rcon(f"scoreboard objectives add {OBJ} trigger", *[f"scoreboard players enable {n} {OBJ}" for n in names])
    except Exception:
        pass
    tell(names, parts)


def read_buttons(names):
    """op 가 누른 버튼: 1 = 지금 · 2 = 30분 뒤. 읽은 뒤 0 으로 되돌리고 다시 누를 수 있게 한다."""
    got = {}
    for n in names:
        try:
            r = rcon(f"scoreboard players get {n} {OBJ}")[0]
        except Exception:
            continue
        m = re.search(r"has (\d+)", r)
        if m and int(m.group(1)) in (1, 2):
            got[n] = int(m.group(1))
            rcon(f"scoreboard players set {n} {OBJ} 0", f"scoreboard players enable {n} {OBJ}")
    return got


# ---------- 저장소 ----------
def fetch():
    if not (REPO / ".git").exists():
        REPO.parent.mkdir(parents=True, exist_ok=True)
        sh("git", "clone", "-q", "--filter=blob:none", "--no-checkout", "--branch", BRANCH, REPO_URL, str(REPO))
        sh("git", "-C", str(REPO), "sparse-checkout", "set", "pack/server")
    sh("git", "-C", str(REPO), "fetch", "-q", "origin", BRANCH)
    return sh("git", "-C", str(REPO), "rev-parse", f"origin/{BRANCH}").stdout.strip()


def server_jars_at(sha):
    r = sh("git", "-C", str(REPO), "ls-tree", "--name-only", f"{sha}:pack/server/mods", check=False)
    return sorted(x for x in r.stdout.split() if x.endswith(".jar")) if r.returncode == 0 else []


def api(url):
    req = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json", "User-Agent": "pirates-autoupdate"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read())


def allowed():
    try:
        return {l.strip().lower() for l in open(ALLOWED, encoding="utf-8") if l.strip() and not l.startswith("#")}
    except FileNotFoundError:
        return set()


def check_runs(since_sha, sha):
    """since_sha 뒤로 pack/server 를 바꾼 push 들의 묶음 배포가 끝났는지 · 올린 사람이 허용 명단에 있는지.
    돌려줌: ("wait"|"ok"|"blocked"|"failed", 올린 사람들, 설명)"""
    rng = f"{since_sha}..{sha}" if since_sha else sha
    commits = sh("git", "-C", str(REPO), "log", "--format=%H", rng, "--", "pack/server").stdout.split()
    if not commits:
        return "ok", [], "pack/server 변화 없음"
    runs = api(f"{API}/actions/workflows/pack.yml/runs?branch={BRANCH}&event=push&per_page=50")["workflow_runs"]
    by_sha = {r["head_sha"]: r for r in runs}
    # 그 커밋들을 담은 push 들 = 범위 안에서 실행(run)이 있는 head 커밋들
    ordered = sh("git", "-C", str(REPO), "log", "--format=%H", rng).stdout.split()
    pushes = [c for c in ordered if c in by_sha]
    if sha not in by_sha:
        return "wait", [], "마지막 push 의 묶음 배포가 아직 안 보임"
    ok_names = allowed()
    actors = []
    for c in pushes:
        r = by_sha[c]
        who = {r["actor"]["login"], r.get("triggering_actor", r["actor"])["login"]}
        actors += sorted(who)
        bad = [w for w in who if w.lower() not in ok_names]
        if bad:
            return "blocked", sorted(set(actors)), f"허용 명단에 없는 사람의 push: {', '.join(bad)} ({c[:7]})"
    last = by_sha[sha]
    if last["status"] != "completed":
        return "wait", sorted(set(actors)), "런처 묶음 배포 진행 중"
    if last["conclusion"] != "success":
        return "failed", sorted(set(actors)), f"런처 묶음 배포 실패({last['conclusion']}) — 서버는 안 바꿈"
    return "ok", sorted(set(actors)), "묶음 배포 성공"


def added_jars(since, sha):
    """since..sha 사이에 pack/server/mods 에 새로 들어온(추가 · 이름 바뀜) jar 만.
    저장소 전체와 서버를 맞추지 않는다 — 손으로 넣은 새 판을 저장소의 옛 판으로 되돌리던 일(12-01 20:57 sharkbite 0.8.4 → 0.8.3)을 막는다."""
    r = sh("git", "-C", str(REPO), "diff", "--diff-filter=AR", "--name-only", since, sha, "--", "pack/server/mods")
    return sorted(Path(x).name for x in r.stdout.split() if x.endswith(".jar"))


def plan_for(sha, jars):
    """[(새 jar, [바꿀 옛 jar…])] — 서버에 이미 같은 이름이 있으면 건너뛴다."""
    have = [p.name for p in (SERVER / "mods").glob("*.jar")]
    plan = []
    for j in jars:
        if j in have:
            continue
        m = VER.match(j)
        pre = m.group(1) if m else j[:-4]
        olds = [h for h in have if (VER.match(h) or [None, h[:-4]])[1] == pre]
        plan.append((j, olds))
    return plan


def stage(sha, plan):
    d = WORK / "staged" / sha[:12]
    d.mkdir(parents=True, exist_ok=True)
    for j, _ in plan:
        out = d / j
        if not out.exists():
            blob = subprocess.run(["git", "-C", str(REPO), "show", f"{sha}:pack/server/mods/{j}"], check=True, capture_output=True).stdout
            out.write_bytes(blob)
        if not zipfile.is_zipfile(out):           # 검사: 깨진 zip · 모드가 아닌 jar 를 막는다
            raise RuntimeError(f"{j}: jar(zip) 파일이 아님")
        with zipfile.ZipFile(out) as z:
            bad = z.testzip()
            if bad:
                raise RuntimeError(f"{j}: zip 이 깨짐({bad})")
            if not any(n in z.namelist() for n in ("META-INF/neoforge.mods.toml", "META-INF/mods.toml")):
                raise RuntimeError(f"{j}: NeoForge 모드가 아님(META-INF/neoforge.mods.toml 없음)")
    return d


# ---------- 재시작 · 되돌리기 ----------
def alive_after(sec=60):
    t = time.time()
    while time.time() - t < sec:
        if sh("systemctl", "is-active", UNIT, check=False).stdout.strip() != "active":
            return False
        time.sleep(5)
    log_txt = (SERVER / "logs/latest.log").read_text(errors="replace")[-200000:]
    return "Done (" in log_txt and "---- Minecraft Crash Report ----" not in log_txt


def apply(st, by):
    pend = st["pending"]
    d = Path(pend["staged"])
    client = any(j in (pend.get("client_jars") or []) for j, _ in pend["plan"])
    args = ["bash", str(SERVER / "tools/update_restart.sh"), "30", f"서버 업데이트({', '.join(j for j, _ in pend['plan'])})"]
    if client:
        args.append("--client")
    for j, olds in pend["plan"]:
        args += ["--swap", str(d / j), olds[0] if olds else ""]
        for o in olds[1:]:
            args += ["--swap", "", o]
    log(f"적용 시작({by}): {pend['plan']} client={client}")
    env = dict(os.environ, UNIT=UNIT)
    r = subprocess.run(args, capture_output=True, text=True, env=env)
    log(f"update_restart: rc={r.returncode} {r.stdout.strip()[-300:]}")
    ok = r.returncode == 0 and alive_after(60)
    if ok:
        log(f"성공: {pend['sha'][:7]}")
        st["applied"] = pend["sha"]
        st.pop("pending", None)
        save_state(st)
        time.sleep(20)
        tell(online_ops(), head(f"서버 업데이트 끝 — {', '.join(j for j, _ in pend['plan'])}"))
        return True
    rollback(pend)
    st["failed"] = pend["sha"]
    st.pop("pending", None)
    save_state(st)
    time.sleep(20)
    tell(online_ops(), head(f"서버 업데이트 실패 — 옛 jar 로 되돌렸습니다({', '.join(j for j, _ in pend['plan'])}). 기록: {LOG}"))
    return False


def rollback(pend):
    log("되돌리기 시작")
    sh("sudo", "-n", "systemctl", "stop", UNIT, check=False)
    fail = WORK / "failed" / pend["sha"][:12]
    sh("sudo", "-n", "mkdir", "-p", str(fail))
    removed = SERVER / f"mods-removed-{datetime.now():%Y%m%d}"
    for j, olds in pend["plan"]:
        if (SERVER / "mods" / j).exists():
            sh("sudo", "-n", "mv", str(SERVER / "mods" / j), str(fail / j), check=False)
        for o in olds:
            src = removed / o
            if src.exists():
                sh("sudo", "-n", "mv", str(src), str(SERVER / "mods" / o), check=False)
    t0 = time.time()
    sh("sudo", "-n", "systemctl", "start", UNIT, check=False)
    for _ in range(120):
        time.sleep(2)
        lg = SERVER / "logs/latest.log"
        if lg.exists() and lg.stat().st_mtime >= t0 and "Done (" in lg.read_text(errors="replace"):
            log("되돌린 판으로 다시 켜짐")
            return
    log("되돌린 뒤에도 켜짐 확인 실패 — 사람이 봐야 함")


# ---------- 한 번 돌기 ----------
def tick(force=False):
    st = load_state()
    sha = fetch()
    if "applied" not in st:                 # 처음 켤 때: 지금 저장소 상태를 이미 적용된 것으로 본다(서버를 건드리지 않는다)
        st["applied"] = sha
        save_state(st)
        log(f"처음 시작 — 기준 {sha[:7]}")
        return
    pend = st.get("pending")
    if (not pend or pend["sha"] != sha) and sha not in (st.get("applied"), st.get("failed"), st.get("blocked")):
        state, actors, why = check_runs(st.get("applied"), sha)
        if state == "wait":
            return
        if state in ("blocked", "failed"):
            st[state] = sha
            st.pop("pending", None)
            save_state(st)
            log(f"{state}: {why}")
            tell(online_ops(), head(f"서버 업데이트를 안 했습니다 — {why}"))
            return
        jars = added_jars(st["applied"], sha)
        if jars and not actors:
            st["blocked"] = sha; st.pop("pending", None); save_state(st)
            log("blocked: 올린 사람을 확인 못 함 — 안 바꿈")
            tell(online_ops(), head("서버 업데이트를 안 했습니다 — 올린 사람을 확인 못 했습니다"))
            return
        plan = plan_for(sha, jars)
        if not plan:
            st["applied"] = sha
            st.pop("pending", None)
            save_state(st)
            log(f"서버 jar 바뀐 것 없음 — 기준 {sha[:7]}")
            return
        try:
            d = stage(sha, plan)
        except Exception as e:
            st["failed"] = sha
            save_state(st)
            log(f"검사 실패: {e}")
            tell(online_ops(), head(f"서버 업데이트를 안 했습니다 — {e}"))
            return
        client_jars = sh("git", "-C", str(REPO), "ls-tree", "--name-only", f"{sha}:pack/client/mods", check=False).stdout.split()
        st["pending"] = pend = {"sha": sha, "plan": plan, "staged": str(d), "actor": ", ".join(actors) or "?",
                                "client_jars": client_jars, "asked": {}, "snooze": 0}
        save_state(st)
        log(f"대기: {sha[:7]} {plan} (올린 사람 {pend['actor']})")
    if not pend:
        return
    if force:
        apply(st, "명령어")
        return
    ops = online_ops()
    pressed = read_buttons(ops)
    if 1 in pressed.values():
        who = next(n for n, v in pressed.items() if v == 1)
        tell(ops, head(f"{who} 님이 재시작을 골랐습니다 — 30초 뒤 재시작합니다"))
        apply(st, who)
        return
    if 2 in pressed.values():
        who = next(n for n, v in pressed.items() if v == 2)
        pend["snooze"] = time.time() + SNOOZE_SEC
        tell(ops, head(f"{who} 님이 30분 뒤로 미뤘습니다"))
    now = time.time()
    if now >= pend.get("snooze", 0):
        due = [n for n in ops if now - pend["asked"].get(n, 0) >= REMIND_SEC]
        if due:
            ask(due, pend)
            for n in due:
                pend["asked"][n] = now
    save_state(st)


def main():
    WORK.mkdir(parents=True, exist_ok=True)
    with open(WORK / "lock", "w") as lk:
        try:
            fcntl.flock(lk, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return                              # 앞 회차(재시작 중)가 아직 도는 중
        cmd = next((a for a in sys.argv[1:] if not a.startswith("--") and not a.endswith(".json")), "tick")
        if cmd == "status":
            print(json.dumps(load_state(), ensure_ascii=False, indent=1))
        elif cmd == "restart-now":
            tick(force=True)
        elif cmd == "unblock":                  # 막힌(허용 명단 밖 · 실패) 판을 다시 보게 — 명단을 고친 뒤
            st = load_state()
            for k in ("blocked", "failed"):
                st.pop(k, None)
            save_state(st)
            log("막힘 풀기 — 다음 회차에 다시 확인")
        else:
            try:
                tick()
            except Exception as e:
                log(f"오류: {type(e).__name__}: {e}")


if __name__ == "__main__":
    main()
