package cn.qwaecd.worldscribe.storage.sqlite;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;

/** Table definitions and explicitly ordered upgrades. Never silently repurpose an existing database. */
final class Schema {
    private static final long APPLICATION = 0x57534352L; // WSCR
    static final int VERSION = 3;

    static void open(Database db, Path file) throws SQLException, IOException {
        long version = db.scalar("PRAGMA user_version");
        long id = db.scalar("PRAGMA application_id");
        if (version == 0) {
            if (id != 0 || db.scalar("SELECT count(*) FROM sqlite_schema") != 0) {
                throw new SQLException("Refusing to initialize a nonempty database: " + file);
            }
        } else if (id != APPLICATION || version < 0 || version > VERSION) {
            throw new SQLException("Unrecognized database or unsupported schema v" + version + ": " + file);
        }

        try (var mode = db.query("PRAGMA journal_mode = WAL")) {
            if (!mode.next() || !"wal".equalsIgnoreCase(mode.getString(1))) {
                throw new SQLException("WAL unavailable: " + file);
            }
        }
        db.exec("PRAGMA synchronous = FULL");
        // Writer only. Keep hot index pages cached, amortize checkpoints across more commits.
        db.exec("PRAGMA cache_size = -16384");
        db.exec("PRAGMA wal_autocheckpoint = 4096");
        if (version == VERSION) {
            requireTables(db);
            return;
        }

        // VACUUM INTO includes committed WAL pages and produces a self-contained file.
        Path backup = null;
        if (version > 0) {
            backup = Files.createTempFile(file.getParent(), file.getFileName() + ".pre-v" + VERSION + "-", ".db");
            db.update("VACUUM INTO ?", backup.toString());
        }
        try {
            db.transaction(() -> {
                if (version == 0) {
                    createTables(db);
                    db.exec("PRAGMA application_id = " + APPLICATION);
                }
                if (version < 2) addIndexes(db);
                if (version < 3) {
                    db.exec("""
                            CREATE TABLE aggregation(
                                seq INTEGER PRIMARY KEY REFERENCES event ON DELETE CASCADE,
                                start_ms INTEGER NOT NULL,
                                operation_count INTEGER NOT NULL CHECK(operation_count >= 2)
                            )""");
                }
                requireTables(db);
                db.exec("PRAGMA user_version = " + VERSION);
                return null;
            });
        } catch (SQLException failure) {
            throw new SQLException("WorldScribe migration from v" + version + " failed"
                    + (backup == null ? "" : ", pre-migration backup: " + backup), failure);
        }
    }

    private static void requireTables(Database db) throws SQLException {
        if (db.scalar("""
                SELECT count(*) FROM sqlite_schema WHERE type = 'table'
                AND name IN ('event','type_history','type_tag','role','fact','space','world_sample','aggregation')""") != 8L) {
            throw new SQLException("Incomplete WorldScribe schema, restore the matching backup");
        }
    }

    private static void createTables(Database db) throws SQLException {
        db.exec("""
                CREATE TABLE type_history(
                    type_key TEXT NOT NULL, revision INTEGER NOT NULL,
                    fallback_name TEXT NOT NULL, unit TEXT,
                    PRIMARY KEY(type_key, revision)
                ) WITHOUT ROWID""");
        db.exec("""
                CREATE TABLE type_tag(
                    type_key TEXT NOT NULL, revision INTEGER NOT NULL, ordinal INTEGER NOT NULL, tag TEXT NOT NULL,
                    PRIMARY KEY(type_key, revision, ordinal),
                    FOREIGN KEY(type_key, revision) REFERENCES type_history
                ) WITHOUT ROWID""");
        db.exec("""
                CREATE TABLE space(
                    id INTEGER PRIMARY KEY, scope TEXT NOT NULL, dimension TEXT NOT NULL,
                    scheme TEXT NOT NULL, instance TEXT NOT NULL,
                    CHECK((scheme='worldscribe:world') = (instance='')),
                    UNIQUE(scope, dimension, scheme, instance)
                )""");
        db.exec("""
                CREATE TABLE event(
                    seq INTEGER PRIMARY KEY AUTOINCREMENT,
                    scope TEXT NOT NULL, producer TEXT NOT NULL, event_id TEXT NOT NULL,
                    type_key TEXT NOT NULL, revision INTEGER NOT NULL,
                    source_mod TEXT, occurred_ms INTEGER NOT NULL, correlation_id TEXT,
                    parent_scope TEXT, parent_producer TEXT, parent_id TEXT, observation_start_ms INTEGER,
                    payload_codec TEXT, payload_version INTEGER, payload BLOB,
                    UNIQUE(scope, producer, event_id),
                    FOREIGN KEY(type_key, revision) REFERENCES type_history
                )""");
        db.exec("""
                CREATE TABLE role(
                    seq INTEGER NOT NULL REFERENCES event ON DELETE CASCADE, ordinal INTEGER NOT NULL,
                    scope TEXT NOT NULL, occurred_ms INTEGER NOT NULL, role_key TEXT NOT NULL, evidence TEXT NOT NULL,
                    actor_kind TEXT NOT NULL, actor_id TEXT, actor_model TEXT,
                    actor_space INTEGER REFERENCES space, actor_x INTEGER, actor_y INTEGER, actor_z INTEGER,
                    related_kind TEXT, related_id TEXT, related_model TEXT,
                    related_space INTEGER REFERENCES space, related_x INTEGER, related_y INTEGER, related_z INTEGER,
                    PRIMARY KEY(seq, ordinal)
                ) WITHOUT ROWID""");
        db.exec("""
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
                ) WITHOUT ROWID""");
        db.exec("""
                CREATE TABLE world_sample(
                    seq INTEGER NOT NULL, ordinal INTEGER NOT NULL, scope TEXT NOT NULL,
                    space_id INTEGER NOT NULL REFERENCES space, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL,
                    occurred_ms INTEGER NOT NULL, PRIMARY KEY(seq, ordinal),
                    FOREIGN KEY(seq, ordinal) REFERENCES fact ON DELETE CASCADE
                ) WITHOUT ROWID""");
    }

    private static void addIndexes(Database db) throws SQLException {
        db.exec("CREATE INDEX event_time ON event(scope,occurred_ms DESC,seq DESC)");
        db.exec("CREATE INDEX event_type ON event(scope,type_key,occurred_ms DESC,seq DESC)");
        db.exec("CREATE INDEX event_source ON event(scope,source_mod,occurred_ms DESC,seq DESC)");
        db.exec("CREATE INDEX role_actor ON role(scope,actor_id,occurred_ms DESC,seq DESC) WHERE actor_id IS NOT NULL");
        db.exec("CREATE INDEX fact_position ON fact(scope,space_id,x,y,z,occurred_ms DESC,seq DESC) WHERE space_id IS NOT NULL");
        db.exec("CREATE INDEX fact_object ON fact(scope,object_id,occurred_ms DESC,seq DESC) WHERE object_id IS NOT NULL");
        db.exec("CREATE INDEX fact_subject ON fact(scope,subject_id,occurred_ms DESC,seq DESC) WHERE subject_id IS NOT NULL");
        db.exec("CREATE INDEX fact_resource ON fact(scope,resource_key,occurred_ms DESC,seq DESC) WHERE resource_key IS NOT NULL");
        db.exec("CREATE INDEX sample_position ON world_sample(scope,space_id,x,y,z,occurred_ms DESC,seq DESC)");
    }
}
