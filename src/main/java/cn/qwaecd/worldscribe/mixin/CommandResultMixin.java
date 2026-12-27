package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.CommandAudit;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.brigadier.ResultConsumer;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.execution.tasks.ExecuteCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ExecuteCommand.class)
abstract class CommandResultMixin {
    @WrapOperation(method = "execute", at = @At(value = "INVOKE", target =
            "Lcom/mojang/brigadier/context/ContextChain;runExecutable(Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/Object;Lcom/mojang/brigadier/ResultConsumer;Z)I"))
    private int worldscribe$complete(CommandContext<Object> context, Object source, ResultConsumer<Object> receiver,
                                     boolean forked, Operation<Integer> original) {
        if (CommandAudit.current() == null) return original.call(context, source, receiver, forked);
        ResultConsumer<Object> observe = (actual, success, value) -> {
            receiver.onCommandComplete(actual, success, value);
            if (success) CommandAudit.success(actual);
        };
        return original.call(context, source, observe, forked);
    }
}
