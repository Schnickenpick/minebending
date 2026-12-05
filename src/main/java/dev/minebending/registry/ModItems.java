package dev.minebending.registry;

import dev.minebending.Minebending;
import dev.minebending.air.Glider;
import dev.minebending.air.GliderItem;
import java.util.function.Function;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;

public final class ModItems {
    /** Aang's glider staff. The id {@code minebending:glider} is also used by the air temple loot tables. */
    public static final Item GLIDER = register("glider", GliderItem::new, new Item.Properties()
            .durability(Glider.DURABILITY)
            .repairable(Items.PHANTOM_MEMBRANE)
            .rarity(Rarity.UNCOMMON));

    private static final ResourceKey<CreativeModeTab> TOOLS_AND_UTILITIES =
            ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("tools_and_utilities"));

    private ModItems() {}

    public static void init() {
        CreativeModeTabEvents.modifyOutputEvent(TOOLS_AND_UTILITIES).register(output -> output.accept(GLIDER));
    }

    private static Item register(String name, Function<Item.Properties, Item> factory, Item.Properties properties) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Minebending.id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(properties.setId(key)));
    }
}
