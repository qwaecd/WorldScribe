package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.Fact;
import cn.qwaecd.worldscribe.api.Ref;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.mixin.items.CraftingMenuAccess;
import cn.qwaecd.worldscribe.mixin.items.MerchantMenuAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Match a server result slot's actual take to this click, not to an earlier recipe selection. */
public final class ResultCapture {
    private static final ThreadLocal<ResultCapture> ACTIVE = new ThreadLocal<>();

    private final ServerPlayer player;
    private final AbstractContainerMenu menu;
    private final boolean trade;
    private final boolean quickMove;
    private final ResultBatch<ItemKey> batch = new ResultBatch<>();
    private Slot output;
    private ItemStack preview;
    private Map<ItemKey, Long> ingredients;
    private boolean valid;

    private ResultCapture(ServerPlayer player, AbstractContainerMenu menu, boolean quickMove) {
        this.player = player;
        this.menu = menu;
        this.quickMove = quickMove;
        trade = menu instanceof MerchantMenu;
    }

    static void click(ServerPlayer player, AbstractContainerMenu menu, int slot, boolean quickMove, Runnable original) {
        if (slot != (menu instanceof MerchantMenu ? 2 : 0)) {
            original.run();
            return;
        }
        var capture = new ResultCapture(player, menu, quickMove);
        Action.guard(() -> capture.start(slot));
        if (!capture.valid) {
            original.run();
            return;
        }
        var previous = ACTIVE.get();
        ACTIVE.set(capture);
        try {
            original.run();
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
        if (capture.valid && player.containerMenu == menu && !capture.batch.changes().isEmpty()) {
            Action.guard(capture::commit);
        }
    }

    private void start(int index) {
        output = menu.getSlot(index);
        if (trade ? !(output instanceof MerchantResultSlot) : !(output instanceof ResultSlot)) return;
        preview = output.getItem().copy();
        if (preview.isEmpty()) return;
        ingredients = inputs();
        valid = true;
    }

    // Vanilla onTake can pass an empty stack after quickMoveStack. The result before removal is
    // authoritative, but only count it after confirming a simultaneous net cost to the input slots.
    public static void taken(Player actor, Slot slot, ItemStack transferredOrRemaining) {
        var capture = ACTIVE.get();
        if (capture == null || !capture.valid || capture.player != actor || capture.output != slot) return;
        capture.valid = false;
        Action.guard(() -> {
            var remaining = capture.inputs();
            int accepted = ResultBatch.accepted(capture.preview.getCount(),
                    transferredOrRemaining.getCount(), capture.quickMove);
            if (accepted == 0) return;
            capture.batch.take(capture.ingredients, remaining, ItemKey.of(capture.preview), accepted);
            capture.ingredients = remaining;
            capture.preview = slot.getItem().copy();
            capture.valid = true;
        });
    }

    private Map<ItemKey, Long> inputs() {
        int start = trade ? 0 : 1;
        int count = trade ? 2 : menu == player.inventoryMenu ? 4 : 9;
        Map<ItemKey, Long> contents = new LinkedHashMap<>();
        for (int index = start; index < start + count; index++) {
            ItemStack stack = menu.getSlot(index).getItem();
            if (!stack.isEmpty()) contents.merge(ItemKey.of(stack), (long) stack.getCount(), Math::addExact);
        }
        return contents;
    }

    private void commit() {
        var level = player.serverLevel();
        var owner = endpoint(level);
        if (owner == null) return;
        var variants = new ItemKey.Variants();
        var facts = new ArrayList<Fact>();
        batch.changes().forEach((entry, count) -> facts.add(owner.process(entry.container(),
                variants.resource(entry.item()), count)));
        (trade ? Action.TRADE : Action.CRAFT).record(level, player, facts);
    }

    private ItemEndpoint endpoint(ServerLevel level) {
        if (trade) {
            var trader = ((MerchantMenuAccess) menu).worldscribe$trader();
            if (!(trader instanceof Entity entity) || trader.getTradingPlayer() != player
                    || entity.level() != level || entity.isRemoved()) return null;
            var location = WorldScribeApi.capture(level, entity.blockPosition());
            return new ItemEndpoint(ItemCapture.entityRef(entity, location.primary()), location.worldSample());
        }
        if (menu == player.inventoryMenu) {
            var location = WorldScribeApi.capture(level, player.blockPosition());
            return new ItemEndpoint(new Ref("player", player.getStringUUID(), null, location.primary()), location.worldSample());
        }
        var pos = ((CraftingMenuAccess) menu).worldscribe$table().evaluate((world, table) -> {
            if (world != level) throw new IllegalStateException("Changed crafting level");
            return table;
        }).orElse(null);
        if (pos == null || !level.isLoaded(pos)) return null;
        var location = WorldScribeApi.capture(level, pos);
        var block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return new ItemEndpoint(Ref.block(location.primary(), block.toString()), location.worldSample());
    }
}
