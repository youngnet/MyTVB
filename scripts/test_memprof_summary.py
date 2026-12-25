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
