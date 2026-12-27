"""Read-only assertions for the stopped ws-more and ws-actions MC-Test saves."""
import argparse
from collections import defaultdict
from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID


def check(actual, expected, label):
    if actual != expected:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")


def inspect(folder):
    uri = (folder / "events.db").resolve().as_uri() + "?mode=ro"
    scope = (folder / "scope").read_text(encoding="utf-8").strip()
    with closing(sqlite3.connect(uri, uri=True)) as db:
        check(db.execute("PRAGMA integrity_check").fetchall(), [("ok",)], "integrity")
        check(db.execute("PRAGMA foreign_key_check").fetchall(), [], "foreign keys")
        check(db.execute("SELECT DISTINCT scope FROM event").fetchall(), [(scope,)], "scope")
        declared = {k for k, in db.execute("SELECT DISTINCT type_key FROM type_history")}
        events, = db.execute("SELECT count(*) FROM event").fetchone()
        facts, = db.execute("SELECT count(*) FROM fact").fetchone()
        db.row_factory = sqlite3.Row
        rows = defaultdict(list)
        for row in db.execute("""
            SELECT e.type_key, f.*, r.role_key, r.actor_kind, r.actor_model, r.actor_id,
                   r.actor_x, r.actor_y, r.actor_z, s.instance
              FROM event e JOIN fact f USING (seq,scope)
              LEFT JOIN role r USING (seq,scope)
              LEFT JOIN space s ON s.id=f.space_id AND s.scope=f.scope
             ORDER BY e.seq, f.ordinal"""):
            rows[row["type_key"]].append(row)
        # These scenarios use at most one role per event, including the collision counterpart.
        check(sum(map(len, rows.values())), facts, "one projection per fact")
        check(len({r["seq"] for group in rows.values() for r in group}), events, "events with facts")
        print(folder.parent.name, events, "events,", facts, "facts,", len(rows), "types")
    return declared, rows


def verify(root, player):
    _, previous = inspect(root / "ws-actions/worldscribe")
    declared, rows = inspect(root / "ws-more/worldscribe")
    old = {"worldscribe:block_place", "worldscribe:block_break", "ws_create:target_speed", "ws_create:motor_speed"}
    new = declared - old
    check(len(new), 52, "new types in this build")
    check(new - previous.keys() - rows.keys(), set(), "new types without game evidence")
    check({(r["actor_kind"], r["actor_id"]) for group in rows.values() for r in group
           if r["actor_kind"] == "player"}, {("player", str(player))}, "test player")

    def values(key, *fields, **filters):
        key = key if ":" in key else "worldscribe:" + key
        return [tuple(r[f] for f in fields) for r in rows[key] if all(r[k] == v for k, v in filters.items())]

    trade = values("trade", "resource_key", "signed_delta")
    check(sorted(trade), [("minecraft:cookie", 4), ("minecraft:emerald", -2), ("minecraft:wheat", -3)], "trade")
    check(values("craft", "signed_delta"), [(8,), (-2,)], "shift crafting")
    check(values("container", "x", "signed_delta", object_model="minecraft:chest"), [(21, 4), (22, 26)], "double chest")
    check(len(set(values("container", "seq", object_model="minecraft:chest"))), 1, "single click")
    check(values("item_frame", "part"), [("display",), ("rotation",), ("display",)], "frame")
    check(values("armor_stand", "part"), [("head",), ("head",)], "stand")
    check(values("entity_death", "object_id", object_model="minecraft:player"), [(str(player),)], "player death")
    check(values("entity_death", "seq", object_model="minecraft:cow"), [], "cancelled death")
    check(values("drop", "seq"), [], "cancelled toss")
    check(values("pickup", "seq", resource_key="minecraft:gold_ingot"), [], "denied pickup")
    check(values("block_break", "seq", x=-18) + values("interact", "seq", x=-18), [], "cancelled right click")
    check(values("block_data", "before_value", "after_value", part="Command"), [(None, None)], "command redaction")

    # Only the fixed build's pickup, filter and drill attempts are regression evidence.
    copper = values("pickup", "object_id", "signed_delta", resource_key="minecraft:copper_ingot", x=-61)
    check([delta for _, delta in copper], [1, 6], "partial then full, no duplicates while full")
    check(len({uid for uid, _ in copper}), 1, "same ground stack")
    check(values("ws_create:configure", "before_value", "after_value", facet="ws_create:filter_north"),
          [("filter_north=minecraft:emerald", "filter_north=minecraft:diamond")], "direct filter, then same value")
    [(last_build,)] = values("ws_create:assemble", "seq")[-1:]
    drill = [r for r in rows["ws_create:machine_break"] if r["seq"] > last_build]
    check({(r["actor_model"], r["actor_x"], r["actor_y"], r["actor_z"]) for r in drill},
          {("create:mechanical_drill", 87, -58, 24)}, "rotating drill centre")
    check(sorted((r["x"], r["y"], r["z"]) for r in drill),
          [(86, -58, 24), (87, -58, 23), (87, -58, 25), (88, -58, 24)], "glass cells")
    [(train,)] = values("ws_create:train_assemble", "object_id", object_model="create:train")
    check(values("ws_create:train_disassemble", "object_id", object_model="create:train"), [(train,)], "same train")
    check(values("ws_create:train_edit", "after_value", facet="ws_create:map_color", object_id=train),
          [("map_color=5",)], "no duplicate train edit")

    for kind, expected in (("hot_air", ["125", "350"]), ("steam", ["750"]), ("throttle", ["4"]),
                           ("steering", ["26500"]), ("steering_limit", ["90"]), ("lock", ["true", "false"]),
                           ("drag", ["true"]), ("rename", ["WS-Kite", ""])):
        check(values("ws_aeronautics:" + kind, "after_value"), [(v,) for v in expected], kind)
    split = values("ws_aeronautics:split", "instance")
    check(len(set(split)), 2, "split UUIDs")
    check(values("ws_aeronautics:merge", "instance"), split[::-1], "merged into original ship")
    [(ship,)] = values("ws_aeronautics:impact", "actor_id", role_key="collider", object_model="minecraft:melon")
    trail = values("ws_aeronautics:trail", "before_value", "after_value", object_id=ship)
    check((trail[0][0], trail[-1][1]), ("(296,-41,20)", "(296,-60,20)"), "fall endpoints")
    print("PASS all 52 new event types observed across both saves and targeted regression checks passed")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path, help="directory containing both stopped MC-Test worlds")
    parser.add_argument("player", type=UUID)
    args = parser.parse_args()
    verify(args.root, args.player)
