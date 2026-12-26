"""Verify the dedicated, stopped MC-Test world from compat/create/README.md read-only."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3


def verify(folder, player):
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    controller = ("ws_create:target_speed", "create:rotation_speed_controller", "目标转速")
    motor = ("ws_create:motor_speed", "create:creative_motor", "马达设定转速")
    expected = [
        (*controller, 10, 16, 64), (*controller, 10, 64, -64), (*controller, 10, -64, 64),
        (*motor, 12, 16, 64), (*motor, 12, 64, -64),
        (*motor, 8, 16, 64), (*motor, 8, 64, -64),
        (*motor, 12, -64, 64), (*controller, 10, 64, -64),
    ]
    with closing(sqlite3.connect(uri, uri=True)) as db:
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        assert not db.execute("PRAGMA foreign_key_check").fetchall()
        for table in ("event", "fact", "role"):
            count, = db.execute(f"SELECT count(*) FROM {table}").fetchone()
            assert count == len(expected), (table, count)
        assert not db.execute("SELECT 1 FROM world_sample").fetchone()
        records = db.execute("""
            SELECT e.event_id, e.type_key, f.object_model, h.fallback_name, f.x, f.before_value, f.after_value
            FROM event e JOIN fact f USING(seq) JOIN role r USING(seq)
            JOIN space s ON s.id=f.space_id
            JOIN type_history h ON h.type_key=e.type_key AND h.revision=e.revision
            JOIN type_tag t ON t.type_key=e.type_key AND t.revision=e.revision
            WHERE e.scope=? AND e.producer='ws_create' AND e.source_mod='create' AND e.revision=1
              AND r.role_key='executor' AND r.evidence='DIRECT' AND r.actor_kind='player' AND r.actor_id=?
              AND t.tag='worldscribe:block_setting' AND h.unit='RPM'
              AND s.dimension='minecraft:overworld' AND s.scheme='worldscribe:world' AND s.instance=''
              AND f.object_kind='block' AND f.facet=e.type_key AND f.y=-59 AND f.z=10
              AND f.basis='BEFORE_AFTER' AND f.before_kind='INTEGER' AND f.after_kind='INTEGER'
            ORDER BY e.seq
        """, (scope, player)).fetchall()
        assert len({row[0] for row in records}) == len(expected), records
        actual = [(kind, block, name, x, int(before), int(after))
                  for _, kind, block, name, x, before, after in records]
        assert actual == expected, actual
        print(f"OK scope={scope} events={len(records)} player={player} first={records[0][0]}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", type=Path, help="worldscribe directory in the stopped test world")
    parser.add_argument("player", help="UUID reported by mc_server_players")
    args = parser.parse_args()
    verify(args.folder, args.player)
