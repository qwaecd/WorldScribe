"""Read-only verification of the isolated ws-actions run in AUDIT_ACCEPTANCE.md."""
import argparse
from collections import defaultdict
from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID


def check(actual, expected, name):
    if actual != expected:
        raise AssertionError(f"{name}: expected {expected!r}, got {actual!r}")


def verify(folder, player):
    scope = str(UUID((folder / "scope").read_text(encoding="utf-8").strip()))
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    rows = defaultdict(list)
    with closing(sqlite3.connect(uri, uri=True)) as db:
        check(db.execute("PRAGMA integrity_check").fetchall(), [("ok",)], "SQLite integrity")
        check(db.execute("PRAGMA foreign_key_check").fetchall(), [], "foreign keys")
        check(db.execute("SELECT DISTINCT scope FROM event").fetchall(), [(scope,)], "save scope")
        check(db.execute("SELECT count(*) FROM world_sample").fetchone(), (0,), "optional world samples")
        events, = db.execute("SELECT count(*) FROM event").fetchone()
        facts, = db.execute("SELECT count(*) FROM fact").fetchone()
        db.row_factory = sqlite3.Row
        for row in db.execute("""
            SELECT e.type_key, e.producer, e.source_mod, f.*, s.scheme, s.instance,
                   r.actor_kind, r.actor_id, r.actor_model, r.evidence, r.actor_x, r.actor_y, r.actor_z
              FROM event e JOIN fact f USING (seq, scope)
              JOIN space s ON s.id=f.space_id AND s.scope=f.scope
              LEFT JOIN role r ON r.seq=e.seq AND r.scope=e.scope AND r.role_key='executor'
             ORDER BY e.seq, f.ordinal"""):
            rows[row["type_key"]].append(row)

    check(sum(map(len, rows.values())), facts, "facts with locations and at most one executor")
    check(len({r["seq"] for group in rows.values() for r in group}), events, "events with facts")

    def values(key, *fields):
        key = key if ":" in key else "worldscribe:" + key
        return [tuple(row[f] for f in fields) for row in rows[key]]

    for key in ("container", "interact", "ws_create:wrench", "block_break", "command", "block_data", "ignite",
                "bucket_empty", "bucket_fill", "entity_place", "craft", "block_place", "sign",
                "drop", "pickup", "ws_create:configure"):
        check(set(values(key, "actor_kind", "actor_id", "evidence")), {("player", str(player), "DIRECT")}, key)

    check(values("container", "x", "y", "z", "object_model", "resource_key", "signed_delta", "measure"),
          [(11, -60, 12, "minecraft:barrel", "minecraft:diamond", n, "STOCK") for n in (-5, 5)], "barrel")
    check(values("command", "object_id"), [("/time set",), ("/data merge",)], "writes without arguments")
    check(values("block_data", "part", "before_value", "after_value"), [("CustomName", None, None)], "privacy")
    check(values("sign", "part", "before_value", "after_value"), [("front.1", "", "Test-42")], "edited sign")
    check(values("craft", "part", "resource_key", "signed_delta"),
          [("result", "minecraft:oak_planks", 4), ("input", "minecraft:oak_log", -1)], "craft result and input")
    check(len(set(values("craft", "seq"))), 1, "one crafting click")
    drop = values("drop", "object_id", "resource_key", "signed_delta")
    item_id = str(UUID(drop[0][0]))
    check(drop, [(item_id, "minecraft:nether_star", -1)], "drop")
    check(values("pickup", "object_id", "resource_key", "signed_delta"), [(item_id, "minecraft:nether_star", 1)],
          "pickup of same item")

    for key, before, after in (("interact", "powered=false", "powered=true"),
                               ("ws_create:wrench", "axis=x", "axis=y"),
                               ("block_break", "axis=y", "minecraft:air"),
                               ("ignite", "minecraft:air", "minecraft:fire"),
                               ("bucket_empty", "minecraft:air", "minecraft:water"),
                               ("bucket_fill", "minecraft:water", "minecraft:air"),
                               ("ws_create:configure", "link_mode=transmitter", "link_mode=receiver")):
        [(old, new)] = values(key, "before_value", "after_value")
        check((before in old, after in new), (True, True), key)
    check(values("block_break", "producer", "object_model"), [("ws_create", "create:shaft")], "wrench removal")
    check(sorted(values("piston", "actor_model", "x", "object_model")),
          [("minecraft:piston", x, "minecraft:emerald_block") for x in (15, 16)], "piston")
    check(len(set(values("piston", "seq"))), 1, "one piston movement")
    primed = values("tnt_prime", "object_id")
    check(len(primed), 2, "two primed TNTs")
    check(set(values("explosion", "actor_id")), set(primed), "TNT identities")
    check(len(set(values("explosion", "seq"))), 2, "two explosions")
    for x in (2, 22):
        check((x, -60, 20, "minecraft:dirt", "minecraft:air") in
              values("explosion", "x", "y", "z", "before_value", "after_value"), True, f"blast at {x}")

    [(pig, kind)] = values("entity_place", "object_id", "object_model")
    check(kind, "minecraft:pig", "spawn egg")
    deaths = [row[1:] for row in values("entity_death", "object_id", "part", "actor_id") if row[0] == pig]
    check(deaths, [("generic", str(player))], "one death for the same pig")
    check(values("ws_create:deployer", "actor_kind", "actor_model", "actor_x", "actor_y", "actor_z", "x", "y", "z"),
          [("machine", "create:deployer", 7, -60, 18, 9, -60, 18)] * 2, "machine instead of fake player")
    states = values("ws_create:deployer", "before_value", "after_value")
    check(states[0], states[1][::-1], "lever restored")
    check(len(set(values("ws_aeronautics:assemble", "seq"))), 1, "single assembly")
    ship = str(UUID(rows["ws_aeronautics:assemble"][0]["object_id"]))
    check(values("ws_aeronautics:assemble", "object_id", "scheme", "instance", "part", "x", "y", "z", "actor_id"),
          [(ship, "worldscribe:world", "", "origin", 22, -60, 11, None),
           (ship, "ws_sable:plot_center_v1", ship, "destination", 0, 0, 0, None)], "ship endpoints")
    check(values("ws_aeronautics:trail", "seq"), [], "trails disabled")
    print(f"PASS {events} events, {facts} facts, ship {ship}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument("player", type=UUID)
    args = parser.parse_args()
    verify(args.folder, args.player)
