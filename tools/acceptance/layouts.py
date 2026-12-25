"""Small, repeatable comparison of two *logical* position layouts, not a server benchmark."""
import json
import sqlite3


def compare(width, separate):
    db = sqlite3.connect(":memory:")
    db.execute("pragma page_size=4096")
    db.execute("create table event(seq integer primary key, at integer, kind text, facts text)")
    if separate:
        db.execute("create table fact(seq, n, at, space, x, y, z, delta, primary key(seq,n)) without rowid")
        db.execute("create index cell on fact(space,x,y,z,at desc,seq desc)")
        query = ("select distinct at,seq from fact where space=1 and x=? and y=65 and z=3 "
                 "order by at desc,seq desc limit 20")
    else:
        query = ("select at,seq from event e where exists(select 1 from json_each(e.facts) j "
                 "where json_extract(j.value,'$[0]')=1 and json_extract(j.value,'$[1]')=? "
                 "and json_extract(j.value,'$[2]')=65 and json_extract(j.value,'$[3]')=3) "
                 "order by at desc,seq desc limit 20")
    expected = {}
    for seq in range(1, 10_001):
        at = seq // 4
        facts = [[1, 0 if seq % 2 == 0 else seq, 65, 3, -12]]
        if width == 2:
            facts.append([1, seq + 10_000, 65, 3, 12])
        for fact in facts:
            expected.setdefault(fact[1], []).append((at, seq))
        db.execute("insert into event values (?,?,?,?)",
                   (seq, at, "sample:action", None if separate else json.dumps(facts, separators=(',', ':'))))
        if separate:
            db.executemany("insert into fact values (?,?,?,?,?,?,?,?)",
                           [(seq, n, at, *fact) for n, fact in enumerate(facts)])
    db.commit()
    for x in [0, 3, 10_013, -1]:
        assert db.execute(query, (x,)).fetchall() == expected.get(x, [])[::-1][:20]
    plan = [row[3] for row in db.execute("explain query plan " + query, (3,))]
    size = db.execute("pragma page_count").fetchone()[0] * 4096
    print(width, "indexed" if separate else "inline", db.total_changes, size, plan)
    db.close()


if __name__ == "__main__":
    print("SQLite", sqlite3.sqlite_version)
    for count in [1, 2]:
        for split in [False, True]:
            compare(count, split)
