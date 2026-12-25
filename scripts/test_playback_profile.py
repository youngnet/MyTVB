import unittest
from playback_profile import compare, profile


def event(step, elapsed, trace="private", extra=""):
    return f"PLAYBACK_TRACE trace={trace} step={step} +{elapsed}ms {extra} title=private url=https://private"


class ProfileTest(unittest.TestCase):
    def test_ignores_dwell_repaint_and_identifiers(self):
        result = profile([event("card_click", 0), event("playback_intent_created", 9000),
                          event("first_frame", 9001), event("playinfo_ready", 9100),
                          event("warm_reuse_prepare", 9120), event("first_frame", 9200),
                          event("first_frame", 10400), event("continuation_play", 12000)], "low")
        self.assertNotIn("private", str(result))
        row, = result
        self.assertEqual(row["scene"], "manual")
        self.assertEqual(row["milliseconds"]["total"]["p90"], 200)
        self.assertEqual(row["milliseconds"]["ready_to_prepare"]["median"], 20)

    def test_results_and_routes(self):
        lines = [event("live_switch", 0, "a"), event("live_switch", 1, "b"),
                 event("live_webview", 10, "b"), event("first_frame", 20, "b"),
                 event("startup_failed", 100, "a"), event("play_confirm", 0, "c", "source=CONTINUATION"),
                 event("startup_cancelled", 3, "c"), event("play_confirm", 1, "d")]
        rows = {r["scene"]: r for r in profile(lines, "4k")}
        self.assertEqual(rows["live_webview"]["success"], 1)
        self.assertEqual(rows["live_direct"]["failed"], 1)
        self.assertEqual(rows["auto"]["cancelled"], 1)
        self.assertEqual(rows["manual"]["missing"], 1)

    def test_p90_and_cancelled_samples(self):
        lines = []
        for n in range(1, 11):
            lines.extend([event("play_confirm", 0, n), event("player_prepare_called", 1, n),
                          event("first_frame", n, n)])
        lines.extend([event("play_confirm", 0), event("startup_cancelled", 70)])
        row, = profile(lines, "low")
        self.assertEqual(row["attempts"], 11)
        self.assertEqual(row["milliseconds"]["total"], {"n": 10, "median": 5.5, "p90": 9})

    def test_startup_guard_counts_stop_at_first_frame(self):
        row, = profile([event("play_confirm", 0), event("player_prepare_called", 1),
                        event("zero_frame_rescue", 2), event("zero_frame_rescue", 3),
                        event("quality_stepdown", 4), event("first_frame", 5),
                        event("quality_stepdown", 6)], "low")
        self.assertEqual((row["zero_frame_rescue"], row["quality_stepdown"]), (2, 1))

    def test_comparison_requires_enough_matched_samples_and_no_regressions(self):
        def run(n, slow=1000, fast=500):
            lines = []
            for i in range(n):
                for step, elapsed in [("play_confirm", slow), ("live_switch", fast)]:
                    trace = f"{step}-{i}"
                    lines += [event(step, 0, trace), event("player_prepare_called", 1, trace),
                              event("first_frame", elapsed, trace)]
            return profile(lines, "low")
        for n, status in [(9, "insufficient"), (10, "screening"), (30, "threshold_met")]:
            summary = compare(run(n), run(n, 850, 525))
            self.assertEqual({r["status"] for r in summary["comparison"]}, {status})
        self.assertFalse(compare([], [])["thresholds_met"])
        baseline = run(30)
        self.assertTrue(compare(baseline, run(30, 850, 525))["thresholds_met"])
        for candidate in [run(30, 851), run(30, 800, 526), run(31, 800), run(30, 800)[:1]]:
            self.assertFalse(compare(baseline, candidate)["thresholds_met"])
        for key in ("failed", "missing", "zero_frame_rescue", "quality_stepdown"):
            candidate = run(30, 800)
            candidate[0][key] += 1
            self.assertFalse(compare(baseline, candidate)["thresholds_met"])
