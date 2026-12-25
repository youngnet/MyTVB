import unittest
from playback_profile import profile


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
