package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.Resource;
import cn.qwaecd.worldscribe.api.Value;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Local comparison only. Never enqueue a Minecraft component or stringify player-controlled contents. */
record ItemKey(String name, DataComponentPatch components) {
    static ItemKey of(ItemStack stack) {
        return new ItemKey(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getComponentsPatch());
    }

    /** A token preserves equality within this action without exposing books, custom names or nested inventories.
     * Do not accidentally match two unknown variants from different actions. */
    static class Variants {
        private final Map<ItemKey, String> opaque = new HashMap<>();

        Resource resource(ItemStack stack) {
            return resource(ItemKey.of(stack));
        }

        Resource resource(ItemKey item) {
            return new Resource("item", item.name, variant(item));
        }

        Value value(ItemStack stack) {
            if (stack.isEmpty()) return Value.ABSENT;
            ItemKey item = ItemKey.of(stack);
            String variant = variant(item);
            return Value.of(item.name + (variant == null ? "" : " [" + variant + "]") + " × " + stack.getCount());
        }

        private String variant(ItemKey item) {
            if (item.components.isEmpty()) return null;
            var damage = item.components.get(DataComponents.DAMAGE);
            if (damage != null && damage.isPresent() && item.components.entrySet().size() == 1) {
                return "damage=" + damage.get();
            }
            return opaque.computeIfAbsent(item, ignored -> "variant=" + UUID.randomUUID());
        }
    }
}
