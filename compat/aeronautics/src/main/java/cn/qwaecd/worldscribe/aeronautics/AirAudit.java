package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.AuditAddon;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

@Mod(AirAudit.ID)
public final class AirAudit {
    static final String ID = "ws_aeronautics";
    private static final Logger LOG = LogUtils.getLogger();
    private static final AtomicLong FAILURES = new AtomicLong();
    private static volatile Running active;
    private final ModConfigSpec.IntValue trailInterval;

    record Running(MinecraftServer server, Map<ShipChange, AuditWriter> writers, FlightSettings settings,
                   FlightTrail trail) {
        void submit(ShipChange event, Draft draft) {
            check(writers.get(event).trySubmit(draft));
        }
    }

    public AirAudit(IEventBus bus, ModContainer self) {
        var config = new ModConfigSpec.Builder();
        trailInterval = config.comment("0 disables ship trails. A positive value samples loaded ships every N seconds.")
                .defineInRange("trailIntervalSeconds", 0, 0, 86400);
        self.registerConfig(ModConfig.Type.SERVER, config.build());
        var addon = WorldScribeApi.attach(bus, self);
        var settings = new FlightSettings(addon);
        var types = new EnumMap<ShipChange, TypeRef>(ShipChange.class);
        for (ShipChange kind : ShipChange.values()) types.put(kind, addon.define(kind.key, 1, kind.label));
        addon.onReady(session -> {
            var writers = new EnumMap<ShipChange, AuditWriter>(ShipChange.class);
            types.forEach((kind, type) -> writers.put(kind, session.audit().bind(type)));
            active = new Running(session.server(), writers, settings, new FlightTrail());
        });
        addon.onClosing(session -> {
            var current = active;
            if (current != null && current.server() == session.server()) active = null;
        });
        NeoForge.EVENT_BUS.addListener(this::tick);
    }

    private void tick(ServerTickEvent.Post event) {
        var current = active;
        if (current == null || current.server() != event.getServer()) return;
        guard(() -> current.trail.tick(current, trailInterval.get()));
    }

    static Running current(ServerLevel level) {
        var current = active;
        return current != null && current.server == level.getServer() && current.server.isSameThread() ? current : null;
    }

    public static UUID player(Player player) {
        if (!(player instanceof ServerPlayer p) || p instanceof FakePlayer || !p.server.isSameThread()
                || p.hasDisconnected() || p.server.getPlayerList().getPlayer(p.getUUID()) != p) return null;
        return p.getUUID();
    }

    static void check(Admission admission) {
        if (admission instanceof Admission.Rejected rejected) report("rejected " + rejected.reason(), null);
    }

    // Never wrap, repeat or suppress the game invocation itself.
    public static <T> T read(Supplier<T> action) {
        try {
            return action.get();
        } catch (RuntimeException | LinkageError error) {
            report("capture error", error);
            return null;
        }
    }

    public static void guard(Runnable action) {
        read(() -> {
            action.run();
            return null;
        });
    }

    private static void report(String reason, Throwable failure) {
        long n = FAILURES.incrementAndGet();
        if (Long.bitCount(n) == 1) LOG.warn("Skipped Aeronautics audit ({} failures): {}", n, reason, failure);
    }
}
