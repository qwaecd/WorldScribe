package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import cn.qwaecd.worldscribe.bridge.Gameplay;
import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.mixin.items.CompoundContainerAccess;
import cn.qwaecd.worldscribe.mixin.items.EnderChestAccess;
import cn.qwaecd.worldscribe.mixin.items.HorseMenuAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** One verified server click. Never attribute a change between opening and closing a menu to its viewer. */
public final class MenuCapture {
    private record Address(Container storage, int slot) {}
    private record Owner(Object holder, String part) {}
    private record Snapshot(Owner owner, ItemStack before) {}

    private final Map<Address, Snapshot> slots = new LinkedHashMap<>();
    private boolean complete;

    private MenuCapture() {}

    public static void click(AbstractContainerMenu menu, Player actor, int slot, ClickType type, Runnable original) {
        if (!(actor instanceof ServerPlayer player) || actor.isSpectator()
                || !Action.eligible(player.serverLevel(), player)) {
            original.run();
            return;
        }
        if (menu == player.inventoryMenu || menu.getClass() == CraftingMenu.class || menu.getClass() == MerchantMenu.class) {
            ResultCapture.click(player, menu, slot, type == ClickType.QUICK_MOVE, original);
            return;
        }
        var capture = new MenuCapture();
        Action.guard(() -> capture.start(menu, player));
        original.run();
        if (capture.complete && !capture.slots.isEmpty() && menu == player.containerMenu) {
            Action.guard(() -> capture.finish(player, menu.containerId));
        }
    }

    private void start(AbstractContainerMenu menu, ServerPlayer player) {
        // Bound modded menus. A changed slot can contribute both a removal and an addition.
        if (menu.slots.size() > Draft.MAX_FACTS * 2) return;
        for (Slot slot : menu.slots) {
            Container storage = slot.container;
            if (storage instanceof Inventory) continue;
            int index = slot.getContainerSlot();
            if (storage instanceof CompoundContainer chest) {
                var access = (CompoundContainerAccess) chest;
                Container first = access.worldscribe$first();
                if (index < first.getContainerSize()) storage = first;
                else {
                    index -= first.getContainerSize();
                    storage = access.worldscribe$second();
                }
            }
            // Reading unopened loot inventories can generate items. Only observe materialized inventories.
            if (storage instanceof RandomizableContainer block && block.getLootTable() != null
                    || storage instanceof ContainerEntity vehicle && vehicle.getLootTable() != null) continue;
            Owner owner = owner(menu, storage, player);
            if (owner == null || index < 0 || index >= storage.getContainerSize()) continue;
            slots.computeIfAbsent(new Address(storage, index),
                    address -> new Snapshot(owner, address.storage.getItem(address.slot).copy()));
        }
        complete = true;
    }

    private static Owner owner(AbstractContainerMenu menu, Container storage, ServerPlayer player) {
        if (storage instanceof BlockEntity || storage instanceof Entity) return new Owner(storage, null);
        if (storage instanceof PlayerEnderChestContainer chest && chest == player.getEnderChestInventory()) {
            var block = ((EnderChestAccess) chest).worldscribe$activeChest();
            return block == null ? null : new Owner(block, "personal");
        }
        if (menu instanceof HorseMenuAccess horse) {
            if (storage == horse.worldscribe$inventory()) return new Owner(horse.worldscribe$horse(), "inventory");
            if (storage == horse.worldscribe$armor()) return new Owner(horse.worldscribe$horse(), "armor");
        }
        // No real world target on crafting/result slots or anonymous virtual menus.
        return null;
    }

    private static ItemEndpoint endpoint(ServerLevel level, Owner owner) {
        if (owner.holder instanceof BlockEntity be) {
            if (be.getLevel() != level || be.isRemoved() || !level.isLoaded(be.getBlockPos())
                    || level.getBlockEntity(be.getBlockPos()) != be) throw new IllegalStateException("Stale inventory");
            var location = WorldScribeApi.capture(level, be.getBlockPos());
            var model = BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).toString();
            return new ItemEndpoint(Ref.block(location.primary(), model), location.worldSample());
        }
        Entity entity = (Entity) owner.holder;
        if (entity.level() != level || entity.isRemoved() || !entity.isAddedToLevel()) {
            throw new IllegalStateException("Stale entity inventory");
        }
        var location = WorldScribeApi.capture(level, entity.blockPosition());
        return new ItemEndpoint(ItemCapture.entityRef(entity, location.primary()), location.worldSample());
    }

    private void finish(ServerPlayer player, int menuId) {
        var ledger = new ItemLedger<Owner, ItemKey>();
        slots.forEach((address, snapshot) -> {
            var before = snapshot.before;
            var after = address.storage.getItem(address.slot);
            if (ItemStack.matches(before, after)) return;
            if (!before.isEmpty()) ledger.contribute(snapshot.owner, ItemKey.of(before), -before.getCount());
            if (!after.isEmpty()) ledger.contribute(snapshot.owner, ItemKey.of(after), after.getCount());
        });
        if (ledger.changes().isEmpty()) return;
        var endpoints = new LinkedHashMap<Owner, ItemEndpoint>();
        var facts = new ArrayList<Fact>();
        var variants = new ItemKey.Variants();
        ledger.changes().forEach((entry, change) -> {
            var endpoint = endpoints.computeIfAbsent(entry.container(), owner -> endpoint(player.serverLevel(), owner));
            facts.add(endpoint.stock(entry.container().part, variants.resource(entry.item()), change));
        });
        if (Action.eligible(player.serverLevel(), player)) {
            Gameplay.containerClick(player, menuId, facts);
        }
    }
}
