package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.WorldScribe;
import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import cn.qwaecd.worldscribe.capture.Action;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

@EventBusSubscriber(modid = WorldScribe.MODID)
public final class ItemCapture {
    private ItemCapture() {}

    private static boolean eligible(Entity actor, Entity target) {
        return actor instanceof ServerPlayer player && target.level() instanceof ServerLevel level
                && Action.eligible(level, player) && !player.isSpectator() && target.isAddedToLevel() && !target.isRemoved();
    }

    static Ref entityRef(Entity entity, Position cell) {
        String model = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
        return new Ref("entity", entity.getStringUUID(), model, cell);
    }

    public static void drop(Player actor, ItemEntity dropped) {
        Action.guard(() -> {
            if (!eligible(actor, dropped) || dropped.getItem().isEmpty()) return;
            transfer(Action.DROP, (ServerPlayer) actor, dropped, dropped.getItem(), -dropped.getItem().getCount());
        });
    }

    // Run before other post listeners may mutate the live remaining stack.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void pickup(ItemEntityPickupEvent.Post event) {
        Action.guard(() -> {
            if (!eligible(event.getPlayer(), event.getItemEntity())) return;
            ItemStack before = event.getOriginalStack();
            ItemStack rest = event.getCurrentStack();
            int count = ItemLedger.pickedUp(before.getCount(), rest.getCount(),
                    ItemStack.isSameItemSameComponents(before, rest));
            if (count > 0) transfer(Action.PICKUP, (ServerPlayer) event.getPlayer(), event.getItemEntity(), before, count);
        });
    }

    private static void transfer(Action action, ServerPlayer player, ItemEntity item, ItemStack stack, int count) {
        var location = WorldScribeApi.capture(player.serverLevel(), item.blockPosition());
        var endpoint = new ItemEndpoint(entityRef(item, location.primary()), location.worldSample());
        var resource = new ItemKey.Variants().resource(stack);
        action.record(player.serverLevel(), player, endpoint.transfer(resource, count));
    }

    public static boolean equip(ArmorStand stand, Player actor, EquipmentSlot slot, BooleanSupplier swap) {
        var view = new View();
        Action.guard(() -> {
            if (eligible(actor, stand)) view.item = stand.getItemBySlot(slot).copy();
        });
        boolean ok = swap.getAsBoolean();
        if (ok && view.item != null) Action.guard(() -> view.finish(Action.ARMOR_STAND, (ServerPlayer) actor,
                stand, slot.getName(), stand.getItemBySlot(slot), 0));
        return ok;
    }

    public static InteractionResult interact(ItemFrame frame, Player actor, Supplier<InteractionResult> use) {
        View view = View.frame(actor, frame);
        InteractionResult result = use.get();
        if (result.consumesAction()) view.finishFrame(actor, frame);
        return result;
    }

    public static boolean remove(ItemFrame frame, Entity actor, BooleanSupplier remove) {
        View view = View.frame(actor, frame);
        boolean ok = remove.getAsBoolean();
        // Only the contents of a surviving frame. Attacks and breaking the frame are not inventory changes.
        if (ok && view.item != null && !view.item.isEmpty()) {
            Action.guard(() -> {
                if (frame.getItem().isEmpty()) view.finishFrame(actor, frame);
            });
        }
        return ok;
    }

    private static final class View {
        private ItemStack item;
        private int rotation;

        static View frame(Entity actor, ItemFrame frame) {
            var view = new View();
            Action.guard(() -> {
                if (eligible(actor, frame)) {
                    view.rotation = frame.getRotation();
                    view.item = frame.getItem().copy();
                }
            });
            return view;
        }

        void finishFrame(Entity actor, ItemFrame frame) {
            if (item != null) Action.guard(() -> finish(Action.ITEM_FRAME, (ServerPlayer) actor,
                    frame, "display", frame.getItem(), frame.getRotation()));
        }

        void finish(Action action, ServerPlayer player, Entity entity, String slot, ItemStack after, int angle) {
            if (!eligible(player, entity)) return;
            boolean same = ItemStack.matches(item, after);
            if (same && rotation == angle) return;
            var location = WorldScribeApi.capture(player.serverLevel(), entity.blockPosition());
            var endpoint = new ItemEndpoint(entityRef(entity, location.primary()), location.worldSample());
            var variants = new ItemKey.Variants();
            var beforeValue = same ? Value.of(rotation) : variants.value(item);
            var afterValue = same ? Value.of(angle) : variants.value(after);
            action.record(player.serverLevel(), player, endpoint.equipment(same ? "rotation" : slot, beforeValue, afterValue));
        }
    }
}
