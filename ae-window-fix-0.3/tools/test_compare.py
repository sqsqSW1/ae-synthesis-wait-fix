"""The analyzer must not count duplicate, paused, restored or incomplete fragments as fresh runs."""
import contextlib
import csv
import gzip
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import compare


def line(**overrides):
    record = dict(id="abc-1", mode="on", state="COMPLETED", restored="false", paused="false",
                  tick="260", ticks="100", wall_ms="5010", max_budget="4096", updates="26",
                  checks="34", pushes="4", refused="0", early="1", partial="1", retries="0",
                  pending="0", longest_gap="96", dispatch_us="700", peak_us="70",
                  mean_tick_us="15000", tps_milli="19999", reason="-")
    record.update(overrides)
    return "[main/INFO] [STDOUT/]: [AEWindowJob] " + " ".join(f"{key}={v}" for key, v in record.items()) + "\n"


class CompareTests(unittest.TestCase):
    def test_valid(self):
        row = compare.parse(line())
        self.assertTrue(compare.complete(row))
        self.assertEqual((row["ticks"], row["early"], row["tps_milli"]), (100, 1, 19999))

    def test_invalid(self):
        for entry in ("", "[AEWindowJob] id=test", line(id="=SHEET"), line(reason="=FORMULA"),
                      line(mode="bad"), line(tick="NaN"), line(paused="never"), line(state="bad")):
            self.assertIsNone(compare.parse(entry))

    def test_exclusion(self):
        for case in (dict(state="RUNNING"), dict(state="CANCELLED"), dict(state="NEEDS_ATTENTION"),
                     dict(paused="true"), dict(restored="true")):
            self.assertFalse(compare.complete(compare.parse(line(**case))))

    def test_gzip_duplicate_and_csv(self):
        with tempfile.TemporaryDirectory() as folder:
            base = Path(folder)
            recent, old, out = base / "latest.log", base / "old.log.gz", base / "out.csv"
            with gzip.open(old, "wt", encoding="utf-8") as stream:
                stream.write(line(mode="off", id="def-2", early="0", tps_milli="-1", mean_tick_us="-1"))
                stream.write(line(state="RUNNING", updates="1"))
                stream.write(line(id="abc-3", paused="true"))
            recent.write_text(line() + line() + "not a job", encoding="utf-8")
            output = io.StringIO()
            with patch("sys.argv", ["compare", str(recent), str(old), "--csv", str(out)]), \
                    contextlib.redirect_stdout(output):
                compare.main()
            self.assertIn("无采样", output.getvalue())
            with out.open(encoding="utf-8-sig", newline="") as stream:
                rows = list(csv.DictReader(stream))
            self.assertEqual(len(rows), 3)
            self.assertEqual(sum(compare.complete(row) for row in rows), 2)
            self.assertEqual(rows[0]["updates"], "26")
            before = recent.read_bytes()
            with patch("sys.argv", ["compare", str(recent), "--csv", str(recent)]), \
                    contextlib.redirect_stdout(output), self.assertRaises(SystemExit):
                compare.main()
            self.assertEqual(recent.read_bytes(), before)
