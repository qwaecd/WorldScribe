import sqlite3
import unittest
from datetime import date
from pathlib import Path
from tempfile import TemporaryDirectory

from capacity import DAY_MS, measure


class CapacityTest(unittest.TestCase):
    def setUp(self):
        folder = TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        (self.root / "scope").write_text("save")
        self.db = self.root / "events.db"
        db = sqlite3.connect(self.db)
        with db:
            db.execute("pragma application_id=0x57534352")
            db.execute("create table event(scope text, occurred_ms integer)")
            db.executemany("insert into event values ('save',?)", [(-1,), (0,), (1,), (2*DAY_MS,)])
        db.close()
        self.window = (date(1970, 1, 1), date(1970, 1, 3))

    def test_half_open_window_includes_quiet_days_and_uses_cost_of_entire_file(self):
        before = self.db.read_bytes()
        self.assertEqual(measure(self.root, *self.window), (len(before)/4, 1.0))
        self.assertEqual(before, self.db.read_bytes())

    def test_rejects_unmerged_wal_mismatched_scope_and_invalid_window(self):
        wal = self.root / "events.db-wal"
        wal.write_bytes(b"pending")
        with self.assertRaisesRegex(ValueError, "WAL"):
            measure(self.root, *self.window)
        wal.write_bytes(b"")
        with self.assertRaisesRegex(ValueError, "complete"):
            measure(self.root, *reversed(self.window))
        (self.root / "scope").write_text("other")
        with self.assertRaisesRegex(ValueError, "scope"):
            measure(self.root, *self.window)
