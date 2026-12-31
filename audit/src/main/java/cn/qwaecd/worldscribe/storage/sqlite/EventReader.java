package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Expand only the selected page. All selects share one snapshot, including type and space names. */
final class EventReader {
    private static final class Details {
        final List<Role> roles = new ArrayList<>();
        final List<Fact> facts = new ArrayList<>();
        final List<Integer> matched = new ArrayList<>();
        EventView view;
    }

    private record TypeId(String key, int revision) {}

    private static final Page EMPTY = new Page(List.of(), null);

    static TypeDef type(Database db, String key, int revision) throws SQLException {
        try (var type = db.query("SELECT fallback_name,unit FROM type_history WHERE type_key=? AND revision=?", key, revision)) {
            if (!type.next()) return null;
            List<String> tags = new ArrayList<>();
            try (var rows = db.query("SELECT tag FROM type_tag WHERE type_key=? AND revision=? ORDER BY ordinal", key, revision)) {
                while (rows.next()) tags.add(rows.getString(1));
            }
            return new TypeDef(key, revision, type.getString(1), tags, type.getString(2));
        }
    }

    static Optional<CommitResult> verify(Database db, AuditEvent candidate) throws SQLException {
        EventKey key = candidate.key();
        Long seq = db.scalar("SELECT seq FROM event WHERE scope=? AND producer=? AND event_id=?",
                key.scope(), key.producer(), key.eventId());
        if (seq == null) return Optional.empty();
        var details = new Details();
        expand(db, Map.of(seq, details), Search.matched(Query.all(), null));
        return Optional.of(details.view.event().equals(candidate)
                ? CommitResult.ALREADY_COMMITTED : CommitResult.CONFLICT);
    }

    static Page find(Database db, String scope, Query query) throws SQLException {
        Long space = null;
        if (query.position() != null) {
            space = EventWriter.spaceId(db, scope, query.position());
            if (space == null) return EMPTY;
        }
        long watermark = query.cursor() == null
                ? db.scalar("SELECT coalesce(max(seq),0) FROM event") : query.cursor().watermarkSeq();
        Search plan = Search.page(scope, query, space, watermark);
        Map<Long, Details> page = new LinkedHashMap<>();
        Cursor next = null;
        try (var keys = db.query(plan.sql(), plan.args())) {
            long time = 0;
            long seq = 0;
            while (keys.next()) {
                if (page.size() == query.limit()) {
                    next = new Cursor(watermark, time, seq);
                    break;
                }
                time = keys.getLong(1);
                seq = keys.getLong(2);
                page.put(seq, new Details());
            }
        }
        if (page.isEmpty()) return EMPTY;
        expand(db, page, Search.matched(query, space));
        return new Page(page.values().stream().map(row -> row.view).toList(), next);
    }

    private static void expand(Database db, Map<Long, Details> page, Search match) throws SQLException {
        String ids = "(" + Search.markers(page.size()) + ")";
        Object[] seqs = page.keySet().toArray();
        try (var roles = db.query("""
                SELECT r.*, a.dimension actor_dimension, a.scheme actor_scheme, a.instance actor_instance,
                       b.dimension related_dimension, b.scheme related_scheme, b.instance related_instance
                FROM role r
                LEFT JOIN space a ON r.actor_space=a.id
                LEFT JOIN space b ON r.related_space=b.id
                WHERE r.seq IN %s ORDER BY r.seq,r.ordinal""".formatted(ids), seqs)) {
            while (roles.next()) {
                Role role = new Role(roles.getString("role_key"), ref(roles, "actor_"),
                        Evidence.valueOf(roles.getString("evidence")), ref(roles, "related_"));
                page.get(roles.getLong("seq")).roles.add(role);
            }
        }
        Object[] filters = match.args();
        Object[] args = Arrays.copyOf(filters, filters.length + seqs.length);
        System.arraycopy(seqs, 0, args, filters.length, seqs.length);
        try (var facts = db.query("""
                SELECT f.*, (%s) matched,
                       a.dimension object_dimension, a.scheme object_scheme, a.instance object_instance,
                       b.dimension subject_dimension, b.scheme subject_scheme, b.instance subject_instance,
                       s.x sample_x, s.y sample_y, s.z sample_z
                FROM fact f
                LEFT JOIN space a ON f.space_id=a.id
                LEFT JOIN space b ON f.subject_space=b.id
                LEFT JOIN world_sample s ON (s.seq,s.ordinal)=(f.seq,f.ordinal)
                WHERE f.seq IN %s ORDER BY f.seq,f.ordinal""".formatted(match.sql(), ids), args)) {
            while (facts.next()) {
                Details details = page.get(facts.getLong("seq"));
                Ref object = ref(facts, "object_");
                Target target = new Target(object, facts.getString("facet"), ref(facts, "subject_"), facts.getString("part"));
                Position sample = facts.getObject("sample_x") == null ? null :
                        Position.world(object.position().dimension(), facts.getInt("sample_x"),
                                facts.getInt("sample_y"), facts.getInt("sample_z"));
                if (facts.getBoolean("matched")) details.matched.add(facts.getInt("ordinal"));
                details.facts.add(new Fact(target, Basis.valueOf(facts.getString("basis")), change(facts), sample));
            }
        }
        Map<TypeId, TypeDef> types = new HashMap<>();
        try (var header = db.query("""
                SELECT e.*, a.start_ms, a.operation_count FROM event e
                LEFT JOIN aggregation a ON a.seq=e.seq WHERE e.seq IN %s""".formatted(ids), seqs)) {
            while (header.next()) {
                Details details = page.get(header.getLong("seq"));
                TypeId id = new TypeId(header.getString("type_key"), header.getInt("revision"));
                TypeDef type = types.get(id);
                if (type == null) {
                    type = type(db, id.key(), id.revision());
                    if (type == null) throw new SQLException("Missing type history: " + id);
                    types.put(id, type);
                }
                EventKey key = new EventKey(header.getString("scope"), header.getString("producer"), header.getString("event_id"));
                EventKey parent = header.getString("parent_id") == null ? null :
                        new EventKey(header.getString("parent_scope"), header.getString("parent_producer"), header.getString("parent_id"));
                Payload payload = header.getString("payload_codec") == null ? null :
                        new Payload(header.getString("payload_codec"), header.getInt("payload_version"), header.getBytes("payload"));
                long start = header.getLong("observation_start_ms");
                Long observation = header.wasNull() ? null : start;
                int count = header.getInt("operation_count");
                var aggregation = header.wasNull() ? null :
                        new AuditEvent.Aggregation(header.getLong("start_ms"), count);
                var event = new AuditEvent(key, type, header.getString("source_mod"), header.getLong("occurred_ms"),
                        header.getString("correlation_id"), parent, observation, details.roles, details.facts, payload, aggregation);
                details.view = new EventView(event, details.matched);
            }
        }
    }

    private static Change change(ResultSet row) throws SQLException {
        if (row.getString("before_kind") != null) {
            return new State(new Value(Value.Kind.valueOf(row.getString("before_kind")), row.getString("before_value")),
                    new Value(Value.Kind.valueOf(row.getString("after_kind")), row.getString("after_value")));
        }
        if (row.getString("resource_key") != null) {
            Resource resource = new Resource(row.getString("resource_kind"), row.getString("resource_key"),
                    row.getString("resource_variant"));
            int pair = row.getInt("movement_no");
            Integer number = row.wasNull() ? null : pair;
            return new Amount(resource, row.getString("unit"), row.getLong("signed_delta"),
                    Measure.valueOf(row.getString("measure")), number);
        }
        return new Occurrence();
    }

    private static Ref ref(ResultSet row, String prefix) throws SQLException {
        String kind = row.getString(prefix + "kind");
        if (kind == null) return null;
        String dimension = row.getString(prefix + "dimension");
        String coord = prefix.equals("object_") ? "" : prefix;
        Position position = dimension == null ? null :
                new Position(dimension, row.getString(prefix + "scheme"), row.getString(prefix + "instance"),
                        row.getInt(coord + "x"), row.getInt(coord + "y"), row.getInt(coord + "z"));
        return new Ref(kind, row.getString(prefix + "id"), row.getString(prefix + "model"), position);
    }
}
