package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.capture.EntityAudit;
import cn.qwaecd.worldscribe.capture.WorldChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Explosion.class)
abstract class ExplosionMixin {
    @Shadow @Final private Level level;

    @WrapMethod(method = "finalizeExplosion")
    private void worldscribe$blast(boolean particles, Operation<Void> original) {
        if (level.isClientSide()) {
            original.call(particles);
            return;
        }
        var blast = (Explosion) (Object) this;
        try (var scope = Action.read(() -> {
            var source = blast.getIndirectSourceEntity();
            var actor = EntityAudit.actor(source != null ? source : blast.getDirectSourceEntity());
            return WorldChanges.begin(level, Action.EXPLOSION, actor, BlockPos.containing(blast.center()));
        })) {
            original.call(particles);
            if (scope != null) scope.finish(true);
        }
    }
}
