package dev.minebending.earth;

import dev.minebending.Minebending;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class EarthTags {
    /** Blocks earthbenders can lift and raise. Data file: data/minebending/tags/block/earthbendable.json */
    public static final TagKey<Block> EARTHBENDABLE = TagKey.create(Registries.BLOCK, Minebending.id("earthbendable"));

    private EarthTags() {}

    /** Bendable = in the tag, no block entity (chests, spawners...), not unbreakable. */
    public static boolean isBendable(BlockGetter level, BlockPos pos, BlockState state) {
        return state.is(EARTHBENDABLE) && !state.hasBlockEntity() && state.getDestroySpeed(level, pos) >= 0;
    }
}
