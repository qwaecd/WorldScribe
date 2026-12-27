package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Draft;
import cn.qwaecd.worldscribe.api.Fact;
import cn.qwaecd.worldscribe.api.Ref;
import cn.qwaecd.worldscribe.create.CreateEvents.Action;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.equipment.wrench.WrenchItem;
import com.simibubi.create.content.kinetics.deployer.DeployerBlock;
import com.simibubi.create.content.kinetics.deployer.DeployerBlockEntity;
import com.simibubi.create.content.logistics.item.filter.attribute.ItemAttribute;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlock;
import com.simibubi.create.content.logistics.tunnel.BrassTunnelBlockEntity;
import com.simibubi.create.content.redstone.link.LinkBehaviour;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.SidedFilteringBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.qwaecd.worldscribe.create.CreateEvents.*;

/** Compare values on the registered behaviours, never the requested packet fields. */
public final class PlayerEdits {
    private PlayerEdits() {}

    // The outer call includes LinkHandler and NeoForge's post-use rollback of wrench snapshots.
    public static Runnable rightClick(Player player, Level world, BlockPos pos, ItemStack held) {
        if (!(world instanceof ServerLevel level) || !online(player, level) || !level.isLoaded(pos)) return null;
        boolean wrench = held.getItem() instanceof WrenchItem;
        BlockState before = level.getBlockState(pos);
        boolean link = before.getBlock() instanceof RedstoneLinkBlock;
        boolean deployer = before.getBlock() instanceof DeployerBlock;
        if (!wrench && !link && !deployer) return null;
        var location = capture(level, pos);
        boolean removing = wrench && player.isShiftKeyDown();
        var old = directSettings(level, pos, before);
        return () -> {
            if (!level.isLoaded(pos)) return;
            BlockState after = level.getBlockState(pos);
            String id = model(before);
            if (after.is(before.getBlock()) && (link || (deployer && before.equals(after)))) {
                submit(level, Action.CONFIGURE, player, Changes.settings(Ref.block(location.primary(), id),
                        location.worldSample(), old, directSettings(level, pos, after)));
                return;
            }
            if (!wrench || before.equals(after) || before.isAir()) return;
            boolean removed = removing && (after.isAir() || after.equals(before.getFluidState().createLegacyBlock()));
            submit(level, removed ? Action.BREAK : Action.WRENCH, player,
                    List.of(Changes.block(location, id, BlockStateParser.serialize(before), BlockStateParser.serialize(after))));
        };
    }

    private static Map<String, String> directSettings(ServerLevel level, BlockPos pos, BlockState state) {
        Map<String, String> fields = new LinkedHashMap<>();
        if (state.getBlock() instanceof RedstoneLinkBlock) {
            fields.put("link_mode", state.getValue(RedstoneLinkBlock.RECEIVER) ? "receiver" : "transmitter");
            if (level.getBlockEntity(pos) instanceof SmartBlockEntity be) readFrequencies(be, fields);
        } else if (state.getBlock() instanceof DeployerBlock
                && level.getBlockEntity(pos) instanceof DeployerBlockEntity deployer) {
            var safe = new CompoundTag();
            deployer.writeSafe(safe, level.registryAccess());
            fields.put("deployer_mode", safe.getString("Mode"));
            if (deployer.getPlayer() != null) {
                var stack = deployer.getPlayer().getMainHandItem();
                fields.put("deployer_hand", item(stack) + " x" + stack.getCount());
            }
        }
        return fields;
    }

    private static void readFrequencies(SmartBlockEntity be, Map<String, String> fields) {
        var link = be.getBehaviour(LinkBehaviour.TYPE);
        if (link == null) return;
        var key = link.getNetworkKey();
        fields.put("frequency", item(key.getFirst().getStack()) + " / " + item(key.getSecond().getStack()));
    }

    private static String item(ItemStack stack) {
        if (stack.isEmpty()) return "empty";
        var dye = stack.get(DataComponents.DYED_COLOR);
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()
                + (dye == null ? "" : "#" + Integer.toHexString(dye.rgb()));
    }

    // Keep a bounded semantic summary. Do not dump item NBT or nested inventories to the audit log.
    private static String filterItem(SmartBlockEntity be, ItemStack stack) {
        StringBuilder value = new StringBuilder(item(stack));
        var items = stack.get(AllDataComponents.FILTER_ITEMS);
        if (items != null) {
            value.append(stack.getOrDefault(AllDataComponents.FILTER_ITEMS_BLACKLIST, false) ? " deny" : " allow");
            if (stack.getOrDefault(AllDataComponents.FILTER_ITEMS_RESPECT_NBT, false)) value.append(" match_components");
            items.stream().filter(s -> !s.isEmpty()).limit(32).forEach(s -> value.append(' ').append(item(s)));
        }
        var attributes = stack.get(AllDataComponents.ATTRIBUTE_FILTER_MATCHED_ATTRIBUTES);
        if (attributes != null) {
            value.append(' ').append(stack.get(AllDataComponents.ATTRIBUTE_FILTER_WHITELIST_MODE));
            attributes.stream().limit(32).forEach(entry -> value.append(entry.inverted() ? " !" : " ")
                    .append(ItemAttribute.saveStatic(entry.attribute(), be.getLevel().registryAccess())));
        }
        var address = stack.get(AllDataComponents.PACKAGE_ADDRESS);
        if (address != null) value.append(" address=").append(address);
        return value.toString();
    }

    private static Map<String, String> settings(SmartBlockEntity be) {
        Map<String, String> fields = new LinkedHashMap<>();
        readFrequencies(be, fields);
        for (var behaviour : be.getAllBehaviours()) {
            if (behaviour instanceof ScrollOptionBehaviour<?> option) {
                fields.put("mode", option.get().name());
            } else if (behaviour instanceof FilteringBehaviour filter) {
                if (filter instanceof SidedFilteringBehaviour sided) {
                    for (var side : Direction.values()) {
                        if (sided.get(side) != null)
                            fields.put("filter_" + side.getName(), filterItem(be, sided.getFilter(side)));
                    }
                } else {
                    fields.put("filter", filterItem(be, filter.getFilter()));
                    fields.put("amount", (filter.upTo ? "up_to " : "exact ") + filter.count);
                }
            }
        }
        return fields;
    }

    public static Runnable paste(Player player, Level world, BlockPos pos) {
        if (!(world instanceof ServerLevel level) || !online(player, level) || !level.isLoaded(pos)
                || !(level.getBlockEntity(pos) instanceof SmartBlockEntity be)) return null;
        return configure(player, be);
    }

    public static Runnable configure(Player player, SmartBlockEntity be) {
        if (!(be.getLevel() instanceof ServerLevel level) || !online(player, level)
                || !model(be.getBlockState()).startsWith("create:")) return null;
        var group = new LinkedHashMap<SmartBlockEntity, Map<String, String>>();
        group.put(be, settings(be));
        if (be instanceof BrassTunnelBlockEntity tunnel) collectTunnels(level, tunnel, group);
        return () -> {
            var facts = new ArrayList<Fact>();
            group.forEach((block, before) -> {
                if (before.isEmpty()) return;
                var pos = block.getBlockPos();
                if (block.isRemoved() || !level.isLoaded(pos) || level.getBlockEntity(pos) != block)
                    throw new IllegalStateException("Configuration target replaced");
                var after = settings(block);
                if (before.equals(after)) return;
                var location = capture(level, pos);
                var ref = Ref.block(location.primary(), model(block.getBlockState()));
                facts.addAll(Changes.settings(ref, location.worldSample(), before, after));
            });
            submit(level, Action.CONFIGURE, player, facts);
        };
    }

    // Brass tunnels propagate a mode change synchronously in both directions.
    private static void collectTunnels(ServerLevel level, BrassTunnelBlockEntity first,
            Map<SmartBlockEntity, Map<String, String>> group) {
        var axis = first.getBlockState().getValue(BrassTunnelBlock.HORIZONTAL_AXIS);
        var belt = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        for (boolean left : new boolean[]{true, false}) {
            var side = left ? belt.getCounterClockWise() : belt.getClockWise();
            var tunnel = first;
            while (tunnel.isConnected(left)) {
                var pos = tunnel.getBlockPos().relative(side);
                if (!level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof BrassTunnelBlockEntity next)
                        || next.getBlockState().getValue(BrassTunnelBlock.HORIZONTAL_AXIS) != axis) break;
                if (group.size() >= Draft.MAX_FACTS) throw new IllegalStateException("Tunnel group too large");
                group.put(next, settings(next));
                tunnel = next;
            }
        }
    }
}
