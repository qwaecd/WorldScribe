package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;

public final class EntityAudit {
    private EntityAudit() {}

    static boolean matches(Item item, Entity entity) {
        return item instanceof MinecartItem && entity instanceof AbstractMinecart
                || item instanceof BoatItem && entity instanceof Boat
                || item instanceof HangingEntityItem && entity instanceof HangingEntity
                || item instanceof ArmorStandItem && entity instanceof ArmorStand
                || item instanceof EndCrystalItem && entity instanceof EndCrystal
                || (item instanceof SpawnEggItem || item instanceof MobBucketItem) && entity instanceof LivingEntity;
    }

    public static Ref actor(Entity source) {
        if (source == null || source instanceof FakePlayer) return null;
        if (source instanceof ServerPlayer) return Ref.player(source.getUUID().toString());
        return new Ref("entity", source.getUUID().toString(), EntityType.getKey(source.getType()).toString(), null);
    }

    private static Fact event(ServerLevel level, Entity entity, String facet, String cause) {
        var loc = WorldScribeApi.capture(level, entity.blockPosition());
        var target = new Ref("entity", entity.getUUID().toString(), EntityType.getKey(entity.getType()).toString(),
                loc.primary());
        return Fact.occurrence(new Target(target, facet, null, cause), Basis.CONFIRMED)
                .withWorldSample(loc.worldSample());
    }

    static Fact placed(ServerLevel level, Entity entity) {
        return event(level, entity, "worldscribe:entity_place", null);
    }

    static void prime(ServerLevel level, PrimedTnt tnt) {
        Action.TNT_PRIME.submit(level, actor(tnt.getOwner()),
                List.of(event(level, tnt, "worldscribe:tnt_prime", null)), null);
    }

    public static void died(LivingEntity entity, DamageSource damage) {
        if (entity instanceof FakePlayer || !(entity.level() instanceof ServerLevel level)) return;
        Action.guard(() -> Action.ENTITY_DEATH.submit(level, actor(damage.getEntity()),
                List.of(event(level, entity, "worldscribe:entity_death", damage.getMsgId())), null));
    }
}
