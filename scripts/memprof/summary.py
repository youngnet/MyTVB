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
SOURCE = r"(SETTINGS|SESSION|CDN|PROGRESS|LEGACY)"
KIND = r"(STRING|SET|INT|LONG|BOOLEAN|REMOVE)"
OUTCOME = re.compile(r" source=" + SOURCE + r" ok=(true|false)(?: flush=(true|false))?\b")
REQUEST = re.compile(r"\bsettings_(request|migrated) source=" + SOURCE + r" type=" + KIND + r"\b")
SKIP = re.compile(r"\bsettings_skip type=" + KIND + r" source=" + SOURCE + r"\b")
PLAYER = re.compile(r"\bplayer_state (main|kids|preview)=(created|released)\b")
STARTUP = re.compile(
    r"\bSTARTUP_TRACE run=([0-9]{1,10}-[0-9]{1,19}) "
    r"step=(APP|MAIN|SETTINGS_WAIT|SESSION_LOAD|SHELL|FEED|CARDS|OTHER|FAILED|CANCELLED|FOCUS|BANNER|BANNER_FAILED) "
    r"ms=([0-9]{1,12})(?=\s|$)"
)
TIMELINE = ("APP", "MAIN", "SHELL", "FEED", "CARDS")
STARTUP_TERMINALS = ("CARDS", "OTHER", "FAILED", "CANCELLED")
SPOTLIGHT_STEPS = ("FOCUS", "BANNER", "BANNER_FAILED")


def startup_summary(runs):
    """只对阶段完整且有序的首次推荐页启动统计分位数，不输出进程编号。"""
    outcomes = Counter()
    samples = defaultdict(list)
    for marks in runs.values():
        outcome = next((key for key in STARTUP_TERMINALS if key in marks), None)
        if outcome in ("OTHER", "FAILED", "CANCELLED"):
            outcomes[outcome.lower()] += 1
            continue
        if not all(key in marks for key in TIMELINE + ("SETTINGS_WAIT", "SESSION_LOAD")):
            outcomes["incomplete"] += 1
            continue
        timeline = [marks[key] for key in TIMELINE]
        if timeline != sorted(timeline) or marks["SETTINGS_WAIT"] + marks["SESSION_LOAD"] > marks["SHELL"]:
            outcomes["invalid"] += 1
            continue
        outcomes["complete"] += 1
        for key in TIMELINE + ("SETTINGS_WAIT", "SESSION_LOAD"):
            samples[key.lower()].append(marks[key])
        samples["shell_to_feed"].append(marks["FEED"] - marks["SHELL"])
        samples["feed_to_cards"].append(marks["CARDS"] - marks["FEED"])
        # 横屏附加阶段可能在 CARDS 前后到达。缺失不补零，失败展示的占位图单列。
        for key in SPOTLIGHT_STEPS:
            if key in marks and marks[key] >= marks["FEED"]:
                samples[key.lower()].append(marks[key])
                if key == "FOCUS":
                    samples["interactive"].append(max(marks[key], marks["CARDS"]))
    timings = {}
    for key, values in samples.items():
        values.sort()
        timings[key] = dict(n=len(values), median_ms=median(values),
                            p90_ms=values[math.ceil(.9 * len(values)) - 1], max_ms=values[-1])
    return {"runs": len(runs), "outcomes": dict(outcomes), "timings": timings}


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
    counts = defaultdict(Counter)
    starts = defaultdict(dict)
    for line in lines:
        startup = STARTUP.search(line)
        if startup:
            run, step, elapsed = startup.groups()
            marks = starts[run]
            terminal = next((key for key in STARTUP_TERMINALS if key in marks), None)
            if step in ("BANNER", "BANNER_FAILED") and ("BANNER" in marks or "BANNER_FAILED" in marks):
                continue
            if terminal is None or (terminal == "CARDS" and step in SPOTLIGHT_STEPS):
                marks.setdefault(step, int(elapsed))
            continue
        write = WRITE.search(line)
        if write:
            kind, main, elapsed = write.groups()
            outcome = OUTCOME.match(line, write.end())
            source, ok, flush = outcome.groups() if outcome else ("UNKNOWN", "unknown", None)
            counts[source, kind][{"true": "committed", "false": "failed", "unknown": "unclassified"}[ok]] += 1
            if flush == "true":
                counts[source, kind]["background_flushes"] += 1
            durations[(kind, main, source, ok)].append(int(elapsed))
        request = REQUEST.search(line)
        if request:
            counts[request[2], request[3]]["requested" if request[1] == "request" else "committed"] += 1
        skip = SKIP.search(line)
        if skip:
            counts[skip[2], skip[1]]["skipped"] += 1
        player = PLAYER.search(line)
        if player:
            players[player[1]][player[2]] += 1
    writes = []
    for (kind, main, source, ok), values in sorted(durations.items()):
        values.sort()
        writes.append(dict(kind=kind, source=source, ok=ok, main=main == "true", n=len(values), median_ms=median(values),
                           p90_ms=values[math.ceil(.9 * len(values)) - 1], max_ms=values[-1]))
    totals = [dict(source=source, kind=kind, **values) for (source, kind), values in sorted(counts.items())]
    report = {"settings_counts": totals, "settings_writes": writes, "players": players}
    if starts:
        report["startup"] = startup_summary(starts)
    return report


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
