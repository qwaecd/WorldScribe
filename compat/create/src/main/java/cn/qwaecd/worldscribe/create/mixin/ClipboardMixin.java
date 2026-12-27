package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.PlayerEdits;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.equipment.clipboard.ClipboardValueSettingsHandler;
import com.simibubi.create.content.equipment.clipboard.ClipboardBlockItem;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ClipboardValueSettingsHandler.class, remap = false)
abstract class ClipboardMixin {
    @WrapMethod(method = "leftClickToPaste")
    private static void wsCreate$paste(PlayerInteractEvent.LeftClickBlock event, Operation<Void> original) {
        var edit = event.getItemStack().getItem() instanceof ClipboardBlockItem
                ? CreateEvents.begin(() -> PlayerEdits.paste(event.getEntity(), event.getLevel(), event.getPos())) : null;
        original.call(event);
        CreateEvents.finish(edit);
    }
}
