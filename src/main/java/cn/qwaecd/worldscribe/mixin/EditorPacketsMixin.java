package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockEdits;
import cn.qwaecd.worldscribe.capture.CommandAudit;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.protocol.game.ServerboundSetCommandBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetJigsawBlockPacket;
import net.minecraft.network.protocol.game.ServerboundSetStructureBlockPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class EditorPacketsMixin {
    @Shadow public ServerPlayer player;

    @WrapOperation(method = {"performUnsignedChatCommand", "performSignedChatCommand"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/commands/Commands;performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"))
    private void worldscribe$dispatched(Commands commands, ParseResults<CommandSourceStack> parse, String input,
                                        Operation<Void> original) {
        try (var scope = new CommandAudit(player)) {
            original.call(commands, parse, input);
        }
    }

    @WrapMethod(method = "handleSetCommandBlock")
    private void worldscribe$editCommandBlock(ServerboundSetCommandBlockPacket packet, Operation<Void> original) {
        var edit = BlockEdits.at(player, packet.getPos(), true);
        original.call(packet);
        if (edit != null) edit.finish();
    }

    @WrapMethod(method = "handleSetStructureBlock")
    private void worldscribe$editStructureBlock(ServerboundSetStructureBlockPacket packet, Operation<Void> original) {
        var edit = BlockEdits.at(player, packet.getPos(), true);
        original.call(packet);
        if (edit != null) edit.finish();
    }

    @WrapMethod(method = "handleSetJigsawBlock")
    private void worldscribe$editJigsawBlock(ServerboundSetJigsawBlockPacket packet, Operation<Void> original) {
        var edit = BlockEdits.at(player, packet.getPos(), true);
        original.call(packet);
        if (edit != null) edit.finish();
    }
}
