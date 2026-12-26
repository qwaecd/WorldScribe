"""Read-only check of the stopped, isolated Aeronautics world described in AUDIT_ACCEPTANCE.md (C3)."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID


def verify(folder, player, instance, unsampled_id, sampled_id=None):
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"

    # These are independent expectations from the two original controllers on the test deck.
    # The second world cell is where the player changed the setting, before translation/rotation.
    expected = [(str(unsampled_id), 1, 1, 6, None, None, None)]
    if sampled_id is not None:
        if sampled_id == unsampled_id:
            raise ValueError("The two controls must have distinct event IDs")
        expected.append((str(sampled_id), 3, 1, 6, -239, -59, 224))

    with closing(sqlite3.connect(uri, uri=True)) as db:
        if db.execute("PRAGMA integrity_check").fetchall() != [("ok",)]:
            raise AssertionError("SQLite integrity check failed")
        if db.execute("PRAGMA foreign_key_check").fetchone():
            raise AssertionError("Foreign key check failed")
        for table in ("event", "fact", "role", "world_sample"):
            count, = db.execute(f"SELECT count(*) FROM {table}").fetchone()
            wanted = int(sampled_id is not None) if table == "world_sample" else len(expected)
            if count != wanted:
                raise AssertionError(f"{table}: expected {wanted}, got {count}")

        rows = db.execute("""
            SELECT e.event_id, f.x, f.y, f.z, w.x, w.y, w.z
            FROM event e
            JOIN fact f ON f.seq=e.seq AND f.scope=e.scope
            JOIN role r ON r.seq=e.seq AND r.scope=e.scope
            JOIN space s ON s.id=f.space_id AND s.scope=e.scope
            JOIN type_history h ON h.type_key=e.type_key AND h.revision=e.revision
            LEFT JOIN world_sample w ON w.seq=f.seq AND w.ordinal=f.ordinal
            LEFT JOIN space projected ON projected.id=w.space_id
            WHERE e.scope=? AND e.producer='ws_create' AND e.source_mod='create'
              AND e.type_key='ws_create:target_speed' AND e.revision=1 AND h.unit='RPM'
              AND r.role_key='executor' AND r.evidence='DIRECT' AND r.actor_kind='player' AND r.actor_id=?
              AND s.dimension='minecraft:overworld' AND s.scheme='ws_sable:plot_center_v1' AND s.instance=?
              AND f.object_kind='block' AND f.object_model='create:rotation_speed_controller'
              AND f.facet=e.type_key AND f.basis='BEFORE_AFTER'
              AND f.before_kind='INTEGER' AND f.before_value='16'
              AND f.after_kind='INTEGER' AND f.after_value='64'
              AND (w.seq IS NULL OR (w.scope=e.scope AND w.occurred_ms=e.occurred_ms
                   AND projected.scope=e.scope AND projected.dimension=s.dimension
                   AND projected.scheme='worldscribe:world' AND projected.instance=''))
            ORDER BY e.seq
        """, (scope, str(player), str(instance))).fetchall()
        if rows != expected:
            raise AssertionError(f"Expected {expected}, got {rows}")
        print(f"OK scope={scope} player={player} instance={instance} records={rows}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="worldscribe directory in the stopped test world")
    parser.add_argument("player", type=UUID, help="player UUID from mc_server_players")
    parser.add_argument("instance", type=UUID, help="Sable sub-level UUID")
    parser.add_argument("unsampled_id", type=UUID, help="first event ID from the console before restart")
    parser.add_argument("--sampled-id", type=UUID, help="second event ID after testing with sampling enabled")
    args = parser.parse_args()
    verify(args.folder, args.player, args.instance, args.unsampled_id, args.sampled_id)
