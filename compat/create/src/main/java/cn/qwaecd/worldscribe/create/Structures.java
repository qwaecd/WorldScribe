package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Fact;
import cn.qwaecd.worldscribe.api.Ref;
import cn.qwaecd.worldscribe.create.CreateEvents.Action;
import com.simibubi.create.api.registry.CreateBuiltInRegistries;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

import static cn.qwaecd.worldscribe.create.CreateEvents.*;

public final class Structures {
    private Structures() {}

    public static void glue(Player player, Entity entity, boolean added) {
        if (!(entity instanceof SuperGlueEntity) || !(entity.level() instanceof ServerLevel level)
                || !online(player, level) || added == entity.isRemoved()) return;
        if (added && level.getEntity(entity.getUUID()) != entity) return;
        var bounds = entity.getBoundingBox();
        var first = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var last = BlockPos.containing(Math.nextDown(bounds.maxX), Math.nextDown(bounds.maxY), Math.nextDown(bounds.maxZ));
        var facts = new ArrayList<Fact>(2);
        for (var corner : first.equals(last) ? List.of(first) : List.of(first, last)) {
            var location = capture(level, corner);
            facts.add(Changes.presence(location, "glue", entity.getStringUUID(), "create:super_glue", "glue", added));
        }
        submit(level, added ? Action.GLUE : Action.UNGLUE, player, facts);
    }

    /** Carriages belong to the single train operation. Regular contraptions do not establish a human actor. */
    public static void contraption(ServerLevel level, Contraption contraption, BlockPos anchor, boolean added) {
        var entity = contraption.entity;
        if (!active(level) || entity == null || contraption instanceof CarriageContraption || anchor == null) return;
        if (added && (entity.isRemoved() || level.getEntity(entity.getUUID()) != entity)) return;
        var type = CreateBuiltInRegistries.CONTRAPTION_TYPE.getKey(contraption.getType());
        if (type == null || !type.getNamespace().equals("create")) return;
        var location = capture(level, anchor);
        var fact = Changes.presence(location, "contraption", entity.getStringUUID(), type.toString(),
                type + " blocks=" + contraption.getBlocks().size(), added);
        submit(level, added ? Action.ASSEMBLE : Action.DISASSEMBLE, (Ref) null, List.of(fact));
    }
}
