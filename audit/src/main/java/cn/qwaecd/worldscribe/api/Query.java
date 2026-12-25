package cn.qwaecd.worldscribe.api;

import java.util.Set;

/**
 * Immutable filters. Null criteria are unconstrained. All target criteria apply to a single
 * fact. Time intervals use an inclusive start and exclusive end in epoch milliseconds.
 */
public record Query(TargetFilter targets, ActorFilter actors, TypeFilter types, String sourceMod,
                    EventKey key, Long fromMillis, Long untilMillis, Set<String> dimensions,
                    int limit, Cursor cursor) {
    public record TargetFilter(Position position, boolean incident, String resource,
                               Direction direction, String objectId, String subjectId) {}
    public record ActorFilter(String role, String kind, String actorId) {}
    public record TypeFilter(String typeKey, Integer revision, String tag) {}

    public Query {
        if (dimensions != null) dimensions = Set.copyOf(dimensions);
    }

    public static Query all() {
        return create(null, false);
    }

    public static Query at(Position cell) {
        return create(java.util.Objects.requireNonNull(cell), false);
    }

    public static Query incidentAt(Position worldCell) {
        return create(java.util.Objects.requireNonNull(worldCell), true);
    }

    private static Query create(Position position, boolean incident) {
        return new Query(new TargetFilter(position, incident, null, null, null, null),
                new ActorFilter(null, null, null), new TypeFilter(null, null, null),
                null, null, null, null, null, 20, null);
    }

    public Position position() { return targets.position(); }
    public boolean incident() { return targets.incident(); }
    public String resource() { return targets.resource(); }
    public Direction direction() { return targets.direction(); }
    public String objectId() { return targets.objectId(); }
    public String subjectId() { return targets.subjectId(); }
    public String role() { return actors.role(); }
    public String actorId() { return actors.actorId(); }
    public String actorKind() { return actors.kind(); }
    public String typeKey() { return types.typeKey(); }
    public Integer revision() { return types.revision(); }
    public String tag() { return types.tag(); }

    public Query actor(String role, String id) {
        return actor(role, null, id);
    }

    public Query actor(String role, String kind, String id) {
        return new Query(targets, new ActorFilter(role, kind, id), types, sourceMod, key,
                fromMillis, untilMillis, dimensions, limit, cursor);
    }

    public Query type(String name) {
        return type(name, null);
    }

    public Query type(String name, Integer revision) {
        return new Query(targets, actors, new TypeFilter(name, revision, tag()), sourceMod,
                key, fromMillis, untilMillis, dimensions, limit, cursor);
    }

    public Query tag(String value) {
        return new Query(targets, actors, new TypeFilter(typeKey(), revision(), value), sourceMod,
                key, fromMillis, untilMillis, dimensions, limit, cursor);
    }

    private Query withTargets(TargetFilter value) {
        return new Query(value, actors, types, sourceMod, key, fromMillis, untilMillis,
                dimensions, limit, cursor);
    }

    public Query resource(String resource, Direction direction) {
        return withTargets(new TargetFilter(position(), incident(), resource, direction, objectId(), subjectId()));
    }

    public Query object(String id) {
        return withTargets(new TargetFilter(position(), incident(), resource(), direction(), id, subjectId()));
    }

    public Query subject(String id) {
        return withTargets(new TargetFilter(position(), incident(), resource(), direction(), objectId(), id));
    }

    public Query range(Long startInclusive, Long endExclusive) {
        return new Query(targets, actors, types, sourceMod, key, startInclusive, endExclusive,
                dimensions, limit, cursor);
    }

    public Query key(EventKey value) {
        java.util.Objects.requireNonNull(value);
        return new Query(targets, actors, types, sourceMod, value, fromMillis, untilMillis,
                dimensions, limit, cursor);
    }

    public Query source(String value) {
        return new Query(targets, actors, types, value, key, fromMillis, untilMillis, dimensions, limit, cursor);
    }

    public Query dimensions(Set<String> value) {
        return new Query(targets, actors, types, sourceMod, key, fromMillis, untilMillis, value, limit, cursor);
    }

    public Query limit(int value) {
        return new Query(targets, actors, types, sourceMod, key, fromMillis, untilMillis, dimensions, value, cursor);
    }

    public Query after(Cursor next) {
        return new Query(targets, actors, types, sourceMod, key, fromMillis, untilMillis, dimensions, limit, next);
    }
}
