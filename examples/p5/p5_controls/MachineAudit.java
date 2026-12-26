package example.controls;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.AuditAddon;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.logging.LogUtils;
import example.target.TestControls.Applied;
import example.target.TestControls.Moved;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class MachineAudit {
    private static final Logger LOG = LogUtils.getLogger();
    private record Writers(AuditWriter destroy, AuditWriter move) {}
    private final ConcurrentHashMap<MinecraftServer, Writers> active = new ConcurrentHashMap<>();

    MachineAudit(AuditAddon addon) {
        var destroy = addon.use("worldscribe:block_break", 1);
        var transfer = addon.define("p5_controls:transfer", 1, "搬运");
        addon.onReady(session -> {
            var audit = session.audit();
            active.put(session.server(), new Writers(audit.bind(destroy), audit.bind(transfer)));
            Probes.checkRead(audit);
        });
        addon.onClosing(session -> {
            var writers = active.remove(session.server());
            if (writers != null) Probes.checkClosed(writers.move());
        });
        NeoForge.EVENT_BUS.addListener(this::destroy);
        NeoForge.EVENT_BUS.addListener(this::move);
    }

    private static Draft action(Ref machine) {
        return Draft.at(UUID.randomUUID().toString(), Instant.now())
                .sourceMod("p5_target").executor(machine, Evidence.DIRECT);
    }

    private void destroy(Applied e) {
        var level = e.player.serverLevel();
        var writers = active.get(level.getServer());
        if (writers == null || !e.before.is(Blocks.STONE) || !e.after.isAir()) return;
        try {
            // This fixture resolves storage cells independently of block state, even after removal.
            var cell = WorldScribeApi.capture(level, e.pos);
            var machine = Ref.block(WorldScribeApi.position(level, e.pos.west()), "minecraft:diamond_block");
            var fact = Fact.block(cell.primary(), "minecraft:stone",
                    BlockStateParser.serialize(e.before), BlockStateParser.serialize(e.after));
            var draft = action(machine)
                    .add(fact.withWorldSample(cell.worldSample()));
            LOG.info("P5 machine {}", writers.destroy().trySubmit(draft));
        } catch (BlockLocation.Unresolved missing) {
            LOG.warn("P5 machine skipped: {}", missing.getMessage());
        }
    }

    private static Target barrel(BlockLocation cell) {
        return Target.of(Ref.block(cell.primary(), "minecraft:barrel"), "inventory");
    }

    private void move(Moved e) {
        var writers = active.get(e.level.getServer());
        if (writers == null) return;
        try {
            var machine = Ref.block(WorldScribeApi.position(e.level, e.machine), "minecraft:copper_block");
            var from = WorldScribeApi.capture(e.level, e.machine.east());
            var to = WorldScribeApi.capture(e.level, e.machine.east(2));
            var draft = action(machine).move(barrel(from), barrel(to),
                    new Resource("item", "minecraft:iron_ingot", null), "item", e.actual,
                    from.worldSample(), to.worldSample());
            LOG.info("P5 move {}", writers.move().trySubmit(draft, result -> LOG.info("P5 receipt {}", result)));
        } catch (BlockLocation.Unresolved missing) {
            LOG.warn("P5 move skipped: {}", missing.getMessage());
        }
    }
}
