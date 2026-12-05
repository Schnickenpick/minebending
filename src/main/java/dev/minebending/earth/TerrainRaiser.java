package dev.minebending.earth;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Raises earth columns over several ticks (one block per column per tick) so pillars and walls visibly grow out of
 * the ground. Anything standing on a growing column gets pushed up (and launched by fast pillars).
 */
public final class TerrainRaiser {
    /** One column growing out of {@code base} (the ground block). */
    private record Column(ServerLevel level, BlockPos base, BlockState material, int height, double launch) {}

    private static final class Job {
        final Column column;
        int placed;

        Job(Column column) { this.column = column; }
    }

    private static final List<Job> JOBS = new ArrayList<>();

    private TerrainRaiser() {}

    /**
     * How high a column at {@code base} can grow (up to {@code max}): stops at the first block that isn't air or
     * replaceable (grass, flowers, snow layers).
     */
    public static int freeHeight(ServerLevel level, BlockPos base, int max) {
        int h = 0;
        while (h < max) {
            BlockState s = level.getBlockState(base.above(h + 1));
            if (!(s.isAir() || s.canBeReplaced())) break;
            h++;
        }
        return h;
    }

    /** Start growing a column of {@code height} blocks of {@code material} on top of {@code base}. */
    public static void raise(ServerLevel level, BlockPos base, BlockState material, int height, double launch) {
        if (height > 0) JOBS.add(new Job(new Column(level, base.immutable(), material, height, launch)));
    }

    /** Called every server tick. */
    public static void tick() {
        Iterator<Job> it = JOBS.iterator();
        while (it.hasNext()) {
            Job job = it.next();
            Column c = job.column;
            BlockPos pos = c.base().above(job.placed + 1);
            BlockState here = c.level().getBlockState(pos);
            if (!(here.isAir() || here.canBeReplaced())) {      // something moved in the way
                it.remove();
                continue;
            }
            pushEntitiesUp(c, pos);
            c.level().setBlock(pos, c.material(), Block.UPDATE_ALL);
            if (job.placed == 0) {
                c.level().playSound(null, pos, c.material().getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0f, 0.6f);
            }
            job.placed++;
            if (job.placed >= c.height()) it.remove();
        }
    }

    private static void pushEntitiesUp(Column c, BlockPos newBlock) {
        AABB space = new AABB(newBlock).expandTowards(0, 1.0, 0);
        boolean top = false;
        for (Entity e : c.level().getEntities((Entity) null, space, e -> e.isAlive() && !e.isSpectator() && !(e instanceof BentBlockEntity))) {
            top = true;
            // stand on top of the new block
            if (e.getY() < newBlock.getY() + 1.0) e.setPos(e.getX(), newBlock.getY() + 1.0, e.getZ());
            Vec3 v = e.getDeltaMovement();
            double up = Math.max(v.y, c.launch());
            e.setDeltaMovement(v.x, up, v.z);
            e.hurtMarked = true;
            if (e instanceof LivingEntity living) living.resetFallDistance();
        }
    }

    /** For tests: are columns still growing? */
    public static boolean busy() { return !JOBS.isEmpty(); }

    public static void clear() { JOBS.clear(); }
}
