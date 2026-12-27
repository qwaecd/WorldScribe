package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.neoforge.BlockSetting;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.logging.LogUtils;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.content.kinetics.speedController.SpeedControllerBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;

@Mod("ws_create")
public final class CreateAudit {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<String, Long> FAILURES = new HashMap<>();
    private static final SpeedCapture CAPTURE = new SpeedCapture(CreateAudit::report);
    private static volatile CreateAudit instance;

    private final BlockSetting<Integer> target;
    private final BlockSetting<Integer> motor;

    public CreateAudit(IEventBus bus, ModContainer self) {
        var addon = WorldScribeApi.attach(bus, self);
        var settings = addon.forMod("create");
        CreateEvents.install(addon);
        target = settings.intSetting("ws_create:target_speed", "目标转速", "RPM");
        motor = settings.intSetting("ws_create:motor_speed", "马达设定转速", "RPM");
        instance = this;
    }

    public static void observe(KineticScrollValueBehaviour behaviour, Player actor, Runnable original) {
        var audit = instance;
        if (audit == null || !(actor instanceof ServerPlayer player) || !player.server.isSameThread()) {
            original.run();
            return;
        }
        CAPTURE.observe(behaviour, () -> read(behaviour, player), original, (field, before, after) -> {
            var setting = field == SpeedCapture.Field.TARGET ? audit.target : audit.motor;
            return setting.changed(player, behaviour.blockEntity, before, after);
        });
    }

    private static SpeedCapture.Reading read(KineticScrollValueBehaviour behaviour, ServerPlayer player) {
        var be = behaviour.blockEntity;
        if (player instanceof FakePlayer || !(be.getLevel() instanceof ServerLevel level)
                || player.serverLevel() != level || player.hasDisconnected()
                || level.getServer().getPlayerList().getPlayer(player.getUUID()) != player
                || be.isRemoved() || !level.isLoaded(be.getBlockPos())
                || level.getBlockEntity(be.getBlockPos()) != be) return null;

        String block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(be.getBlockPos()).getBlock()).toString();
        var registered = be.getBehaviour(ScrollValueBehaviour.TYPE);
        if (be instanceof SpeedControllerBlockEntity controller) {
            return SpeedCapture.Field.TARGET.match(block, be, behaviour, registered, controller.targetSpeed,
                    behaviour.getValue());
        }
        if (be instanceof CreativeMotorBlockEntity motor) {
            return SpeedCapture.Field.MOTOR.match(block, be, behaviour, registered, motor.generatedSpeed,
                    behaviour.getValue());
        }
        return null;
    }

    private static synchronized void report(String reason, Throwable failure) {
        long count = FAILURES.merge(reason, 1L, Long::sum);
        if (Long.bitCount(count) == 1) LOG.warn("Skipped Create speed audit ({} times): {}", count, reason, failure);
    }
}
