package p6game.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import p6game.Metrics;

import java.util.List;

@Pseudo
@Mixin(targets = "cn.qwaecd.worldscribe.core.WriteQueue", remap = false)
abstract class QueueMixin {
    @Inject(method = "finish", at = @At("HEAD"))
    private void p6game$observe(List<?> batch, List<?> outcomes, CallbackInfo callback) {
        long now = System.nanoTime();
        // Weight the oldest admission in each batch by the batch size for a conservative bound.
        if (batch.getFirst() instanceof Metrics.Timestamp t) {
            Metrics.batches.add("B " + Metrics.step + " " + batch.size() + " " + (now - t.p6game$admittedAt()));
        }
    }
}
