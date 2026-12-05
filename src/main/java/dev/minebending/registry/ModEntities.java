package dev.minebending.registry;

import dev.minebending.Minebending;
import dev.minebending.earth.BentBlockEntity;
import dev.minebending.fire.FireballEntity;
import dev.minebending.fire.LightningArcEntity;
import dev.minebending.water.WaterOrbEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
    public static final EntityType<BentBlockEntity> BENT_BLOCK = register("bent_block",
            EntityType.Builder.<BentBlockEntity>of(BentBlockEntity::new, MobCategory.MISC)
                    .sized(0.98f, 0.98f)
                    .noLootTable()
                    .noSummon()
                    .clientTrackingRange(10)
                    .updateInterval(1));          // every tick: held blocks follow the hand smoothly

    public static final EntityType<FireballEntity> FIREBALL = register("fireball",
            EntityType.Builder.<FireballEntity>of(FireballEntity::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f)
                    .noLootTable()
                    .noSummon()
                    .fireImmune()
                    .clientTrackingRange(8)
                    .updateInterval(2));

    public static final EntityType<WaterOrbEntity> WATER_ORB = register("water_orb",
            EntityType.Builder.<WaterOrbEntity>of(WaterOrbEntity::new, MobCategory.MISC)
                    .sized(0.5f, 0.5f)
                    .noLootTable()
                    .noSummon()
                    .clientTrackingRange(8)
                    .updateInterval(1));          // every tick: held orbs follow the hand smoothly

    public static final EntityType<LightningArcEntity> LIGHTNING_ARC = register("lightning_arc",
            EntityType.Builder.<LightningArcEntity>of(LightningArcEntity::new, MobCategory.MISC)
                    .sized(0.2f, 0.2f)
                    .noLootTable()
                    .noSummon()
                    .fireImmune()
                    .clientTrackingRange(16)
                    .updateInterval(20));         // never moves

    private ModEntities() {}

    public static void init() {}

    private static <T extends net.minecraft.world.entity.Entity> EntityType<T> register(String name, EntityType.Builder<T> builder) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Minebending.id(name));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
    }
}
