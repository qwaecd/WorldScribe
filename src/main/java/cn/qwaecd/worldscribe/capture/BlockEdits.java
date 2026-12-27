package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.util.*;

/** Snapshot only at a known editing boundary. No NBT tree is sent to the writer. */
public final class BlockEdits {
    private final BlockEntity entity;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final boolean sign;
    private final CompoundTag before;

    private BlockEdits(BlockEntity entity, ServerLevel level, ServerPlayer player, boolean sign) {
        this.entity = entity;
        this.level = level;
        this.player = player;
        this.sign = sign;
        before = read();
    }

    public static BlockEdits start(BlockEntity entity, ServerPlayer player, boolean sign) {
        if (entity == null || !(entity.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || player != null && !Action.eligible(level, player)) return null;
        return Action.read(() -> new BlockEdits(entity, level, player, sign));
    }

    public static BlockEdits at(ServerPlayer player, BlockPos pos, boolean editor) {
        return Action.read(() -> inspect(player, pos, editor));
    }

    private static BlockEdits inspect(ServerPlayer player, BlockPos pos, boolean editor) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread() || !level.isLoaded(pos) || player.isSpectator()) return null;
        var entity = level.getBlockEntity(pos);
        if (entity == null) return null;
        if (editor) return player.canUseGameMasterBlocks() ? start(entity, player, false) : null;
        if (entity instanceof SignBlockEntity) return start(entity, player, true);
        // Do not serialize ordinary inventory opens, including unopened loot tables.
        return switch (BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).toString()) {
            case "minecraft:lectern", "minecraft:jukebox", "minecraft:decorated_pot",
                 "minecraft:chiseled_bookshelf", "minecraft:beehive", "minecraft:bee_nest",
                 "minecraft:spawner", "minecraft:campfire", "minecraft:soul_campfire" -> start(entity, player, false);
            default -> null;
        };
    }

    private CompoundTag read() {
        if (!sign) return entity.saveWithoutMetadata(level.registryAccess());
        var target = (SignBlockEntity) entity;
        var result = new CompoundTag();
        result.putBoolean("waxed", target.isWaxed());
        for (boolean front : new boolean[]{true, false}) {
            String side = front ? "front." : "back.";
            var text = target.getText(front);
            result.putString(side + "color", text.getColor().getName());
            result.putBoolean(side + "glowing", text.hasGlowingText());
            for (int i = 0; i < 4; i++) result.putString(side + (i + 1), text.getMessage(i, true).getString(384));
        }
        return result;
    }

    public void finish() {
        Action.guard(() -> {
            BlockPos pos = entity.getBlockPos();
            if (entity.isRemoved() || !level.isLoaded(pos) || level.getBlockEntity(pos) != entity) return;
            CompoundTag after = read();
            if (before.equals(after)) return;
            var location = WorldScribeApi.capture(level, pos);
            var block = Ref.block(location.primary(),
                    BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).toString());
            var facts = diff(block, before, after, sign).stream()
                    .map(f -> f.withWorldSample(location.worldSample())).toList();
            var action = sign ? Action.SIGN : Action.BLOCK_DATA;
            if (player != null) action.record(level, player, facts);
            else action.submit(level, null, facts, null);
        });
    }

    static List<Fact> diff(Ref block, CompoundTag before, CompoundTag after, boolean sign) {
        var result = new ArrayList<Fact>();
        var fields = new TreeSet<>(before.getAllKeys());
        fields.addAll(after.getAllKeys());
        for (String field : fields) {
            Tag old = before.get(field), now = after.get(field);
            if (Objects.equals(old, now)) continue;
            String part = field.matches("[a-zA-Z0-9_.:-]{1,96}") ? field : "(custom)";
            var target = new Target(block, sign ? "worldscribe:sign" : "worldscribe:block_data", null, part);
            Value from = display(old, sign), to = display(now, sign);
            // Keep evidence of an opaque change without copying inventory contents, commands or custom data.
            if (from == null || to == null || from.equals(to)) result.add(Fact.occurrence(target, Basis.CONFIRMED));
            else result.add(Fact.state(target, from, to, Basis.BEFORE_AFTER));
            if (result.size() > Draft.MAX_FACTS) break;
        }
        return result;
    }

    private static Value display(Tag tag, boolean sign) {
        if (tag == null) return Value.ABSENT;
        if (tag instanceof NumericTag) return Value.of(tag.getAsString());
        if (!sign) return null;
        return Value.of(tag.getAsString().replace('\0', '\uFFFD'));
    }
}
