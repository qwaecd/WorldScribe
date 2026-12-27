package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.world.phys.Vec3;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Optional coarse trajectory. Use a fixed local cell, not the changing center of mass. */
final class FlightTrail {
    record Sample(Position world, Instant time) {}
    private Map<UUID, Sample> previous = Map.of();
    private int interval;

    void tick(AirAudit.Running running, int seconds) {
        if (seconds != interval) {
            previous = Map.of();
            interval = seconds;
        }
        if (seconds <= 0 || running.server().getTickCount() % (seconds * 20) != 0) return;
        Map<UUID, Sample> next = new HashMap<>();
        var now = Instant.now();
        for (var level : running.server().getAllLevels()) {
            var ships = SubLevelContainer.getContainer(level);
            if (ships == null) continue;
            for (var ship : ships.getAllSubLevels()) {
                if (ship.isRemoved()) continue;
                AirAudit.guard(() -> {
                    var point = ship.logicalPose().transformPosition(Vec3.atCenterOf(ship.getPlot().getCenterBlock()));
                    var cell = cell(level.dimension().location().toString(), point.x, point.y, point.z);
                    if (cell == null) return;
                    UUID id = ship.getUniqueId();
                    var sample = new Sample(cell, now);
                    next.put(id, sample);
                    var draft = move(id, previous.get(id), sample);
                    if (draft != null) running.submit(ShipChange.TRAIL, draft);
                });
            }
        }
        previous = next;
    }

    static Position cell(String dimension, double x, double y, double z) {
        if (!fits(x) || !fits(y) || !fits(z)) return null;
        return Position.world(dimension, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    private static boolean fits(double n) {
        return n >= Integer.MIN_VALUE && n < Integer.MAX_VALUE + 1.0;
    }

    static Draft move(UUID ship, Sample before, Sample after) {
        if (before == null || !before.world.dimension().equals(after.world.dimension())
                || before.world.equals(after.world) || before.time.isAfter(after.time)) return null;
        var target = Target.of(new Ref("ship", ship.toString(), null, after.world), ShipChange.TRAIL.key);
        return Draft.at(UUID.randomUUID().toString(), after.time()).sourceMod("sable")
                .observationSince(before.time())
                .add(Fact.state(target, coordinates(before.world), coordinates(after.world), Basis.OBSERVATION));
    }

    private static Value coordinates(Position p) {
        return Value.of("(" + p.x() + "," + p.y() + "," + p.z() + ")");
    }
}
