package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.neoforge.AuditAddon;
import cn.qwaecd.worldscribe.api.neoforge.BlockSetting;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import dev.eriksonn.aeronautics.content.blocks.hot_air.hot_air_burner.HotAirBurnerBlockEntity;
import dev.eriksonn.aeronautics.content.blocks.hot_air.hot_air_burner.HotAirBurnerValueBehaviour;
import dev.eriksonn.aeronautics.content.blocks.hot_air.steam_vent.SteamVentBlockEntity;
import dev.eriksonn.aeronautics.content.blocks.propeller.bearing.propeller_bearing.PropellerBearingBlockEntity;
import dev.simulated_team.simulated.content.blocks.steering_wheel.SteeringWheelBlockEntity;
import dev.simulated_team.simulated.content.blocks.throttle_lever.ThrottleLeverBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

public final class FlightSettings {
    private final BlockSetting<Integer> heat, steam, limit, throttle, wheel;
    private final BlockSetting<String> thrust;

    FlightSettings(AuditAddon addon) {
        var aero = addon.forMod("aeronautics");
        heat = aero.intSetting("ws_aeronautics:hot_air", "燃烧器热空气设定量", "m³");
        steam = aero.intSetting("ws_aeronautics:steam", "蒸汽喷口设定量", "m³");
        thrust = aero.keySetting("ws_aeronautics:thrust", "螺旋桨推力方向");
        var sim = addon.forMod("simulated");
        limit = sim.intSetting("ws_aeronautics:steering_limit", "方向盘转角限制", "°");
        wheel = sim.intSetting("ws_aeronautics:steering", "方向盘目标转角", "m°");
        throttle = sim.intSetting("ws_aeronautics:throttle", "油门信号", null);
    }

    public static void scroll(ScrollValueBehaviour behaviour, Player player, Runnable original) {
        Runnable finish = AirAudit.read(() -> {
            var block = behaviour.blockEntity;
            if (!(block.getLevel() instanceof ServerLevel level) || !(player instanceof ServerPlayer actor)
                    || block.isRemoved() || AirAudit.player(actor) == null) return null;
            var current = AirAudit.current(level);
            if (current == null || block.getBehaviour(ScrollValueBehaviour.TYPE) != behaviour) return null;
            var settings = current.settings();
            if (behaviour instanceof HotAirBurnerValueBehaviour) {
                if (block instanceof SteamVentBlockEntity)
                    return watch(settings.steam, actor, block, behaviour::getValue);
                if (block instanceof HotAirBurnerBlockEntity)
                    return watch(settings.heat, actor, block, behaviour::getValue);
            }
            if (block instanceof SteeringWheelBlockEntity be && be.angleInput == behaviour)
                return watch(settings.limit, actor, block, behaviour::getValue);
            if (block instanceof PropellerBearingBlockEntity be && be.getThrustDirectionOption() == behaviour)
                return watch(settings.thrust, actor, block, () -> switch (be.getThrustDirectionOption().get()) {
                    case RIGHT_HANDED -> "aeronautics:pull_when_clockwise";
                    case LEFT_HANDED -> "aeronautics:push_when_clockwise";
                });
            return null;
        });
        original.run();
        if (finish != null) AirAudit.guard(finish);
    }

    public static void throttle(ThrottleLeverBlockEntity block, ServerPlayer player, Runnable original) {
        Runnable finish = AirAudit.read(() -> {
            if (!(block.getLevel() instanceof ServerLevel level) || AirAudit.player(player) == null) return null;
            var current = AirAudit.current(level);
            return current == null ? null : watch(current.settings().throttle, player, block, block::getState);
        });
        original.run();
        if (finish != null) AirAudit.guard(finish);
    }

    public static void wheel(SteeringWheelBlockEntity wheel, UUID id, float before) {
        if (!(wheel.getLevel() instanceof ServerLevel level) || !Float.isFinite(before)
                || !Float.isFinite(wheel.targetAngle)) return;
        var current = AirAudit.current(level);
        if (current == null) return;
        var player = level.getServer().getPlayerList().getPlayer(id);
        int oldTarget = Math.round(before * 1000);
        int newTarget = Math.round(wheel.targetAngle * 1000);
        if (oldTarget != newTarget && player != null)
            AirAudit.check(current.settings().wheel.changed(player, wheel, oldTarget, newTarget));
    }

    private static <T> Runnable watch(BlockSetting<T> setting, ServerPlayer actor, BlockEntity block, Supplier<T> read) {
        return compare(read, (before, after) -> AirAudit.check(setting.changed(actor, block, before, after)));
    }

    static <T> Runnable compare(Supplier<T> read, BiConsumer<T, T> write) {
        T before = read.get();
        return () -> {
            T after = read.get();
            if (!before.equals(after)) write.accept(before, after);
        };
    }
}
