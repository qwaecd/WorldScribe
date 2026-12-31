"""Read-only checks for the isolated 11-event run in examples/p5/README.md."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3


def verify(folder, player):
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    with closing(sqlite3.connect(uri, uri=True)) as db:
        def rows(sql):
            return db.execute(sql).fetchall()

        assert rows("PRAGMA integrity_check") == [("ok",)]
        assert not rows("PRAGMA foreign_key_check")
        assert rows("PRAGMA user_version") == [(3,)]
        events = rows("SELECT scope,producer,event_id FROM event")
        assert len(events) == len(set(events)) == 11 and all(e[0] == scope for e in events)
        assert rows("SELECT count(*) FROM fact") == [(13,)]
        assert rows("SELECT count(*) FROM world_sample") == [(2,)]
        actors = rows("""SELECT e.producer,e.source_mod,r.role_key,r.evidence,r.actor_kind,
                                r.actor_id,r.actor_model
                         FROM event e JOIN role r USING(seq) ORDER BY e.seq""")
        human = ("executor", "DIRECT", "player", player, None)
        note = ("p5_notes", "p5_target", *human)
        control = ("p5_controls", "p5_target", *human)
        vanilla = ("worldscribe", "minecraft", *human)
        machine = ("p5_controls", "p5_target", "executor", "DIRECT", "block", None)
        destroy = (*machine, "minecraft:diamond_block")
        move = (*machine, "minecraft:copper_block")
        assert actors == [note, control, control, destroy, move, note, vanilla, vanilla, note, move, note], actors

        # Identity comes from the primary space. Only the later alpha edit has a projection.
        settings = rows("""SELECT e.type_key,f.before_kind,f.before_value,f.after_value,
                                  s.instance,f.x,f.y,f.z,w.x,w.y,w.z
                           FROM event e JOIN type_tag t USING(type_key,revision)
                           JOIN fact f USING(seq) JOIN space s ON s.id=f.space_id
                           LEFT JOIN world_sample w ON w.seq=f.seq AND w.ordinal=f.ordinal
                           WHERE t.tag='worldscribe:block_setting' AND f.facet=e.type_key
                             AND f.before_kind=f.after_kind ORDER BY e.seq""")
        no_sample = (None, None, None)
        pitch = ("p5_notes:note", "INTEGER")
        assert settings == [
            (*pitch, "3", "4", "", 2, 64, 2, *no_sample),
            ("p5_controls:power", "BOOLEAN", "false", "true", "", 4, 64, 2, *no_sample),
            ("p5_controls:mode", "KEY", "minecraft:compare", "minecraft:subtract", "", 0, 64, 2, *no_sample),
            (*pitch, "4", "5", "alpha", 1, 0, 0, *no_sample),
            (*pitch, "5", "6", "alpha", 1, 0, 0, 2, 64, 2),
            (*pitch, "8", "9", "no_projection", 0, 0, 0, *no_sample),
        ], settings
        assert rows("""SELECT fallback_name,unit FROM type_history
                       WHERE type_key='p5_notes:note' AND revision=1""") == [("音高", "半音")]
        assert not rows("""SELECT * FROM space WHERE dimension!='minecraft:overworld' OR
                           scheme!=CASE WHEN instance='' THEN 'worldscribe:world' ELSE 'p5_spaces:grid_v1' END""")
        blocks = rows("""SELECT type_key,s.instance,f.before_value,f.after_value
                         FROM event e JOIN fact f USING(seq) JOIN space s ON s.id=f.space_id
                         WHERE f.facet='worldscribe:block_state' ORDER BY e.seq""")
        assert blocks == [
            ("worldscribe:block_break", "", "minecraft:stone", "minecraft:air"),
            ("worldscribe:block_place", "deck", "minecraft:air", "minecraft:dirt"),
            ("worldscribe:block_break", "deck", "minecraft:dirt", "minecraft:air"),
        ], blocks
        transfers = rows("""SELECT e.seq, f.movement_no, f.signed_delta, s.instance,
                                   f.x,f.y,f.z,w.x,w.y,w.z
                            FROM event e JOIN fact f USING(seq) JOIN space s ON s.id=f.space_id
                            LEFT JOIN world_sample w ON w.seq=f.seq AND w.ordinal=f.ordinal
                            WHERE e.type_key='p5_controls:transfer' AND f.measure='STOCK'
                              AND f.resource_key='minecraft:iron_ingot' ORDER BY e.seq,f.ordinal""")
        assert len(transfers) == 4, transfers
        for i in (0, 2):
            left, right = transfers[i:i + 2]
            assert left[:2] == right[:2] and left[1] is not None
            assert right[2:] == (12, "", 4, 64, -2, *no_sample)
            expected = ("", 3, 64, -2, *no_sample) if i == 0 else ("cargo", 0, 0, 0, 4, 64, -2)
            assert left[2:] == (-12, *expected)
        print("PASS", scope, "v3, 11 events, 13 facts, 2 projections")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path, help="stopped P5 world's worldscribe directory")
    parser.add_argument("--player", default="380df991-f603-344c-a090-369bad2a924a", help="test player's UUID")
    args = parser.parse_args()
    if not __debug__:
        parser.error("enable assertions")
    verify(args.folder, args.player)
