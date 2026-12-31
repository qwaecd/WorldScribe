"""Read the dedicated-server stdout captured by Gradle. Never connects to a live database."""
import argparse
from collections import Counter
from math import ceil
from pathlib import Path
import re


def percentiles(values):
    ordered = sorted(values)
    return [round(ordered[ceil(p * len(ordered)) - 1] / 1e6, 3) for p in (.50, .95, .99)]


def report(path):
    raw = path.read_text(encoding="utf8", errors="replace")
    rows = [line.split()[1:] for line in raw.splitlines() if line.startswith("P6 ")]
    ticks = [list(map(int, r[1:])) for r in rows if r[0] == "T"]
    # Only top-level counters. The same rejection reason can occur under several producers.
    status = {int(r[1]): dict(re.findall(r"(?:^|\s)([a-z]\w*)=(\d+)(?=/|ms\b|\s|$)", " ".join(r)))
              for r in rows if r[0] == "S"}
    print(path, [r for r in rows if r[0] == "END"])
    assert [t[0] for t in ticks] == list(range(940))
    assert len(status) == 48 and "P6 END tick=-2 stock=85000 broken=720 " in raw
    audited = "committed" in status[0]
    queries = [r for r in rows if r[0] == "Q"]
    batches = [list(map(int, r[1:])) for r in rows if r[0] == "B"]
    latencies = {int(r[1]): (int(r[2]), int(r[3])) for r in rows if r[0] == "L"}
    if audited:
        print("batch receipts", sum(b[1] for b in batches), "final", status[940])
        # The writer may finish more batches while the server prints its last snapshot.
        committed = int(status[940]["committed"])
        assert committed <= sum(b[1] for b in batches) <= committed + int(status[940]["pending"])
        assert len(queries) == 800
    for lo, hi in [(100, 700), (700, 900)]:
        window = ticks[lo:hi]
        wall = sum(t[3] for t in window) / 1e9
        print(lo, hi, "seconds", round(wall, 3), "mspt", percentiles(t[1] for t in window),
              ">50ms", sum(t[1] > 50_000_000 for t in window), "dropper ms", percentiles(t[2] for t in window),
              "peak heap MiB", round(max(t[4] for t in window) / 2**20, 1),
              "GC count/ms", ticks[hi][5]-ticks[lo][5], ticks[hi][6]-ticks[lo][6])
        if not audited:
            continue
        stats = [status[i] for i in range(lo, hi+1, 20)]
        def change(key):
            return int(stats[-1][key]) - int(stats[0][key])
        if latencies:
            count, p99 = latencies.get(lo, (0, None))
            accepted = change("committed") + change("pending")
            if count and count == accepted and not any(int(stats[-1][k]) for k in ("failed", "unknown", "conflicts", "existing")):
                print("admission to commit p99 ms", round(p99 / 1e6, 3), "events", count)
            else:
                print("incomplete commit sample", count, "expected", accepted)
        print("accepted/s", round((change("committed")+change("pending")) / wall, 1),
              "committed/s", round(change("committed") / wall, 1), "rejected", change("rejected"),
              "peak sampled pending/oldest_ms/db/wal", [max(int(s[k]) for s in stats)
                                                       for k in ("pending", "oldest", "db", "wal")])
        # Group by completion tick. The per-event latency upper bound uses each batch's oldest item.
        done = [(n, ns) for step, n, ns in batches if lo <= step < (940 if hi == 900 else hi)]
        if done:
            print("batches", len(done), "mean size", round(sum(n for n, _ in done)/len(done), 1),
                  "max", max(n for n, _ in done), "commit upper ms", percentiles(ns for n, ns in done for _ in range(n)))
        else:
            print("no completed batches")
        for name, expected in dict(hot=20, local=20, sparse=2, nether=0, range=20).items():
            group = [r for r in queries if lo <= int(r[1]) < hi and r[2] == name]
            assert Counter(int(r[1]) for r in group) == Counter(range(lo, hi, 5))
            sizes = Counter(r[4] for r in group)
            print(name, percentiles(int(r[3]) for r in group), sizes)
            assert sizes == {str(expected): len(group)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("logs", type=Path, nargs="+")
    for log in parser.parse_args().logs:
        report(log)
