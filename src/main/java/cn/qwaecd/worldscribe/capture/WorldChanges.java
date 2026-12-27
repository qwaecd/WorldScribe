package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.*;

/**
 * Scoped to the synchronous operation that owns the changes. Individual setBlock calls
 * only supply candidate locations. Read the final state after vanilla has returned.
 */
public final class WorldChanges implements AutoCloseable {
    private static final ThreadLocal<WorldChanges> ACTIVE = new ThreadLocal<>();
    private static final int MAX_CELLS = 4096;
    private record Old(BlockLocation location, BlockState state) {}

    private final WorldChanges parent;
    private final ServerLevel level;
    private final Action action;
    private final Ref actor;
    private final BlockPos origin;
    private final Item item;
    private final Map<BlockPos, Old> cells = new LinkedHashMap<>();
    private final List<Fact> other = new ArrayList<>();
    private boolean invalid;
    private DispenserBlockEntity dispenser;
    private Map<String, Integer> stock;

    private WorldChanges(ServerLevel level, Action action, Ref actor, BlockPos origin, Item item) {
        this.level = level;
        this.action = action;
        this.actor = actor;
        this.origin = origin;
        this.item = item;
        parent = ACTIVE.get();
        ACTIVE.set(this);
    }

    public static WorldChanges begin(Level world, Action action, Ref actor, BlockPos origin) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread()) return null;
        return new WorldChanges(level, action, actor, origin.immutable(), null);
    }

    public static WorldChanges machine(Level world, Action action, BlockPos pos) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread() || !level.isLoaded(pos)) return null;
        return Action.read(() -> {
            var actor = Ref.block(WorldScribeApi.position(level, pos),
                    BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString());
            return begin(world, action, actor, pos);
        });
    }

    public void dispenser() {
        Action.guard(() -> {
            if (level.getBlockEntity(origin) instanceof DispenserBlockEntity be && be.getLootTable() == null) {
                dispenser = be;
                stock = counts(be);
            }
        });
    }

    private static Map<String, Integer> counts(DispenserBlockEntity be) {
        var counts = new TreeMap<String, Integer>();
        for (int slot = 0; slot < be.getContainerSize(); slot++) {
            ItemStack stack = be.getItem(slot);
            if (!stack.isEmpty()) counts.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),
                    stack.getCount(), Integer::sum);
        }
        return counts;
    }

    public static WorldChanges use(ServerPlayer player, Level world, ItemStack stack, BlockHitResult hit) {
        return Action.read(() -> interaction(player, world, stack, hit));
    }

    private static WorldChanges interaction(ServerPlayer player, Level world, ItemStack stack, BlockHitResult hit) {
        if (!(world instanceof ServerLevel level) || !Action.eligible(level, player) || player.isSpectator()) return null;
        Item item = stack.getItem();
        if (!BuiltInRegistries.ITEM.getKey(item).getNamespace().equals("minecraft")) return null;
        if (hit == null && !(item instanceof BucketItem || item instanceof BoatItem
                || item instanceof SpawnEggItem)) return null;
        BlockPos pos = hit == null ? null : hit.getBlockPos().immutable();
        Action type = Action.INTERACT;
        BlockState target = pos != null && level.isLoaded(pos) ? level.getBlockState(pos) : null;
        if (target != null && (target.getBlock() instanceof LeverBlock || target.getBlock() instanceof ButtonBlock
                || target.getBlock() instanceof DoorBlock || target.getBlock() instanceof TrapDoorBlock
                || target.getBlock() instanceof FenceGateBlock || target.getBlock() instanceof DiodeBlock)) {
            // The block handles these interactions before the held item is used.
            if (!player.isSecondaryUseActive() || stack.isEmpty()) {
                return new WorldChanges(level, type, Ref.player(player.getUUID().toString()), pos, item);
            }
        }
        if (item == Items.BUCKET) type = Action.BUCKET_FILL;
        else if (item instanceof BucketItem || item == Items.POWDER_SNOW_BUCKET) type = Action.BUCKET_EMPTY;
        else if (item == Items.FLINT_AND_STEEL || item == Items.FIRE_CHARGE) type = Action.IGNITE;
        else if (item == Items.BONE_MEAL) type = Action.FERTILIZE;
        else if (item instanceof AxeItem || item instanceof HoeItem || item instanceof ShovelItem
                || item instanceof ShearsItem || item == Items.HONEYCOMB) type = Action.TOOL;
        else if (target != null && (target.is(Blocks.SWEET_BERRY_BUSH)
                || target.getBlock() instanceof CaveVines)) type = Action.HARVEST;
        return new WorldChanges(level, type, Ref.player(player.getUUID().toString()), pos, item);
    }

    public static void changing(Level world, BlockPos pos, BlockState next) {
        var current = ACTIVE.get();
        if (current != null && current.level == world && !current.invalid && !world.restoringBlockSnapshots) {
            Action.guard(() -> current.capture(pos, next));
        }
    }

    private void capture(BlockPos pos, BlockState next) {
        if (cells.containsKey(pos) || !level.isLoaded(pos)) return;
        if (item instanceof BlockItem && level.captureBlockSnapshots) return; // handled by block placement
        if (item != null && origin != null && action != Action.FERTILIZE && !origin.equals(pos)
                && !(action == Action.IGNITE && origin.distManhattan(pos) == 1)) return;
        BlockState old = level.getBlockState(pos);
        if (old == next) return;
        if (item != null && old.is(Blocks.BARREL) && next.is(Blocks.BARREL)) return;
        if (item != null && !BuiltInRegistries.BLOCK.getKey(old.getBlock()).getNamespace().equals("minecraft")) return;
        if (old.is(Blocks.TNT) && action == Action.IGNITE) return; // successful entity insertion is authoritative
        if (action == Action.FIRE_SPREAD && (old.getBlock() == next.getBlock()
                || !(next.is(Blocks.FIRE) || next.isAir() && !old.is(Blocks.FIRE)))) return;
        if (action == Action.SPONGE && old.getFluidState().isEmpty()) return;
        if ((action == Action.BUCKET_EMPTY || action == Action.BUCKET_FILL)
                && old.getFluidState() == next.getFluidState() && !isBucketTarget(old) && !isBucketTarget(next)) return;
        if (cells.size() >= MAX_CELLS) {
            invalid = true;
            throw new IllegalStateException("Too many changed blocks for one gameplay call");
        }
        invalid = true;
        cells.put(pos.immutable(), new Old(WorldScribeApi.capture(level, pos), old));
        invalid = false;
    }

    private static boolean isBucketTarget(BlockState state) {
        return state.is(Blocks.POWDER_SNOW) || state.getBlock() instanceof AbstractCauldronBlock;
    }

    public static void added(ServerLevel level, Entity entity) {
        var scope = ACTIVE.get();
        if (entity instanceof PrimedTnt tnt) {
            Action.guard(() -> EntityAudit.prime(level, tnt));
        } else if (scope != null && scope.level == level && scope.item != null
                && EntityAudit.matches(scope.item, entity)) {
            Action.guard(() -> scope.other.add(EntityAudit.placed(level, entity)));
        }
    }

    public void finish(boolean success) {
        if (success && !invalid) Action.guard(this::commit);
    }

    private void commit() {
        if (item != null && !other.isEmpty()) Action.ENTITY_PLACE.submit(level, actor, other, null);
        var facts = new ArrayList<Fact>();
        if (stock != null && level.isLoaded(origin) && level.getBlockEntity(origin) == dispenser) {
            var delta = counts(dispenser);
            stock.forEach((key, count) -> delta.merge(key, -count, Integer::sum));
            var loc = WorldScribeApi.capture(level, origin);
            delta.forEach((key, count) -> {
                if (count != 0) facts.add(Fact.amount(Target.of(actor, "worldscribe:inventory"),
                        new Resource("item", key, null), "item", count, Measure.STOCK, Basis.BEFORE_AFTER)
                        .withWorldSample(loc.worldSample()));
            });
        }
        cells.forEach((pos, old) -> {
            if (!level.isLoaded(pos)) throw new IllegalStateException("Changed cell unloaded");
            BlockState after = level.getBlockState(pos);
            if (action == Action.PISTON && after.is(Blocks.MOVING_PISTON)
                    && level.getBlockEntity(pos) instanceof PistonMovingBlockEntity piston) {
                after = piston.getMovedState();
            }
            if (old.state == after) return;
            if (action == Action.PISTON && old.state.isAir() && after.is(Blocks.PISTON_HEAD)) return;
            BlockState subject = old.state.isAir() ? after : old.state;
            facts.add(Fact.block(old.location.primary(), BuiltInRegistries.BLOCK.getKey(subject.getBlock()).toString(),
                    BlockStateParser.serialize(old.state), BlockStateParser.serialize(after))
                    .withWorldSample(old.location.worldSample()));
        });
        if (facts.isEmpty()) return;
        String group = facts.size() > Draft.MAX_FACTS ? UUID.randomUUID().toString() : null;
        for (int start = 0; start < facts.size(); start += Draft.MAX_FACTS) {
            action.submit(level, actor, facts.subList(start, Math.min(start + Draft.MAX_FACTS, facts.size())), group);
        }
    }

    @Override public void close() {
        if (parent == null) ACTIVE.remove();
        else ACTIVE.set(parent);
    }
}
