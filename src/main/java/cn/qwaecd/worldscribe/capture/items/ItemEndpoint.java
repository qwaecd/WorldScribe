package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;

/** The primary cell and historical sample must always belong to the same target. */
record ItemEndpoint(Ref ref, Position sample) {
    Fact stock(String part, Resource item, long count) {
        var target = new Target(ref, "worldscribe:inventory", null, part);
        return Fact.amount(target, item, "item", count, Measure.STOCK, Basis.BEFORE_AFTER).withWorldSample(sample);
    }

    Fact transfer(Resource item, int count) {
        // Creative players and menu throws need not have changed the player's inventory.
        var target = Target.of(ref, "worldscribe:player_transfer");
        return Fact.amount(target, item, "item", count, Measure.HANDLED, Basis.CONFIRMED).withWorldSample(sample);
    }

    Fact process(String part, Resource item, long count) {
        var target = new Target(ref, "worldscribe:processing", null, part);
        return Fact.amount(target, item, "item", count, Measure.HANDLED,
                part.equals("result") ? Basis.CONFIRMED : Basis.BEFORE_AFTER).withWorldSample(sample);
    }

    Fact equipment(String slot, Value before, Value after) {
        var target = new Target(ref, "worldscribe:equipment", null, slot);
        return Fact.state(target, before, after, Basis.BEFORE_AFTER).withWorldSample(sample);
    }
}
