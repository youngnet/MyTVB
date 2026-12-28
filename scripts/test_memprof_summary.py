import unittest
from memprof.summary import checkpoints, events, METRICS, ROUNDS


class MemorySummaryTest(unittest.TestCase):
    def setUp(self):
        self.rows = [dict(label=label, top="test/page", pid="52", idle_seconds="60", gc="no",
                          **{key: "0" for key in METRICS}) for label in ROUNDS]

    def test_requires_comparable_samples(self):
        self.assertEqual(checkpoints(self.rows)["status"], "no_monotonic_growth")
        self.assertEqual(checkpoints(self.rows[:2])["status"], "incomplete_rounds")
        for key in ("pid", "top", "idle_seconds", "gc"):
            rows = self.rows[:2] + [dict(self.rows[2], **{key: "changed"})]
            self.assertEqual(checkpoints(rows)["status"], "check_" + key)

    def test_unknown_is_not_zero_and_growth_is_not_a_leak_verdict(self):
        for row, size in zip(self.rows, ["10", "11", "12"]):
            row.update(java_kb=size, graphics_kb="unknown", kid_preview="released")
        result = checkpoints(self.rows)
        self.assertEqual(result["growing"], ["java_kb"])
        self.assertEqual(result["missing"], ["graphics_kb"])
        self.assertEqual(result["kid_preview"], ["released"] * 3)
        self.assertNotIn("test/page", str(result))

    def test_only_known_events_are_reported(self):
        report = events(["player_state kids=created", "player_state kids=released",
                         "settings_write type=STRING main=true +19ms title=private",
                         "settings_write type=STRING main=false +11ms",
                         "settings_write type=private main=true +190ms"])
        self.assertNotIn("private", str(report))
        self.assertEqual(report["players"]["kids"], {"created": 1, "released": 1})
        self.assertEqual({r["main"]: r["p90_ms"] for r in report["settings_writes"]}, {True: 19, False: 11})

    def test_settings_report_separates_requests_skips_background_and_failures(self):
        report = events(["settings_request source=CDN type=STRING"] * 9 + [
            "settings_write type=STRING main=false +25ms source=CDN ok=true flush=true",
            "settings_write type=STRING main=false +7ms source=CDN ok=false flush=false",
            "settings_request source=SESSION type=SET",
            "settings_skip type=SET source=SESSION",
            "settings_request source=LEGACY type=REMOVE",
            "settings_migrated source=LEGACY type=REMOVE",
            "settings_request source=secret type=STRING",
            "settings_write type=STRING main=false +13ms source=secret ok=true",
        ])
        self.assertNotIn("secret", str(report))
        counters = {row["source"]: row for row in report["settings_counts"]}
        self.assertEqual(counters["CDN"], dict(kind="STRING", source="CDN", requested=9,
                                                committed=1, failed=1, background_flushes=1))
        self.assertEqual(counters["SESSION"]["skipped"], 1)
        self.assertEqual(counters["LEGACY"]["committed"], 1)
        self.assertEqual(counters["UNKNOWN"]["unclassified"], 1)

    def test_progress_writes_and_redundant_updates_are_counted_separately(self):
        report = events(["settings_request source=PROGRESS type=STRING"] * 2 + [
            "settings_write type=STRING main=true +1ms source=PROGRESS ok=true flush=false",
            "settings_skip type=STRING source=PROGRESS",
            "settings_write type=STRING main=false +2ms source=CDN ok=true flush=true",
        ])
        counters = {row["source"]: row for row in report["settings_counts"]}
        self.assertEqual(counters["PROGRESS"]["requested"], 2)
        self.assertEqual(counters["PROGRESS"]["committed"], 1)
        self.assertEqual(counters["PROGRESS"]["skipped"], 1)
        self.assertEqual(counters["CDN"]["committed"], 1)


class StartupSummaryTest(unittest.TestCase):
    @staticmethod
    def sample(run, draw=100, **changes):
        marks = dict(APP=5, MAIN=9, SETTINGS_WAIT=0, SESSION_LOAD=4, SHELL=20, FEED=60, CARDS=draw)
        marks.update(changes)
        return [f"I MyTVBProfile: STARTUP_TRACE run={run} step={step} ms={ms}"
                for step, ms in marks.items() if ms is not None]

    def test_only_complete_runs_contribute_to_median_and_nearest_rank_p90(self):
        lines = []
        for n in range(1, 11):
            lines += self.sample(f"11-{n}", draw=100 + n)
        lines += self.sample("12-1", draw=None)
        lines += self.sample("12-2", draw=30)
        lines += self.sample("12-3", SESSION_LOAD=999)
        report = events(lines)["startup"]
        self.assertEqual(report["runs"], 13)
        self.assertEqual(report["outcomes"], {"complete": 10, "incomplete": 1, "invalid": 2})
        self.assertEqual(report["timings"]["cards"], dict(n=10, median_ms=105.5, p90_ms=109, max_ms=110))
        self.assertEqual(report["timings"]["shell_to_feed"]["median_ms"], 40)
        self.assertEqual(report["timings"]["feed_to_cards"]["median_ms"], 45.5)
        self.assertEqual(report["timings"]["settings_wait"]["p90_ms"], 0)

    def test_first_terminal_event_wins_and_outcomes_remain_separate(self):
        lines = []
        for n, terminal in enumerate(("OTHER", "FAILED", "CANCELLED")):
            lines.append(f"STARTUP_TRACE run=42-{n} step={terminal} ms=11")
            lines += self.sample(f"42-{n}")
        report = events(lines)["startup"]
        self.assertEqual(report["timings"], {})
        self.assertEqual(report["outcomes"], {"other": 1, "failed": 1, "cancelled": 1})

    def test_remote_focus_and_banner_are_optional_and_independent_of_the_first_draw(self):
        lines = self.sample("21-1", draw=100, FOCUS=84, BANNER=182)
        lines += self.sample("21-2", draw=None, BANNER_FAILED=89, FOCUS=120)
        lines += ["STARTUP_TRACE run=21-2 step=CARDS ms=90", "STARTUP_TRACE run=21-2 step=BANNER ms=296"]
        lines += self.sample("21-3", draw=95)
        lines += self.sample("21-4", draw=None, FOCUS=63, BANNER=91)
        report = events(lines)["startup"]
        self.assertEqual(report["outcomes"], {"complete": 3, "incomplete": 1})
        times = report["timings"]
        self.assertEqual(times["focus"]["n"], 2)
        self.assertEqual(times["interactive"]["median_ms"], 110)
        self.assertEqual(times["banner"]["n"], 1)
        self.assertEqual(times["banner"]["p90_ms"], 182)
        self.assertEqual(times["banner_failed"]["n"], 1)

    def test_interleaved_duplicate_and_private_fields_are_not_reproduced(self):
        first = self.sample("31-515", draw=100)
        second = self.sample("32-515", draw=200)
        lines = ["STARTUP_TRACE run=secret step=CARDS ms=80",
                 "STARTUP_TRACE run=26-601 step=private ms=100",
                 "STARTUP_TRACE run=33-602 step=APP ms=-1",
                 "STARTUP_TRACE run=34-602 step=APP ms=1x"]
        self.assertNotIn("startup", events(lines))
        for a, b in zip(first, second):
            lines.extend((a, b, a + " title=private"))
        report = events(lines)["startup"]
        self.assertEqual(report["runs"], 2)
        self.assertEqual(report["timings"]["cards"]["median_ms"], 150)
        self.assertNotIn("private", str(report))
        self.assertNotIn("31-515", str(report))
