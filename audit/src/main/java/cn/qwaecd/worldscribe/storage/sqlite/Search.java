package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.Direction;
import cn.qwaecd.worldscribe.api.Query;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Select event IDs using an ordered index first. Bind all values, including dimension lists. */
final class Search {
    private final StringBuilder sql = new StringBuilder();
    private final List<Object> args = new ArrayList<>();

    static String markers(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    static Search page(String scope, Query query, Long space, long watermark) {
        var plan = new Search();
        plan.branch(scope, query, space, watermark, false);
        if (query.incident()) {
            plan.sql.append(" UNION ");
            plan.branch(scope, query, space, watermark, true);
        }
        plan.add(" ORDER BY 1 DESC, 2 DESC LIMIT ?", query.limit() + 1);
        return plan;
    }

    String sql() { return sql.toString(); }
    Object[] args() { return args.toArray(); }

    private void add(String part, Object... params) {
        sql.append(part);
        Collections.addAll(args, params);
    }

    private void branch(String scope, Query q, Long space, long watermark, boolean sample) {
        boolean indexedFact = space != null || q.objectId() != null || q.subjectId() != null || q.resource() != null;
        boolean indexedActor = !indexedFact && q.actorId() != null;
        String start = sample ? "s" : indexedFact ? "f" : indexedActor ? "r" : "e";
        String table = switch (start) {
            case "s" -> "world_sample s CROSS JOIN fact f ON (f.seq,f.ordinal)=(s.seq,s.ordinal)";
            case "f" -> "fact f";
            case "r" -> "role r";
            default -> "event e";
        };
        // CROSS JOIN keeps the point lookup on the outside of the loop even on sparse maps.
        add("SELECT DISTINCT " + start + ".occurred_ms," + start + ".seq FROM " + table);
        if (!start.equals("e")) add(" CROSS JOIN event e ON e.seq=" + start + ".seq");
        add(" WHERE " + start + ".scope=? AND " + start + ".seq<=?", scope, watermark);
        if (q.cursor() != null) {
            add(" AND (" + start + ".occurred_ms," + start + ".seq)<(?,?)", q.cursor().occurredMillis(), q.cursor().seq());
        }
        if (q.fromMillis() != null) add(" AND " + start + ".occurred_ms>=?", q.fromMillis());
        if (q.untilMillis() != null) add(" AND " + start + ".occurred_ms<?", q.untilMillis());
        if (q.key() != null) {
            add(" AND e.scope=? AND e.producer=? AND e.event_id=?", q.key().scope(), q.key().producer(), q.key().eventId());
        }
        if (q.typeKey() != null) add(" AND e.type_key=?", q.typeKey());
        var group = q.types().group();
        if (group != null) {
            add(" AND e.type_key " + (q.types().exclude() ? "NOT IN" : "IN")
                    + " (" + markers(group.size()) + ")", group.toArray());
        }
        if (q.revision() != null) add(" AND e.revision=?", q.revision());
        if (q.sourceMod() != null) add(" AND e.source_mod=?", q.sourceMod());
        if (q.tag() != null) {
            add(" AND EXISTS(SELECT 1 FROM type_tag t WHERE t.type_key=e.type_key AND t.revision=e.revision AND t.tag=?)", q.tag());
        }
        if (q.actorId() != null || q.role() != null || q.actorKind() != null) {
            if (!indexedActor) add(" AND EXISTS(SELECT 1 FROM role r WHERE r.seq=e.seq");
            add(" AND r.evidence='DIRECT'");
            if (q.actorId() != null) add(" AND r.actor_id=?", q.actorId());
            if (q.actorKind() != null) add(" AND r.actor_kind=?", q.actorKind());
            if (q.role() != null) add(" AND r.role_key=?", q.role());
            visible("r.actor_space", q.dimensions(), true);
            visible("r.related_space", q.dimensions(), true);
            if (!indexedActor) add(")");
        }
        if (space != null) add(" AND " + cell(start), space, q.position().x(), q.position().y(), q.position().z());
        if (indexedFact) {
            factConditions(q);
        } else if (q.direction() != null || q.dimensions() != null || q.objectKind() != null) {
            add(" AND EXISTS(SELECT 1 FROM fact f WHERE f.seq=e.seq");
            factConditions(q);
            add(")");
        }
    }

    private static String cell(String alias) {
        return "(" + alias + ".space_id," + alias + ".x," + alias + ".y," + alias + ".z)=(?,?,?,?)";
    }

    /** Same predicates when marking the ordinals of already selected events. */
    static Search matched(Query q, Long space) {
        var match = new Search();
        if (space == null) {
            match.add("1");
        } else {
            Object[] values = { space, q.position().x(), q.position().y(), q.position().z() };
            match.add("(" + cell("f"), values);
            if (q.incident()) match.add(" OR " + cell("s"), values);
            match.add(")");
        }
        match.factConditions(q);
        return match;
    }

    private void factConditions(Query q) {
        if (q.objectKind() != null) add(" AND f.object_kind=?", q.objectKind());
        if (q.objectId() != null) add(" AND f.object_id=?", q.objectId());
        if (q.subjectId() != null) add(" AND f.subject_id=?", q.subjectId());
        if (q.resource() != null) add(" AND f.resource_key=?", q.resource());
        if (q.direction() == Direction.POSITIVE) add(" AND f.signed_delta>0");
        if (q.direction() == Direction.NEGATIVE) add(" AND f.signed_delta<0");
        visible("f.space_id", q.dimensions(), false);
        visible("f.subject_space", q.dimensions(), true);
    }

    private void visible(String column, Set<String> allowed, boolean optional) {
        if (allowed == null) return;
        add(" AND (");
        if (optional) add(column + " IS NULL OR ");
        add(column + " IN (SELECT id FROM space WHERE dimension IN (" + markers(allowed.size()) + ")))", allowed.toArray());
    }
}
