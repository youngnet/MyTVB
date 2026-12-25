"""汇总单机同一轮静置数据与专用日志。只输出数值、状态和固定枚举。"""
import argparse
from collections import Counter, defaultdict
import csv
import json
import math
from pathlib import Path
import re
from statistics import median

ROUNDS = ("round_5", "round_10", "round_20")
METRICS = ("total_pss_kb", "java_kb", "native_kb", "graphics_kb",
           "views", "activities", "webviews", "threads")
WRITE = re.compile(r"\bsettings_write type=(STRING|SET|INT|LONG|BOOLEAN|REMOVE) main=(true|false) \+(\d+)ms\b")
PLAYER = re.compile(r"\bplayer_state (main|kids|preview)=(created|released)\b")


def checkpoints(rows):
    samples = [row for row in rows if row.get("label") in ROUNDS]
    if tuple(row["label"] for row in samples) != ROUNDS:
        return {"status": "incomplete_rounds"}
    for key in ("pid", "top", "idle_seconds", "gc"):
        values = {row.get(key) for row in samples}
        if len(values) != 1 or not samples[0].get(key) or "unknown" in values:
            return {"status": "check_" + key}
    if samples[0]["gc"] != "no":
        return {"status": "forced_gc"}
    metrics = {}
    growing = []
    missing = []
    for key in METRICS:
        values = [row.get(key) or "" for row in samples]
        if not all(value.isdecimal() for value in values):
            missing.append(key)
            continue
        numbers = list(map(int, values))
        metrics[key] = numbers
        if numbers[0] < numbers[1] < numbers[2]:
            growing.append(key)
    result = {"status": "review" if growing or missing else "no_monotonic_growth",
              "metrics": metrics, "growing": growing, "missing": missing}
    for key in ("main_player", "kid_player", "kid_preview"):
        result[key] = [row[key] if row.get(key) in ("created", "released") else "unknown" for row in samples]
    return result


def events(lines):
    durations = defaultdict(list)
    players = defaultdict(Counter)
    for line in lines:
        write = WRITE.search(line)
        if write:
            kind, main, elapsed = write.groups()
            durations[(kind, main)].append(int(elapsed))
        player = PLAYER.search(line)
        if player:
            players[player[1]][player[2]] += 1
    writes = []
    for (kind, main), values in sorted(durations.items()):
        values.sort()
        writes.append(dict(kind=kind, main=main == "true", n=len(values), median_ms=median(values),
                           p90_ms=values[math.ceil(.9 * len(values)) - 1], max_ms=values[-1]))
    return {"settings_writes": writes, "players": players}


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("run", type=Path, help="memprof 轮次目录")
    args = parser.parse_args()
    result = {}
    data = args.run / "checkpoints.csv"
    log = args.run / "logcat.txt"
    if not data.exists() and not log.exists():
        parser.error("缺少 checkpoints.csv 和 logcat.txt")
    if data.exists():
        with data.open(encoding="utf-8", newline="") as stream:
            result["checkpoints"] = checkpoints(csv.DictReader(stream))
    if log.exists():
        with log.open(encoding="utf-8", errors="replace") as stream:
            result.update(events(stream))
    print(json.dumps(result, indent=2))
