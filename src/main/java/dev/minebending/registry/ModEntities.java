package dev.minebending.registry;

import dev.minebending.Minebending;
import dev.minebending.earth.BentBlockEntity;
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

    private ModEntities() {}

    public static void init() {}

    private static <T extends net.minecraft.world.entity.Entity> EntityType<T> register(String name, EntityType.Builder<T> builder) {
        ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Minebending.id(name));
        return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
    }
}
