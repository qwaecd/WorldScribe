"""Read-only, independent expectations for a dedicated test world's audit database."""
import argparse
from pathlib import Path
import sqlite3


def expected(fixture):
    x1, x2, door, z = (5, 6, 7, 3) if fixture else (1, -1, 0, -2)
    rows = []
    for x, block in [(x1, "stone" if fixture else "dirt"), (x2, "glass")]:
        rows += [("place", [(x, 65, z, "air", block)]), ("break", [(x, 65, z, block, "air")])]
    rows.append(("place", [(door, 65, z, "air", "oak_door"), (door, 66, z, "air", "oak_door")]))
    if fixture:
        rows.append(("break", [(10, 65, 3, "stone", "air")]))
    return rows


def verify(folder, fixture, runs):
    scope = (folder / "scope").read_text().strip()
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    db = sqlite3.connect(uri, uri=True)
    assert db.execute("pragma integrity_check").fetchone() == ("ok",)
    assert not db.execute("pragma foreign_key_check").fetchall()
    assert not db.execute("select * from world_sample").fetchall()
    events = db.execute("select seq,scope,producer,event_id,type_key from event order by seq").fetchall()
    wanted = expected(fixture) * runs
    assert len(events) == len(wanted), events
    assert len(set(row[3] for row in events)) == len(events)
    for (seq, save, producer, event_id, key), (action, facts) in zip(events, wanted):
        assert (save, producer, key) == (scope, "worldscribe", "worldscribe:block_" + action)
        actors = db.execute("select role_key,actor_kind,actor_id,evidence from role where seq=?", (seq,)).fetchall()
        assert actors == [("executor", "player", "907d09e9-22af-3d54-860c-f06460b51434", "DIRECT")], actors
        cells = db.execute("""select f.x,f.y,f.z,f.before_value,f.after_value,s.dimension,s.scheme
                              from fact f join space s on s.id=f.space_id where f.seq=? order by f.ordinal""",
                           (seq,)).fetchall()
        actual = []
        for x, y, z, before, after, dimension, scheme in cells:
            assert (dimension, scheme) == ("minecraft:overworld", "worldscribe:world")
            if "oak_door" in after:
                assert ("half=lower" if y == 65 else "half=upper") in after
            actual.append((x, y, z, before.removeprefix("minecraft:"), after.split("[")[0].removeprefix("minecraft:")))
        assert sorted(actual) == sorted(facts), (event_id, actual, facts)
    count = db.execute("select count(*) from fact").fetchone()[0]
    assert count == sum(len(items) for _, items in wanted)
    print("PASS", scope, len(events), "events", count, "facts", "0 samples")
    db.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path, help="test world's worldscribe directory")
    parser.add_argument("--fixture", action="store_true")
    parser.add_argument("--runs", type=int, default=1)
    args = parser.parse_args()
    if not __debug__ or args.runs <= 0:
        parser.error("enable assertions and provide a positive number of runs")
    verify(args.folder, args.fixture, args.runs)
