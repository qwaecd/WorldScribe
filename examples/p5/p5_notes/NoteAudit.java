package example.notes;

import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import example.target.TestControls.Applied;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.NOTE;

@Mod("p5_notes")
public final class NoteAudit {
    public NoteAudit(IEventBus bus, ModContainer self) {
        var fields = WorldScribeApi.attach(bus, self).forMod("p5_target");
        var note = fields.intSetting("p5_notes:note", "音高", "半音");
        NeoForge.EVENT_BUS.addListener((Applied event) -> {
            if (event.before.is(Blocks.NOTE_BLOCK) && event.after.is(Blocks.NOTE_BLOCK)) {
                note.changed(event.player, event.player.serverLevel(), event.pos,
                        event.before.getValue(NOTE), event.after.getValue(NOTE));
            }
        });
    }
}
