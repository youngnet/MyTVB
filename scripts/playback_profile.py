"""离线聚合 PLAYBACK_TRACE。原始行、标识和消息不进入汇总。"""
import argparse
from collections import Counter, defaultdict
import json
import math
import re
from statistics import median

EVENT = re.compile(r"\bPLAYBACK_TRACE trace=(\S+) step=(\w+) \+(\d+)ms\b")
PREPARE = {"player_prepare_called", "warm_reuse_prepare"}
START = {"playback_intent_created", "play_confirm", "live_switch", "load_video_info"}
TERMINAL = {"startup_failed": "failed", "startup_cancelled": "cancelled", "first_frame": "success"}


def samples(lines):
    traces = defaultdict(list)
    for line in lines:
        match = EVENT.search(line)
        if match:
            trace, step, ms = match.groups()
            traces[trace].append((step, int(ms), "source=CONTINUATION" in line[match.end():]))
    for events in traces.values():
        # 老日志中的 continuation_play 属于上一集，不能把上一集首帧归给下一集。
        start = next((e for e in events if e[0] in START), None)
        if not start:
            if any(e[0] in PREPARE or e[0] == "first_frame" for e in events):
                yield "unknown", "missing", {}
            continue  # 只打开详情，没有确认播放
        live = start[0] == "live_switch"
        scene = "live_direct" if live else "auto" if start[2] else "manual"
        ready = prepare = None
        status, segments = "missing", {}
        for step, at, _ in events:
            if at < start[1]:
                continue
            if step == "live_webview":
                scene = "live_webview"
                # 原生失败回落网页时，原生 prepare 不属于网页的渲染段。
                ready = prepare = None
            if step == "playinfo_ready" and ready is None and prepare is None:
                ready = at
            if step in PREPARE and prepare is None and (ready is None or at >= ready):
                prepare = at
            if step not in TERMINAL:
                continue
            if step == "first_frame":
                if prepare is None and scene != "live_webview":
                    continue  # 旧表面重绘或残缺日志
                if prepare is not None and at < prepare:
                    continue
                segments["total"] = at - start[1]
                if prepare is not None:
                    segments["prepare_to_frame"] = at - prepare
                    if ready is not None:
                        segments["confirm_to_ready"] = ready - start[1]
                        segments["ready_to_prepare"] = prepare - ready
                    else:
                        segments["confirm_to_prepare"] = prepare - start[1]
            status = TERMINAL[step]
            break
        yield scene, status, segments


def profile(lines, tier):
    counts = defaultdict(Counter)
    durations = defaultdict(lambda: defaultdict(list))
    for scene, status, segments in samples(lines):
        counts[scene][status] += 1
        for name, value in segments.items():
            durations[scene][name].append(value)
    result = []
    for scene, count in sorted(counts.items()):
        metrics = {}
        for name, values in durations[scene].items():
            values.sort()
            metrics[name] = dict(n=len(values), median=median(values), p90=values[math.ceil(.9 * len(values)) - 1])
        result.append(dict(device=tier, scene=scene, attempts=sum(count.values()),
                           success=count["success"], failed=count["failed"], cancelled=count["cancelled"],
                           missing=count["missing"], milliseconds=metrics))
    return result


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("log", type=argparse.FileType("r", encoding="utf-8", errors="replace"))
    parser.add_argument("--tier", choices=["low", "4k", "other"], required=True)
    args = parser.parse_args()
    print(json.dumps(profile(args.log, args.tier), indent=2))
