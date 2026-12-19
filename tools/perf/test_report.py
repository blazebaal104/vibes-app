import json
import tempfile
import unittest
from pathlib import Path

from report import SCROLL, LIMITS, check, collect, markdown


class PerfTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.directory = Path(folder.name)
        self.data = {"context": {"build": {"version": {"sdk": 34}}}, "benchmarks": [
            {"name": name, "metrics": {
                "timeToInitialDisplayMs": {"runs": [15, 11, 12, 8, 24]},
                "timeToFullDisplayMs": {"runs": [20] * 5}}}
            for name in ("cold", "warm")
        ] + [
            {"name": name, "sampledMetrics": {
                "frameDurationCpuMs": {"runs": [list(range(1, 101))] * 3},
                "frameOverrunMs": {"runs": [[-1, 0, 0, 1] * 25] * 3}}}
            for name in SCROLL
        ]}
        (self.directory / "open").write_text("".join(
            f"READY {name}{suffix} 120.5\n" * 3
            for name in ("artist", "album", "player") for suffix in ("", "-http")))
        (self.directory / "pss").write_text("102400")

    def read(self):
        (self.directory / "metrics.json").write_text(json.dumps(self.data))
        return collect(self.directory)

    def test_stats(self):
        stats = self.read()
        self.assertEqual(stats["cold.initial"], 12)
        self.assertEqual(stats["chat.p90"], 90)
        self.assertEqual(stats["search.late"], 75)
        self.assertEqual(stats["library.total"], 300)
        self.assertEqual(stats["pssMiB"], 100)

    def test_limit(self):
        stats = self.read()
        baseline = markdown(stats, "test")
        for key in LIMITS:
            check({**stats, key: stats[key] * 1.10}, baseline)
            with self.assertRaises(SystemExit):
                check({**stats, key: stats[key] * 1.101}, baseline)

    def test_incomplete(self):
        del self.data["benchmarks"][0]
        with self.assertRaises(KeyError):
            self.read()

    def test_invalid(self):
        self.data["benchmarks"][-1]["sampledMetrics"]["frameDurationCpuMs"]["runs"][0][0] = float("nan")
        with self.assertRaises(ValueError):
            self.read()
