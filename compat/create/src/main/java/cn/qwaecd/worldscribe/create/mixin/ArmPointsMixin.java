package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.ArmEdit;
import cn.qwaecd.worldscribe.create.CreateEvents;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.ref.WeakReference;
import java.util.List;

@Mixin(value = ArmBlockEntity.class, remap = false)
abstract class ArmPointsMixin implements ArmEdit.Sink {
    @Shadow List<ArmInteractionPoint> inputs;
    @Shadow List<ArmInteractionPoint> outputs;
    @Shadow ListTag interactionPointTag;
    @Shadow boolean updateInteractionPoints;
    @Unique private ArmEdit wsCreate$pending;

    @Override
    public void wsCreate$placed(ServerPlayer player, ListTag request) {
        wsCreate$pending = null;
        if (!updateInteractionPoints || request != interactionPointTag) return;
        var arm = (ArmBlockEntity) (Object) this;
        wsCreate$pending = new ArmEdit(player.getUUID(), new WeakReference<>(request), ArmEdit.layout(arm, inputs, outputs));
    }

    @Inject(method = "initInteractionPoints", at = @At("TAIL"))
    private void wsCreate$resolved(CallbackInfo ci) {
        var edit = wsCreate$pending;
        if (edit == null || updateInteractionPoints) return;
        wsCreate$pending = null;
        CreateEvents.finish(() -> edit.finish((ArmBlockEntity) (Object) this, interactionPointTag, inputs, outputs));
    }
}
