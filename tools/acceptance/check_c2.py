"""Check the four vanilla actions in compat/sable/README.md using a stopped server's database."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID


def verify(folder, player, instance, first_round):
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    air, dirt = "minecraft:air", "minecraft:dirt"
    expected = [
        ("worldscribe:block_place", air, dirt, None, None, None),
        ("worldscribe:block_break", dirt, air, None, None, None),
    ]
    if not first_round:
        expected += [
            ("worldscribe:block_place", air, dirt, -205, -60, 257),
            ("worldscribe:block_break", dirt, air, -191, -60, 235),
        ]

    with closing(sqlite3.connect(uri, uri=True)) as db:
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert not db.execute("PRAGMA foreign_key_check").fetchall()
        for table in ("event", "role", "fact", "world_sample"):
            count, = db.execute(f"SELECT count(*) FROM {table}").fetchone()
            assert count == (len(expected) - 2 if table == "world_sample" else len(expected)), (table, count)
        rows = db.execute("""
            SELECT e.event_id, e.type_key, f.before_value, f.after_value, w.x, w.y, w.z
            FROM event e
            JOIN fact f ON f.seq=e.seq AND f.scope=e.scope
            JOIN role r ON r.seq=e.seq AND r.scope=e.scope
            JOIN space s ON s.id=f.space_id AND s.scope=e.scope
            LEFT JOIN world_sample w ON w.seq=f.seq AND w.ordinal=f.ordinal
            LEFT JOIN space projected ON projected.id=w.space_id
            WHERE e.scope=? AND e.producer='worldscribe' AND e.source_mod='minecraft' AND e.revision=1
              AND r.role_key='executor' AND r.evidence='DIRECT' AND r.actor_kind='player' AND r.actor_id=?
              AND s.dimension='minecraft:overworld' AND s.scheme='ws_sable:plot_center_v1' AND s.instance=?
              AND f.x=-1 AND f.y=0 AND f.z=1 AND f.object_kind='block' AND f.object_model='minecraft:dirt'
              AND f.facet='worldscribe:block_state' AND f.basis='BEFORE_AFTER'
              AND f.before_kind='TEXT' AND f.after_kind='TEXT'
              AND (w.seq IS NULL OR (w.scope=e.scope AND w.occurred_ms=e.occurred_ms
                   AND projected.scope=e.scope AND projected.dimension=s.dimension
                   AND projected.scheme='worldscribe:world' AND projected.instance=''))
            ORDER BY e.seq
        """, (scope, str(player), str(instance))).fetchall()
        assert [row[1:] for row in rows] == expected, rows
        ids = [row[0] for row in rows]
        assert len(set(ids)) == len(expected), ids
        print(f"OK scope={scope} instance={instance} events={len(ids)} samples={len(ids) - 2} ids={ids}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path, help="worldscribe directory in the stopped test world")
    parser.add_argument("player", type=UUID, help="UUID from mc_server_players")
    parser.add_argument("instance", type=UUID, help="original Sable sub-level UUID")
    parser.add_argument("--first-round", action="store_true", help="only the two unsampled actions")
    args = parser.parse_args()
    verify(args.folder, args.player, args.instance, args.first_round)
