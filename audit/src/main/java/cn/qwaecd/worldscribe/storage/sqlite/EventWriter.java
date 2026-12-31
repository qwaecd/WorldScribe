package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An instance belongs to a single write transaction. Discard its ID cache on any rollback. */
final class EventWriter {
    private record SpaceKey(String scope, String dimension, String scheme, String instance) {}

    private final Database db;
    private final Map<SpaceKey, Long> spaces = new HashMap<>();

    EventWriter(Database db) {
        this.db = db;
    }

    void register(TypeDef type) throws SQLException {
        TypeDef prior = EventReader.type(db, type.key(), type.revision());
        if (prior != null) {
            if (!prior.equals(type)) {
                throw new SQLException("Type differs from history: " + type.key() + "@" + type.revision());
            }
            return;
        }
        db.update("INSERT INTO type_history(type_key,revision,fallback_name,unit) VALUES(?,?,?,?)",
                type.key(), type.revision(), type.fallbackName(), type.unit());
        for (int i = 0; i < type.tags().size(); i++) {
            db.update("INSERT INTO type_tag(type_key,revision,ordinal,tag) VALUES(?,?,?,?)",
                    type.key(), type.revision(), i, type.tags().get(i));
        }
    }

    CommitResult insert(AuditEvent event) throws SQLException {
        EventKey key = event.key();
        EventKey parent = event.parent();
        Payload payload = event.payload();
        Long seq = db.scalar("""
                INSERT INTO event(scope,producer,event_id,type_key,revision,source_mod,occurred_ms,correlation_id,
                                  parent_scope,parent_producer,parent_id,observation_start_ms,
                                  payload_codec,payload_version,payload)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(scope,producer,event_id) DO NOTHING RETURNING seq""",
                key.scope(), key.producer(), key.eventId(), event.type().key(), event.type().revision(),
                event.sourceMod(), event.occurredMillis(), event.correlationId(),
                parent == null ? null : parent.scope(), parent == null ? null : parent.producer(),
                parent == null ? null : parent.eventId(), event.observationStartMillis(),
                payload == null ? null : payload.codec(), payload == null ? null : payload.version(),
                payload == null ? null : payload.bytes());
        if (seq == null) {
            // Compare typed values, including role/fact order and payload bytes, never physical row IDs.
            return EventReader.verify(db, event).orElseThrow(() -> new SQLException("Key disappeared: " + key));
        }
        var aggregation = event.aggregation();
        if (aggregation != null) {
            db.update("INSERT INTO aggregation(seq,start_ms,operation_count) VALUES(?,?,?)",
                    seq, aggregation.startMillis(), aggregation.operationCount());
        }
        int ordinal = 0;
        for (Role role : event.roles()) {
            var args = fields(seq, ordinal++, key.scope(), event.occurredMillis(), role.key(), role.evidence());
            reference(args, key.scope(), role.who());
            reference(args, key.scope(), role.relatedTo());
            db.update("""
                    INSERT INTO role(seq,ordinal,scope,occurred_ms,role_key,evidence,
                                     actor_kind,actor_id,actor_model,actor_space,actor_x,actor_y,actor_z,
                                     related_kind,related_id,related_model,related_space,related_x,related_y,related_z)
                    VALUES(?,?,?,?,?,?, ?,?,?,?,?,?,?, ?,?,?,?,?,?,?)""", args.toArray());
        }
        ordinal = 0;
        for (Fact fact : event.facts()) {
            fact(seq, ordinal++, key.scope(), event.occurredMillis(), fact);
        }
        return CommitResult.COMMITTED;
    }

    private void fact(long seq, int ordinal, String scope, long occurred, Fact fact) throws SQLException {
        var args = fields(seq, ordinal, scope, occurred);
        Target target = fact.target();
        reference(args, scope, target.object());
        args.add(target.facet());
        args.add(target.part());
        args.add(fact.basis());
        reference(args, scope, target.subject());
        switch (fact.change()) {
            case State state -> {
                args.add(state.before().kind());
                args.add(state.before().text());
                args.add(state.after().kind());
                args.add(state.after().text());
                args.addAll(java.util.Collections.nCopies(7, null));
            }
            case Amount amount -> {
                args.addAll(java.util.Collections.nCopies(4, null));
                args.add(amount.resource().kind());
                args.add(amount.resource().key());
                args.add(amount.resource().variant());
                args.add(amount.unit());
                args.add(amount.signedDelta());
                args.add(amount.measure());
                args.add(amount.movementNo());
            }
            case Occurrence ignored -> args.addAll(java.util.Collections.nCopies(11, null));
        }
        db.update("""
                INSERT INTO fact(seq,ordinal,scope,occurred_ms,
                                 object_kind,object_id,object_model,space_id,x,y,z,facet,part,basis,
                                 subject_kind,subject_id,subject_model,subject_space,subject_x,subject_y,subject_z,
                                 before_kind,before_value,after_kind,after_value,
                                 resource_kind,resource_key,resource_variant,unit,signed_delta,measure,movement_no)
                VALUES(?,?,?,?, ?,?,?,?,?,?,?, ?,?,?, ?,?,?,?,?,?,?, ?,?,?,?, ?,?,?,?,?,?,?)""", args.toArray());

        Position sample = fact.worldSample();
        if (sample != null) {
            Position cell = target.object().position();
            if (cell == null || cell.isWorld() || !sample.isWorld() || !sample.dimension().equals(cell.dimension())) {
                throw new SQLException("Sample requires a local cell in the same parent dimension");
            }
            db.update("""
                    INSERT INTO world_sample(seq,ordinal,scope,space_id,x,y,z,occurred_ms)
                    VALUES(?,?,?,?,?,?,?,?)""",
                    seq, ordinal, scope, space(scope, sample), sample.x(), sample.y(), sample.z(), occurred);
        }
    }

    private static List<Object> fields(Object... items) {
        List<Object> args = new ArrayList<>(32);
        java.util.Collections.addAll(args, items);
        return args;
    }

    private void reference(List<Object> args, String scope, Ref ref) throws SQLException {
        if (ref == null) {
            args.addAll(java.util.Collections.nCopies(7, null));
            return;
        }
        args.add(ref.kind());
        args.add(ref.id());
        args.add(ref.model());
        Position cell = ref.position();
        if (cell == null) {
            args.addAll(java.util.Collections.nCopies(4, null));
        } else {
            args.add(space(scope, cell));
            args.add(cell.x());
            args.add(cell.y());
            args.add(cell.z());
        }
    }

    private long space(String scope, Position cell) throws SQLException {
        SpaceKey key = new SpaceKey(scope, cell.dimension(), cell.scheme(), cell.instance());
        Long id = spaces.get(key);
        if (id != null) return id;
        id = spaceId(db, scope, cell);
        if (id == null) {
            id = db.scalar("INSERT INTO space(scope,dimension,scheme,instance) VALUES(?,?,?,?) RETURNING id",
                    scope, cell.dimension(), cell.scheme(), cell.instance());
        }
        spaces.put(key, id);
        return id;
    }

    static Long spaceId(Database db, String scope, Position cell) throws SQLException {
        return db.scalar("SELECT id FROM space WHERE scope=? AND dimension=? AND scheme=? AND instance=?",
                scope, cell.dimension(), cell.scheme(), cell.instance());
    }
}
