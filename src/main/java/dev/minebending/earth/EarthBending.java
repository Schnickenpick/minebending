package dev.minebending.earth;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Cooldowns;
import dev.minebending.bending.Element;
import dev.minebending.registry.ModEntities;
import dev.minebending.vr.ServerVr;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Server-side earthbending moves. Everything the client sends is validated here. */
public final class EarthBending {
    /** How far a lift/pillar can reach from the hand or eye. */
    public static final double REACH = 8.0;
    /** Max distance between the claimed aim origin and the player's eyes (VR hands are ~1 m away). */
    private static final double MAX_ORIGIN_OFFSET = 3.0;
    /** VR hand speed (m/s) -> block speed (blocks/tick). A 5 m/s punch gives ~1.4 blocks/tick. */
    private static final double THROW_SCALE = 0.28;
    private static final double MAX_THROW_SPEED = 3.0;

    public static final int PILLAR_HEIGHT = 3;
    public static final int WALL_HEIGHT = 2;
    public static final int WALL_HALF_WIDTH = 1;      // 3 wide
    private static final double PILLAR_LAUNCH = 0.9;  // upward velocity for things standing on a pillar

    private EarthBending() {}

    // ------------------------------------------------------------------------------------------------- LIFT
    public static boolean lift(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!canBend(player) || !player.getItemInHand(hand).isEmpty() || heldBlock(player, hand) != null) return false;
        ServerLevel level = player.level();
        BlockHitResult hit = aim(player, origin, direction, REACH);
        if (hit == null) return false;
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!EarthTags.isBendable(level, pos, state) || !mayEdit(player, pos)) return false;
        if (!Cooldowns.tryUse(player.getUUID(), "earth_lift", level.getGameTime(), 6)) return false;

        level.removeBlock(pos, false);
        level.levelEvent(2001, pos, Block.getId(state));             // crack particles + sound
        level.addFreshEntity(BentBlockEntity.lift(level, pos, state, player, hand));
        ServerVr.haptic(player, hand, 0.15f);
        return true;
    }

    // ---------------------------------------------------------------------------------------- THROW / DROP
    /** @param handVelocity VR hand velocity in m/s (desktop sends a fixed speed) */
    public static boolean throwBlock(ServerPlayer player, InteractionHand hand, Vec3 handVelocity) {
        BentBlockEntity block = heldBlock(player, hand);
        if (block == null) return false;
        Vec3 v = handVelocity.scale(THROW_SCALE);
        double speed = v.length();
        if (!Double.isFinite(speed) || speed < 1e-3) {
            block.drop();
            return true;
        }
        if (speed > MAX_THROW_SPEED) v = v.scale(MAX_THROW_SPEED / speed);
        block.launch(v);
        ServerVr.haptic(player, hand, 0.2f);
        return true;
    }

    public static boolean drop(ServerPlayer player, InteractionHand hand) {
        BentBlockEntity block = heldBlock(player, hand);
        if (block == null) return false;
        block.drop();
        return true;
    }

    // ----------------------------------------------------------------------------------------------- PILLAR
    public static boolean pillar(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        BlockHitResult hit = aim(player, origin, direction, REACH + 4);
        if (hit == null) return false;
        BlockPos base = groundBelowOrAt(level, hit.getBlockPos(), hit.getDirection());
        if (base == null || !mayEdit(player, base)) return false;
        int height = TerrainRaiser.freeHeight(level, base, PILLAR_HEIGHT);
        if (height == 0) return false;
        if (!Cooldowns.tryUse(player.getUUID(), "earth_pillar", level.getGameTime(), 20)) return false;
        TerrainRaiser.raise(level, base, level.getBlockState(base), height, PILLAR_LAUNCH);
        ServerVr.haptic(player, hand, 0.25f);
        return true;
    }

    // ------------------------------------------------------------------------------------------------- WALL
    /** Wall across the direction the player faces, 2.5 blocks in front of their feet. */
    public static boolean wall(ServerPlayer player, Vec3 facing) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        Vec3 flat = new Vec3(facing.x, 0, facing.z);
        if (flat.lengthSqr() < 1e-4) flat = player.getLookAngle().multiply(1, 0, 1);
        flat = flat.normalize();
        Vec3 center = player.position().add(flat.scale(2.5));
        Vec3 side = new Vec3(-flat.z, 0, flat.x);

        int raised = 0;
        boolean cooldownChecked = false;
        for (int i = -WALL_HALF_WIDTH; i <= WALL_HALF_WIDTH; i++) {
            Vec3 p = center.add(side.scale(i));
            BlockPos column = BlockPos.containing(p.x, player.getY() + 1, p.z);
            BlockPos base = findGround(level, column, 4);
            if (base == null || !mayEdit(player, base)) continue;
            int height = TerrainRaiser.freeHeight(level, base, WALL_HEIGHT);
            if (height == 0) continue;
            if (!cooldownChecked) {
                if (!Cooldowns.tryUse(player.getUUID(), "earth_wall", level.getGameTime(), 40)) return false;
                cooldownChecked = true;
            }
            TerrainRaiser.raise(level, base, level.getBlockState(base), height, 0.3);
            raised++;
        }
        if (raised > 0) {
            ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.3f);
            ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.3f);
        }
        return raised > 0;
    }

    // ---------------------------------------------------------------------------------------------- helpers
    public static boolean canBend(ServerPlayer player) {
        return BendingAttachments.is(player, Element.EARTH) && player.isAlive() && !player.isSpectator();
    }

    private static boolean mayEdit(ServerPlayer player, BlockPos pos) {
        return player.mayBuild() && player.level().mayInteract(player, pos) && player.level().getWorldBorder().isWithinBounds(pos);
    }

    /** Raycast from a validated origin; null if nothing (or the client sent nonsense). */
    private static @Nullable BlockHitResult aim(ServerPlayer player, Vec3 origin, Vec3 direction, double reach) {
        if (!isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return null;
        if (origin.distanceTo(player.getEyePosition()) > MAX_ORIGIN_OFFSET) origin = player.getEyePosition();
        Vec3 end = origin.add(direction.normalize().scale(reach));
        BlockHitResult hit = player.level().clip(new ClipContext(origin, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /** The ground block a pillar grows from: the hit block if bendable, else the bendable block below it. */
    private static @Nullable BlockPos groundBelowOrAt(ServerLevel level, BlockPos hit, Direction face) {
        if (EarthTags.isBendable(level, hit, level.getBlockState(hit))) return hit;
        BlockPos below = hit.below();
        return EarthTags.isBendable(level, below, level.getBlockState(below)) ? below : null;
    }

    /** Topmost bendable ground block at or below {@code start}, searching {@code depth} blocks down. */
    private static @Nullable BlockPos findGround(ServerLevel level, BlockPos start, int depth) {
        BlockPos p = start;
        for (int i = 0; i <= depth; i++, p = p.below()) {
            BlockState s = level.getBlockState(p);
            if (s.isAir() || s.canBeReplaced()) continue;
            return EarthTags.isBendable(level, p, s) ? p : null;
        }
        return null;
    }

    /** The block this player holds in that hand, if any. */
    public static @Nullable BentBlockEntity heldBlock(ServerPlayer player, InteractionHand hand) {
        List<BentBlockEntity> list = player.level().getEntities(ModEntities.BENT_BLOCK, player.getBoundingBox().inflate(20),
                e -> e.isHeld() && e.hand() == hand && player.getUUID().equals(e.ownerUuid()));
        return list.isEmpty() ? null : list.get(0);
    }

    private static boolean isFinite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z) && Mth.abs((float) v.x) < 3e7;
    }
}
