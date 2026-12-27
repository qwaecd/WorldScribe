package cn.qwaecd.worldscribe.mixin.items;

import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.inventory.HorseInventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(HorseInventoryMenu.class)
public interface HorseMenuAccess {
    @Accessor("horse") AbstractHorse worldscribe$horse();
    @Accessor("horseContainer") Container worldscribe$inventory();
    @Accessor("armorContainer") Container worldscribe$armor();
}
