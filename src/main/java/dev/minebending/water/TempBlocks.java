package dev.minebending.water;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Temporary blocks (waterbending ice). Every block placed here remembers the original state and is put back after
 * its lifetime, when someone breaks it (no drops, see Minebending's block-break hook), and on server stop, so
 * waterbending never changes the world permanently.
 */
public final class TempBlocks {
    private record Entry(BlockState original, BlockState placed, long revertAt) {}

    private static final Map<ServerLevel, Map<BlockPos, Entry>> BLOCKS = new HashMap<>();

    private TempBlocks() {}

    /** Place {@code state} at {@code pos} for {@code ticks}. Re-placing an existing temp block keeps its original. */
    public static void place(ServerLevel level, BlockPos pos, BlockState state, int ticks) {
        pos = pos.immutable();
        Map<BlockPos, Entry> map = BLOCKS.computeIfAbsent(level, l -> new LinkedHashMap<>());
        Entry old = map.get(pos);
        BlockState original = old != null ? old.original() : level.getBlockState(pos);
        long revertAt = level.getGameTime() + ticks;
        if (old != null) revertAt = Math.max(revertAt, old.revertAt());
        level.setBlock(pos, state, Block.UPDATE_ALL);
        map.put(pos, new Entry(original, state, revertAt));
    }

    public static boolean isTemp(Level level, BlockPos pos) {
        Map<BlockPos, Entry> map = level instanceof ServerLevel sl ? BLOCKS.get(sl) : null;
        return map != null && map.containsKey(pos);
    }

    /** Put the original block back right now (e.g. someone is breaking the ice). */
    public static boolean revertNow(ServerLevel level, BlockPos pos, boolean effects) {
        Map<BlockPos, Entry> map = BLOCKS.get(level);
        Entry e = map == null ? null : map.remove(pos);
        if (e == null) return false;
        restore(level, pos, e, effects);
        return true;
    }

    /** Called every server tick: revert expired blocks (waits for unloaded chunks to come back). */
    public static void tick() {
        for (Map.Entry<ServerLevel, Map<BlockPos, Entry>> lvl : BLOCKS.entrySet()) {
            ServerLevel level = lvl.getKey();
            long now = level.getGameTime();
            int effects = 0;
            Iterator<Map.Entry<BlockPos, Entry>> it = lvl.getValue().entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<BlockPos, Entry> e = it.next();
                if (now < e.getValue().revertAt() || !level.isLoaded(e.getKey())) continue;
                it.remove();
                restore(level, e.getKey(), e.getValue(), effects++ % 3 == 0);     // crack effect on every third block
            }
        }
        BLOCKS.values().removeIf(Map::isEmpty);
    }

    private static void restore(ServerLevel level, BlockPos pos, Entry e, boolean effects) {
        BlockState now = level.getBlockState(pos);
        // still our block, or our ice melted into water (torch nearby): put the original back. Anything else means
        // someone else changed the spot since; leave it alone.
        boolean melted = e.placed().is(Blocks.ICE) && now.is(Blocks.WATER) && now.getFluidState().is(FluidTags.WATER);
        if (now != e.placed() && !melted) return;
        if (effects) level.levelEvent(2001, pos, Block.getId(e.placed()));         // ice crack particles + sound
        level.setBlock(pos, e.original(), Block.UPDATE_ALL);
    }

    /** Server stopping: revert everything so no temp block is ever saved. */
    public static void revertAll() {
        for (Map.Entry<ServerLevel, Map<BlockPos, Entry>> lvl : BLOCKS.entrySet()) {
            for (Map.Entry<BlockPos, Entry> e : lvl.getValue().entrySet()) restore(lvl.getKey(), e.getKey(), e.getValue(), false);
        }
        BLOCKS.clear();
    }

    /** For tests. */
    public static int count(ServerLevel level) {
        Map<BlockPos, Entry> map = BLOCKS.get(level);
        return map == null ? 0 : map.size();
    }

    public static void clear() { BLOCKS.clear(); }
}
