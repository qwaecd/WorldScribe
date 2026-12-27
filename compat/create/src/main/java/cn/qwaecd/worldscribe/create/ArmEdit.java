package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Ref;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** The packet stores a proposed list. Create resolves and validates it later when the area is loaded. */
public record ArmEdit(UUID actor, WeakReference<ListTag> request, Map<String, String> previous) {
    public interface Sink {
        void wsCreate$placed(ServerPlayer player, ListTag request);
    }

    public static Map<String, String> layout(ArmBlockEntity arm, List<ArmInteractionPoint> inputs,
                                             List<ArmInteractionPoint> outputs) {
        return Map.of("arm_inputs", offsets(arm.getBlockPos(), inputs),
                "arm_outputs", offsets(arm.getBlockPos(), outputs));
    }

    private static String offsets(BlockPos origin, List<ArmInteractionPoint> points) {
        if (points.size() > 128) throw new IllegalStateException("Too many arm points");
        return points.stream().map(p -> p.getPos().subtract(origin).toShortString())
                .collect(Collectors.joining(" / ", "[", "]"));
    }

    public void finish(ArmBlockEntity arm, ListTag applied, List<ArmInteractionPoint> inputs,
                       List<ArmInteractionPoint> outputs) {
        if (applied == null || applied != request.get() || arm.isRemoved()
                || !(arm.getLevel() instanceof ServerLevel level) || !CreateEvents.active(level)) return;
        var next = layout(arm, inputs, outputs);
        if (previous.equals(next)) return;
        var location = CreateEvents.capture(level, arm.getBlockPos());
        var ref = Ref.block(location.primary(), CreateEvents.model(arm.getBlockState()));
        CreateEvents.submit(level, CreateEvents.Action.CONFIGURE, Ref.player(actor.toString()),
                Changes.settings(ref, location.worldSample(), previous, next));
    }
}
