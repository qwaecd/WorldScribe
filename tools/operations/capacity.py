"""Estimate retention on a stopped, checkpointed WorldScribe backup. Never purge data."""
import argparse
from contextlib import closing
from datetime import date
from pathlib import Path
import sqlite3

GIB = 1024 ** 3
DAY_MS = 86_400_000


def measure(folder, start, until):
    days = (until - start).days
    if days <= 0:
        raise ValueError("Use at least one complete UTC day")
    first = (start - date(1970, 1, 1)).days * DAY_MS
    path = folder / "events.db"
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    if not scope:
        raise ValueError("Empty scope")
    for suffix in ("-wal", "-journal"):
        sidecar = path.with_name(path.name + suffix)
        if sidecar.exists() and sidecar.stat().st_size:
            raise ValueError("Use a cleanly stopped backup with no pending journal or WAL")
    with closing(sqlite3.connect(path.resolve().as_uri() + "?mode=ro&immutable=1", uri=True)) as db:
        if db.execute("pragma application_id").fetchone() != (0x57534352,):
            raise ValueError("Not a WorldScribe database")
        total = db.execute("select count(*) from event").fetchone()[0]
        if not total or db.execute("select distinct scope from event").fetchall() != [(scope,)]:
            raise ValueError("Empty database or scope mismatch")
        count = db.execute("select count(*) from event where scope=? and occurred_ms>=? and occurred_ms<?",
                           (scope, first, first + days * DAY_MS)).fetchone()[0]
    if not count:
        raise ValueError("No events in the selected period")
    return path.stat().st_size / total, count / days


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("backup", type=Path, help="Offline copy of the worldscribe directory")
    parser.add_argument("--start", type=date.fromisoformat, required=True, help="UTC day, inclusive")
    parser.add_argument("--until", type=date.fromisoformat, required=True, help="UTC day, exclusive")
    args = parser.parse_args()
    try:
        cost, daily = measure(args.backup, args.start, args.until)
    except (OSError, ValueError, sqlite3.Error) as exc:
        parser.error(str(exc))
    print(f"UTC [{args.start}, {args.until})  events/day={daily:.1f}  gross bytes/event={cost:.1f}")
    print(f"30-day estimate={cost*daily*30/GIB:.2f} GiB  days at 8 GiB={8*GIB/(daily*cost):.1f}")
    print(f"8 GiB target for 30 days={int(8*GIB/(cost*30))} events/day (2 GiB reserved, backups separate)")


if __name__ == "__main__":
    main()
