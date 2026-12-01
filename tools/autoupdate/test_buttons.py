"""op 버튼 흐름 시험(가짜 RCON) — 실제 서버 · 저장소를 건드리지 않는다.
  python3 test_buttons.py   (autoupdate.py 옆에서)
대조군: 버튼을 안 누르면 적용이 불리지 않아야 하고, 15분 안에는 다시 묻지 않아야 한다."""
import json, os, sys, tempfile, time
from pathlib import Path
here = Path(__file__).resolve().parent
tmp = Path(tempfile.mkdtemp())
cfg = tmp / "cfg.json"
srv = tmp / "srv"; srv.mkdir()
(srv / "server.properties").write_text("rcon.port=1\nrcon.password=x\n")
(srv / "ops.json").write_text(json.dumps([{"name": "OpA"}, {"name": "OpB"}]))
cfg.write_text(json.dumps({"name": "mock", "server_dir": str(srv), "unit": "none", "allowed": str(tmp / "al.txt")}))
sys.argv = ["x", "--config", str(cfg)]
sys.path.insert(0, str(here))
import autoupdate as au
au.WORK = tmp / "work"; au.STATE = au.WORK / "state.json"; au.LOG = au.WORK / "log"; au.WORK.mkdir()

sent, scores, applied = [], {}, []
online = ["OpA", "Guest"]
def fake_rcon(*cmds):
    out = []
    for c in cmds:
        sent.append(c)
        if c == "list":
            out.append(f"There are {len(online)} of a max of 100 players online: " + ", ".join(online))
        elif c.startswith("scoreboard players get "):
            n = c.split()[3]
            out.append(f"{n} has {scores[n]} [{au.OBJ}]" if n in scores else f"Can't get value of {au.OBJ} for {n}; none is set")
        elif c.startswith("scoreboard players set "):
            scores[c.split()[3]] = int(c.split()[5]); out.append("ok")
        else:
            out.append("ok")
    return out
au.rcon = fake_rcon
au.fetch = lambda: "S2"
au.apply = lambda st, by: applied.append(by)
au.save_state({"applied": "S1", "pending": {"sha": "S2", "plan": [["piratepvp-0.18.4.jar", ["piratepvp-0.18.3.jar"]]],
               "staged": "/x", "actor": "summim", "client_jars": [], "asked": {}, "snooze": 0}})
fails = []
def check(cond, msg):
    print(("통과 " if cond else "실패 ") + msg)
    if not cond: fails.append(msg)

au.tick()
asks = [c for c in sent if c.startswith("tellraw")]
check(len(asks) == 1 and asks[0].startswith("tellraw OpA "), "접속한 op(OpA)에게만 묻는다 — 손님 · 오프라인 op 에게는 안 보냄")
j = json.loads(asks[0].split(" ", 2)[2])
cmds = [p["clickEvent"]["value"] for p in j if "clickEvent" in p]
check(cmds == [f"/trigger {au.OBJ} set 1", f"/trigger {au.OBJ} set 2"], "버튼 둘 = /trigger set 1(지금) · set 2(30분 뒤)")
check(any(c == f"scoreboard players enable OpA {au.OBJ}" for c in sent), "op 에게만 trigger 를 켠다")
check(not applied, "대조군: 안 누르면 적용 안 함")
sent.clear(); au.tick()
check(not [c for c in sent if c.startswith("tellraw")], "15분 안에는 다시 묻지 않는다")
scores["OpA"] = 2; sent.clear(); au.tick()
st = au.load_state()
check(st["pending"]["snooze"] > time.time() + 1700 and not applied, "[30분 뒤] → 30분 미룸 · 적용 안 함")
check(scores["OpA"] == 0, "누른 값은 0 으로 되돌린다")
st["pending"]["snooze"] = 0; au.save_state(st)
scores["OpA"] = 1; au.tick()
check(applied == ["OpA"], "[지금 재시작] → 적용(누른 사람 OpA)")
scores["Guest"] = 1; applied.clear(); au.tick()
check(not applied, "op 아닌 사람의 점수는 안 본다")
print("결과:", "모두 통과" if not fails else f"실패 {len(fails)}")
sys.exit(1 if fails else 0)
