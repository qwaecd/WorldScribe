package p6game.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;
import p6game.Metrics;

@Pseudo
@Mixin(targets = "cn.qwaecd.worldscribe.core.WriteQueue$Pending", remap = false)
interface PendingMixin extends Metrics.Timestamp {
    @Override @Accessor("admittedAt") long p6game$admittedAt();
}
