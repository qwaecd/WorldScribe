package example.controls;

import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import example.target.TestControls.Applied;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

@Mod("p5_controls")
public final class ControlAudit {
    public ControlAudit(IEventBus bus, ModContainer self) {
        var addon = WorldScribeApi.attach(bus, self);
        var fields = addon.forMod("p5_target");
        var power = fields.booleanSetting("p5_controls:power", "通电");
        var mode = fields.keySetting("p5_controls:mode", "比较模式");
        NeoForge.EVENT_BUS.addListener((Applied e) -> {
            var level = e.player.serverLevel();
            if (e.before.is(Blocks.LEVER) && e.after.is(Blocks.LEVER)) {
                boolean before = e.before.getValue(POWERED);
                boolean after = e.after.getValue(POWERED);
                power.changed(e.player, level, e.pos, before, after);
                Probes.checkGuards(power, e, before, after);
            } else if (e.before.is(Blocks.COMPARATOR) && e.after.is(Blocks.COMPARATOR)) {
                mode.changed(e.player, level, e.pos,
                        "minecraft:" + e.before.getValue(MODE_COMPARATOR).getSerializedName(),
                        "minecraft:" + e.after.getValue(MODE_COMPARATOR).getSerializedName());
            }
        });
        new MachineAudit(addon);
    }
}
