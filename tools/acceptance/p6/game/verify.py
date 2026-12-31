"""Validate the stopped P6-C world's rows against fixed lane loads and independent stock checks."""
import argparse
from contextlib import closing
from pathlib import Path
import sqlite3
from uuid import UUID


def verify(folder, sample, ship, player, rejected):
    drops, breaks = rejected
    total = 85723 - drops - breaks
    if drops or breaks:
        print("OVERLOAD: checking only admitted rows. Load target failed.", rejected)
    file = folder / "worldscribe" / "events.db"
    scope = file.with_name("scope").read_text().strip()
    with closing(sqlite3.connect(file.resolve().as_uri() + "?mode=ro", uri=True)) as db:
        def rows(sql, *params):
            return db.execute(sql, params).fetchall()

        assert rows("pragma integrity_check") == [("ok",)]
        assert rows("pragma foreign_key_check") == []
        assert rows("select distinct scope from event") == [(scope,)]
        assert dict(rows("select type_key,count(*) from event group by type_key")) == {
            "worldscribe:block_place": 1, "worldscribe:block_break": 1,
            "worldscribe:dispense": 85000 - drops, "ws_create:machine_break": 720 - breaks,
            "ws_aeronautics:assemble": 1}
        assert rows("select count(*),count(distinct seq) from fact") == [(total + 1, total)]
        assert rows("select count(*),count(distinct seq) from role") == [(total - 1, total - 1)]
        assert rows("select distinct dimension from space") == [("minecraft:overworld",)]
        spaces = {scheme: (instance, idx) for idx, scheme, instance in rows("select id,scheme,instance from space")}
        local_id, local = spaces["ws_sable:plot_center_v1"]
        assert local_id == str(ship)
        ground = spaces["worldscribe:world"][1]
        assert rows("""select part,object_id,space_id,x,y,z from event join fact using(seq)
                       where type_key='ws_aeronautics:assemble' order by ordinal""") == [
            ("origin", local_id, ground, 8, -59, 24), ("destination", local_id, local, 0, 0, 0)]
        assert rows("""select type_key,before_value,after_value from event join fact using(seq) join role using(seq)
                       where actor_kind='player' and actor_id=? and space_id=? and (x,y,z)=(4,-60,4)
                       order by seq""", str(player), ground) == [
            ("worldscribe:block_place", "minecraft:air", "minecraft:stone"),
            ("worldscribe:block_break", "minecraft:stone", "minecraft:air")]
        lanes = rows("""select space_id,x,y,z,count(*) from event join fact using(seq) join role using(seq)
                        where type_key='worldscribe:dispense' and actor_kind='block' and actor_model='minecraft:dropper'
                        and (actor_space,actor_x,actor_y,actor_z)=(space_id,x,y,z) and role_key='executor'
                        and object_model='minecraft:dropper' and resource_key='minecraft:cobblestone'
                        and signed_delta=-1 and unit='item' group by space_id,x,y,z""")
        assert {lane[:4] for lane in lanes} == {(ground, 8+i%20, -60, 8+i//20) for i in range(200)} | {
            (local, i%10, 0, i//10) for i in range(50)}
        assert all(140 <= lane[4] <= 340 for lane in lanes)
        assert sum(lane[4] for lane in lanes) == 85000 - drops
        drills = rows("""select x,count(*) from event join fact using(seq) join role using(seq)
                         where type_key='ws_create:machine_break' and actor_kind='machine'
                         and actor_model='create:mechanical_drill' and space_id=? and y=-58 and z=20
                         and (actor_space,actor_x,actor_y,actor_z)=(space_id,x,y-1,z) and role_key='executor'
                         and before_value='minecraft:glass' and after_value='minecraft:air' group by x""", ground)
        assert {x for x, n in drills if 35 <= n <= 45} == set(range(8, 24))
        assert sum(n for x, n in drills) == 720 - breaks
        samples = rows("""select type_key,f.space_id,w.space_id,count(*) from world_sample w
                          join fact f using(seq,ordinal) join event using(seq) group by type_key,f.space_id,w.space_id""")
        print(folder, file.stat().st_size, "bytes", samples)
        assert rows("select count(*) from world_sample") == [(sum(t[3] for t in samples),)]
        if sample:
            received = sum(lane[4] for lane in lanes if lane[0] == local)
            assert set(samples) == {("worldscribe:dispense", local, ground, received),
                                    ("ws_aeronautics:assemble", local, ground, 1)}
            assert rows("""select distinct w.x-f.x,w.y,w.z-f.z from world_sample w
                           join fact f using(seq,ordinal) join event using(seq)
                           where type_key='worldscribe:dispense'""") == [(8, -60, 24)]
        else:
            assert not samples


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument("ship", type=UUID)
    parser.add_argument("--player", type=UUID, default="380df991-f603-344c-a090-369bad2a924a")
    parser.add_argument("--sample", action="store_true")
    parser.add_argument("--rejected", nargs=2, type=int, default=(0, 0), metavar=("DROPPER", "DRILL"),
                        help="Only for investigating failed runs, from shutdown OVERLOADED counters")
    args = parser.parse_args()
    verify(args.world, args.sample, args.ship, args.player, args.rejected)
