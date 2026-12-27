package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.simulated_team.simulated.content.blocks.nameplate.NameplateBlockEntity;
import dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.time.Instant;
import java.util.UUID;

public final class ShipControls {
    private ShipControls() {}

    static Draft change(ShipChange type, UUID actor, BlockLocation cell, Value before, Value after, String model) {
        if (actor == null || before.equals(after)) return null;
        var position = cell.primary();
        var target = model == null ? new Ref("ship", position.instance(), null, position) : Ref.block(position, model);
        return Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod("simulated")
                .executor(Ref.player(actor.toString()), Evidence.DIRECT)
                .add(Fact.state(Target.of(target, type.key), before, after, Basis.BEFORE_AFTER)
                        .withWorldSample(cell.worldSample()));
    }

    public static void rename(NameplateBlockEntity be, Player actor, Runnable original) {
        Runnable finish = AirAudit.read(() -> {
            if (!(be.getLevel() instanceof ServerLevel level) || AirAudit.player(actor) == null) return null;
            var running = AirAudit.current(level);
            if (running == null) return null;
            String name = be.getName();
            return () -> {
                if (be.isRemoved() || !level.isLoaded(be.getBlockPos()) || level.getBlockEntity(be.getBlockPos()) != be
                        || name.equals(be.getName())) return;
                String model = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString();
                Draft draft = change(ShipChange.RENAME, AirAudit.player(actor), WorldScribeApi.capture(level, be.getBlockPos()),
                        Value.of(name), Value.of(be.getName()), model);
                if (draft != null) running.submit(ShipChange.RENAME, draft);
            };
        });
        original.run();
        if (finish != null) AirAudit.guard(finish);
    }

    public static void toggle(PhysicsStaffServerHandler handler, UUID id, Player actor, Runnable original) {
        Runnable finish = AirAudit.read(() -> {
            if (AirAudit.player(actor) == null || !(actor.level() instanceof ServerLevel level)) return null;
            var running = AirAudit.current(level);
            var container = SubLevelContainer.getContainer(level);
            if (running == null || container == null) return null;
            var ship = container.getSubLevel(id);
            if (ship == null || ship.isRemoved()) return null;
            boolean before = handler.isLocked(ship);
            return () -> {
                if (ship.isRemoved() || container.getSubLevel(id) != ship) return;
                var cell = WorldScribeApi.capture(level, ship.getPlot().getCenterBlock());
                if (!id.toString().equals(cell.primary().instance())) return;
                var draft = change(ShipChange.LOCK, AirAudit.player(actor), cell, Value.of(before),
                        Value.of(handler.isLocked(ship)), null);
                if (draft != null) running.submit(ShipChange.LOCK, draft);
            };
        });
        original.run();
        if (finish != null) AirAudit.guard(finish);
    }

    public static void startDrag(ServerLevel level, UUID actor, UUID id) {
        var running = AirAudit.current(level);
        if (running == null || !actor.equals(AirAudit.player(level.getPlayerByUUID(actor)))) return;
        var container = SubLevelContainer.getContainer(level);
        if (container == null) return;
        var ship = container.getSubLevel(id);
        if (ship == null || ship.isRemoved()) return;
        var cell = WorldScribeApi.capture(level, ship.getPlot().getCenterBlock());
        if (!id.toString().equals(cell.primary().instance())) return;
        running.submit(ShipChange.DRAG, change(ShipChange.DRAG, actor, cell, Value.of(false), Value.of(true), null));
    }
}
