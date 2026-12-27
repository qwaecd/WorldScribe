package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Only pair fields still present on the same target. Never turn a missing reading into a reset. */
final class Changes {
    private Changes() {}

    static Draft draft(Ref actor, List<Fact> facts) {
        var draft = Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod("create");
        if (actor != null) draft.executor(actor, Evidence.DIRECT);
        facts.forEach(draft::add);
        return draft;
    }

    static List<Fact> settings(Ref owner, Position sample, Map<String, String> before, Map<String, String> after) {
        var changes = new ArrayList<Fact>();
        before.forEach((field, old) -> {
            String next = after.get(field);
            if (next != null && !next.equals(old)) {
                var target = Target.of(owner, "ws_create:" + field);
                changes.add(Fact.state(target, Value.of(field + "=" + old), Value.of(field + "=" + next),
                        Basis.BEFORE_AFTER).withWorldSample(sample));
            }
        });
        return changes;
    }

    static Fact block(BlockLocation location, String block, String before, String after) {
        return Fact.block(location.primary(), block, before, after).withWorldSample(location.worldSample());
    }

    static Fact presence(BlockLocation location, String kind, String id, String model, String description, boolean added) {
        var entity = new Ref(kind, id, model, location.primary());
        var value = Value.of(description);
        return Fact.state(Target.of(entity, "ws_create:presence"),
                added ? Value.ABSENT : value, added ? value : Value.ABSENT,
                Basis.BEFORE_AFTER).withWorldSample(location.worldSample());
    }
}
