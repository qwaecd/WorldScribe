-- Frozen v1 database. Keep independent of the current writer and migration scripts.
PRAGMA application_id = 1465074514;
PRAGMA user_version = 1;

CREATE TABLE type_history(
    type_key TEXT NOT NULL, revision INTEGER NOT NULL,
    fallback_name TEXT NOT NULL, unit TEXT,
    PRIMARY KEY(type_key, revision)
) WITHOUT ROWID;
CREATE TABLE type_tag(
    type_key TEXT NOT NULL, revision INTEGER NOT NULL, ordinal INTEGER NOT NULL, tag TEXT NOT NULL,
    PRIMARY KEY(type_key, revision, ordinal),
    FOREIGN KEY(type_key, revision) REFERENCES type_history
) WITHOUT ROWID;
CREATE TABLE space(
    id INTEGER PRIMARY KEY, scope TEXT NOT NULL, dimension TEXT NOT NULL,
    scheme TEXT NOT NULL, instance TEXT NOT NULL,
    CHECK((scheme='worldscribe:world') = (instance='')),
    UNIQUE(scope, dimension, scheme, instance)
);
CREATE TABLE event(
    seq INTEGER PRIMARY KEY AUTOINCREMENT,
    scope TEXT NOT NULL, producer TEXT NOT NULL, event_id TEXT NOT NULL,
    type_key TEXT NOT NULL, revision INTEGER NOT NULL,
    source_mod TEXT, occurred_ms INTEGER NOT NULL, correlation_id TEXT,
    parent_scope TEXT, parent_producer TEXT, parent_id TEXT, observation_start_ms INTEGER,
    payload_codec TEXT, payload_version INTEGER, payload BLOB,
    UNIQUE(scope, producer, event_id),
    FOREIGN KEY(type_key, revision) REFERENCES type_history
);
CREATE TABLE role(
    seq INTEGER NOT NULL REFERENCES event ON DELETE CASCADE, ordinal INTEGER NOT NULL,
    scope TEXT NOT NULL, occurred_ms INTEGER NOT NULL, role_key TEXT NOT NULL, evidence TEXT NOT NULL,
    actor_kind TEXT NOT NULL, actor_id TEXT, actor_model TEXT,
    actor_space INTEGER REFERENCES space, actor_x INTEGER, actor_y INTEGER, actor_z INTEGER,
    related_kind TEXT, related_id TEXT, related_model TEXT,
    related_space INTEGER REFERENCES space, related_x INTEGER, related_y INTEGER, related_z INTEGER,
    PRIMARY KEY(seq, ordinal)
) WITHOUT ROWID;
CREATE TABLE fact(
    seq INTEGER NOT NULL REFERENCES event ON DELETE CASCADE, ordinal INTEGER NOT NULL,
    scope TEXT NOT NULL, occurred_ms INTEGER NOT NULL,
    object_kind TEXT NOT NULL, object_id TEXT, object_model TEXT,
    space_id INTEGER REFERENCES space, x INTEGER, y INTEGER, z INTEGER,
    facet TEXT NOT NULL, part TEXT, basis TEXT NOT NULL,
    subject_kind TEXT, subject_id TEXT, subject_model TEXT,
    subject_space INTEGER REFERENCES space, subject_x INTEGER, subject_y INTEGER, subject_z INTEGER,
    before_kind TEXT, before_value TEXT, after_kind TEXT, after_value TEXT,
    resource_kind TEXT, resource_key TEXT, resource_variant TEXT,
    unit TEXT, signed_delta INTEGER, measure TEXT, movement_no INTEGER,
    CHECK((space_id IS NULL AND x IS NULL AND y IS NULL AND z IS NULL)
       OR (space_id IS NOT NULL AND x IS NOT NULL AND y IS NOT NULL AND z IS NOT NULL)),
    CHECK((before_kind IS NULL) = (after_kind IS NULL)),
    CHECK(signed_delta IS NULL OR (signed_delta<>0 AND before_kind IS NULL AND resource_key IS NOT NULL)),
    PRIMARY KEY(seq, ordinal)
) WITHOUT ROWID;
CREATE TABLE world_sample(
    seq INTEGER NOT NULL, ordinal INTEGER NOT NULL, scope TEXT NOT NULL,
    space_id INTEGER NOT NULL REFERENCES space, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
    occurred_ms INTEGER NOT NULL, PRIMARY KEY(seq, ordinal),
    FOREIGN KEY(seq, ordinal) REFERENCES fact ON DELETE CASCADE
) WITHOUT ROWID;

INSERT INTO type_history VALUES('warehouse:transfer',1,'仓储搬运','件');
INSERT INTO type_tag VALUES('warehouse:transfer',1,0,'audit:item');
INSERT INTO type_tag VALUES('warehouse:transfer',1,1,'audit:transfer');
INSERT INTO space VALUES(1,'save','minecraft:overworld','worldscribe:world','');
INSERT INTO space VALUES(2,'save','minecraft:overworld','test:plot_v1','ship');
INSERT INTO space VALUES(3,'save','minecraft:the_nether','worldscribe:world','');
INSERT INTO event VALUES(1,'save','collector','old','warehouse:transfer',1,'warehouse',10,'job',
                         'save','test','parent',NULL,'warehouse:route',1,X'0001FF');
INSERT INTO role(seq,ordinal,scope,occurred_ms,role_key,evidence,actor_kind,actor_id,actor_model,
                 actor_space,actor_x,actor_y,actor_z)
VALUES(1,0,'save',10,'executor','DIRECT','machine','sorter-42','test:sorter',3,120,70,-8);
INSERT INTO role(seq,ordinal,scope,occurred_ms,role_key,evidence,actor_kind,actor_id,related_kind,
                 related_id,related_model,related_space,related_x,related_y,related_z)
VALUES(1,1,'save',10,'owner','DIRECT','player','P','machine','sorter-42','test:sorter',3,120,70,-8);
INSERT INTO role(seq,ordinal,scope,occurred_ms,role_key,evidence,actor_kind,actor_id)
VALUES(1,2,'save',10,'initiator','INFERRED','player','Q');
INSERT INTO fact(seq,ordinal,scope,occurred_ms,object_kind,object_model,space_id,x,y,z,facet,basis,
                 resource_kind,resource_key,resource_variant,unit,signed_delta,measure,movement_no)
VALUES(1,0,'save',10,'block','minecraft:chest',2,3,1,-2,'test:inventory','BEFORE_AFTER',
       'item','minecraft:iron_ingot','std','item',12,'STOCK',0),
      (1,1,'save',10,'block','minecraft:chest',1,120,70,-8,'test:inventory','BEFORE_AFTER',
       'item','minecraft:iron_ingot','std','item',-12,'STOCK',0);
INSERT INTO world_sample VALUES(1,0,'save',1,120,70,-8,10);
