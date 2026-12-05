package dev.minebending.water;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Cooldowns;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireballEntity;
import dev.minebending.network.FxPayload;
import dev.minebending.registry.ModEntities;
import dev.minebending.vr.ServerVr;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server-side waterbending. Draw/throw/drop and freeze/wave are one-shot; the water shield is channelled (start/stop
 * from the client, run every tick here, limited by stamina).
 *
 * <p>Water never changes the world permanently: drawing doesn't remove source blocks, orbs never place water, and
 * ice is temporary ({@link TempBlocks}).
 */
public final class WaterBending {
    public static final double DRAW_REACH = 8.0;
    public static final int DRAW_COOLDOWN = 8;
    /** VR hand speed (m/s) -> orb speed (blocks/tick). */
    private static final double THROW_SCALE = 0.35;
    private static final double MIN_THROW_SPEED = 0.9;
    private static final double MAX_THROW_SPEED = 2.6;

    public static final double FREEZE_RADIUS = 4.5;
    public static final int FREEZE_COOLDOWN = 60;
    public static final int ICE_TICKS = 200;               // frozen water surface lasts 10 s
    public static final int CAGE_TICKS = 80;               // ice cage around frozen mobs lasts 4 s
    private static final int FREEZE_SLOW_TICKS = 80;
    private static final float FREEZE_DAMAGE = 2.0f;
    private static final int MAX_CAGED = 6;

    public static final int WAVE_COOLDOWN = 40;
    public static final double WAVE_RANGE = 5.0, WAVE_RANGE_WET = 8.0;
    private static final double WAVE_PUSH = 0.9, WAVE_PUSH_WET = 1.5;
    private static final double WAVE_COS = Math.cos(Math.toRadians(55));
    private static final double WAVE_SPEED = 1.0;          // blocks/tick the wave front travels

    public static final int SHIELD_MAX = 100;              // 5 s of shield
    public static final int SHIELD_EXHAUSTED_TICKS = 40;
    public static final double SHIELD_RADIUS = 2.2;

    /** Synced state bits (see {@link BendingAttachments#WATER_STATE}): what other clients should draw. */
    public static final byte SHIELD = 1;

    private static final double MAX_ORIGIN_OFFSET = 3.0;

    private static final class State {
        boolean shield;
        int stamina = SHIELD_MAX;
        long exhaustedUntil;
        int shieldTicks;
    }

    /** A wave rolling outward over several ticks; pushes each entity once when its front passes. */
    private static final class Wave {
        final ServerLevel level;
        final UUID owner;
        final Vec3 origin, dir;
        final double range, push;
        final Set<Integer> hit = new HashSet<>();
        double radius;

        Wave(ServerLevel level, UUID owner, Vec3 origin, Vec3 dir, double range, double push) {
            this.level = level;
            this.owner = owner;
            this.origin = origin;
            this.dir = dir;
            this.range = range;
            this.push = push;
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final List<Wave> WAVES = new ArrayList<>();

    private WaterBending() {}

    public static boolean canBend(Player player) {
        return BendingAttachments.is(player, Element.WATER) && player.isAlive() && !player.isSpectator();
    }

    private static State state(Player player) { return STATES.computeIfAbsent(player.getUUID(), u -> new State()); }

    // ------------------------------------------------------------------------------------------------- DRAW
    public static boolean draw(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!canBend(player) || !player.getItemInHand(hand).isEmpty() || heldOrb(player, hand) != null) return false;
        if (!isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return false;
        if (origin.distanceTo(player.getEyePosition()) > MAX_ORIGIN_OFFSET) origin = player.getEyePosition();
        ServerLevel level = player.level();
        Vec3 source = findSource(level, player, origin, direction.normalize());
        if (source == null) return false;
        if (!Cooldowns.tryUse(player.getUUID(), "water_draw", level.getGameTime(), DRAW_COOLDOWN)) return false;

        level.addFreshEntity(WaterOrbEntity.draw(level, source, player, hand));
        level.playSound(null, source.x, source.y, source.z, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 0.8f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.WATER_DRAW, source, Vec3.ZERO);
        ServerVr.haptic(player, hand, 0.12f);
        return true;
    }

    /**
     * Where water can be drawn from along the aim ray: water (source, flowing or waterlogged), ice, snow, a water
     * cauldron; else the water the player stands in; else the rain above them. Null if there is no water. Shared with
     * the client (VR "aiming at water" check), so it only uses {@link Level}.
     */
    public static @Nullable Vec3 findSource(Level level, Entity player, Vec3 origin, Vec3 dir) {
        Vec3 end = origin.add(dir.scale(DRAW_REACH));
        BlockHitResult hit = level.clip(new ClipContext(origin, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (level.getFluidState(pos).is(FluidTags.WATER) || state.is(BlockTags.ICE) || state.is(BlockTags.SNOW)
                    || state.is(Blocks.WATER_CAULDRON)) {
                return hit.getLocation().add(0, 0.3, 0);
            }
        }
        if (standsInWater(player)) return player.position().add(dir.multiply(1, 0, 1).scale(0.8)).add(0, 0.6, 0);
        if (level.isRainingAt(BlockPos.containing(player.getEyePosition()).above())) return origin.add(0, 1.5, 0);
        return null;
    }

    // ---------------------------------------------------------------------------------------- THROW / DROP
    /** @param handVelocity VR hand velocity in m/s (desktop sends a fixed speed along the look direction) */
    public static boolean throwOrb(ServerPlayer player, InteractionHand hand, Vec3 handVelocity) {
        WaterOrbEntity orb = heldOrb(player, hand);
        if (orb == null) return false;
        Vec3 v = handVelocity.scale(THROW_SCALE);
        double speed = v.length();
        if (!Double.isFinite(speed) || speed < 1e-3) {
            orb.drop();
            return true;
        }
        if (speed < MIN_THROW_SPEED) v = v.scale(MIN_THROW_SPEED / speed);
        if (speed > MAX_THROW_SPEED) v = v.scale(MAX_THROW_SPEED / speed);
        orb.launch(v);
        ServerVr.haptic(player, hand, 0.15f);
        return true;
    }

    public static boolean drop(ServerPlayer player, InteractionHand hand) {
        WaterOrbEntity orb = heldOrb(player, hand);
        if (orb == null) return false;
        orb.drop();
        return true;
    }

    /** The orb this player holds in that hand, if any. */
    public static @Nullable WaterOrbEntity heldOrb(Player player, InteractionHand hand) {
        List<WaterOrbEntity> list = player.level().getEntities(ModEntities.WATER_ORB, player.getBoundingBox().inflate(20),
                e -> e.isHeld() && e.hand() == hand && player.getUUID().equals(e.ownerUuid()));
        return list.isEmpty() ? null : list.get(0);
    }

    // ----------------------------------------------------------------------------------------------- FREEZE
    /**
     * Ice shockwave around the player: the water surface nearby freezes over (walkable, temporary), mobs and players
     * around get frozen (slowness, frost, a short ice cage), fire on them goes out, fire blasts are doused.
     */
    public static boolean freeze(ServerPlayer player) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        if (!Cooldowns.tryUse(player.getUUID(), "water_freeze", level.getGameTime(), FREEZE_COOLDOWN)) return false;
        Vec3 center = player.position();
        AABB area = new AABB(center, center).inflate(FREEZE_RADIUS, 3, FREEZE_RADIUS);
        List<LivingEntity> living = level.getEntitiesOfClass(LivingEntity.class, area, e -> e.isAlive() && !e.isSpectator());

        // 1. freeze the water surface (never where an entity is, nobody gets entombed)
        if (mayBuild(player)) {
            BlockPos feet = player.blockPosition();
            int r = (int) Math.ceil(FREEZE_RADIUS);
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dz * dz > FREEZE_RADIUS * FREEZE_RADIUS) continue;
                    for (int dy = 1; dy >= -3; dy--) {
                        BlockPos pos = feet.offset(dx, dy, dz);
                        BlockState state = level.getBlockState(pos);
                        if (!state.is(Blocks.WATER) || !level.getBlockState(pos.above()).isAir()) continue;
                        if (mayEdit(player, pos) && !occupied(living, pos)) TempBlocks.place(level, pos, Blocks.ICE.defaultBlockState(), ICE_TICKS);
                        break;                                          // only the top water block of each column
                    }
                }
            }
        }

        // 2. freeze what's standing around
        int caged = 0;
        for (LivingEntity e : living) {
            if (e == player || e.distanceToSqr(center) > FREEZE_RADIUS * FREEZE_RADIUS) continue;
            e.clearFire();
            e.hurtServer(level, level.damageSources().playerAttack(player), FREEZE_DAMAGE);
            e.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, FREEZE_SLOW_TICKS, 3), player);
            e.setTicksFrozen(Math.max(e.getTicksFrozen(), e.getTicksRequiredToFreeze() + 60));   // frost overlay + shiver
            // cage only things standing on something (not flying/falling); checks the block, not onGround (no-AI mobs)
            boolean standing = !level.getBlockState(BlockPos.containing(e.getX(), e.getY() - 0.1, e.getZ())).isAir();
            if (caged < MAX_CAGED && standing && cage(level, player, e, living)) caged++;
        }
        for (FireballEntity fb : level.getEntitiesOfClass(FireballEntity.class, area, Entity::isAlive)) douse(level, fb);
        player.clearFire();

        level.playSound(null, center.x, center.y, center.z, SoundEvents.GLASS_BREAK, SoundSource.PLAYERS, 1.0f, 0.6f);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.PLAYER_HURT_FREEZE, SoundSource.PLAYERS, 1.0f, 0.8f);
        FxPayload.send(level, FxPayload.Kind.WATER_FREEZE, center.add(0, 0.1, 0), Vec3.ZERO);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.3f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.3f);
        return true;
    }

    /** Packed ice around the target's feet (4 sides, only in air, never inside another entity). */
    private static boolean cage(ServerLevel level, ServerPlayer player, LivingEntity target, List<LivingEntity> living) {
        if (!mayBuild(player)) return false;
        BlockPos feet = target.blockPosition();
        boolean any = false;
        for (BlockPos pos : new BlockPos[] {feet.north(), feet.south(), feet.east(), feet.west()}) {
            if (!level.getBlockState(pos).isAir() || !mayEdit(player, pos) || occupied(living, pos)) continue;
            if (player.getBoundingBox().intersects(new AABB(pos))) continue;
            TempBlocks.place(level, pos, Blocks.PACKED_ICE.defaultBlockState(), CAGE_TICKS);
            any = true;
        }
        return any;
    }

    private static boolean occupied(List<LivingEntity> living, BlockPos pos) {
        AABB box = new AABB(pos);
        for (LivingEntity e : living) if (e.getBoundingBox().intersects(box)) return true;
        return false;
    }

    // ------------------------------------------------------------------------------------------------- WAVE
    /** A wave rolling out in an arc in front of the player. Stronger and longer near water; surfs you along in water. */
    public static boolean wave(ServerPlayer player, Vec3 direction) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        Vec3 flat = isFinite(direction) ? new Vec3(direction.x, 0, direction.z) : Vec3.ZERO;
        if (flat.lengthSqr() < 1e-4) flat = player.getLookAngle().multiply(1, 0, 1);
        if (flat.lengthSqr() < 1e-4) return false;
        flat = flat.normalize();
        if (!Cooldowns.tryUse(player.getUUID(), "water_wave", level.getGameTime(), WAVE_COOLDOWN)) return false;

        boolean wet = nearWater(player);
        double range = wet ? WAVE_RANGE_WET : WAVE_RANGE;
        Vec3 origin = player.position();
        WAVES.add(new Wave(level, player.getUUID(), origin, flat, range, wet ? WAVE_PUSH_WET : WAVE_PUSH));
        if (standsInWater(player)) {                           // ride your own wave
            player.push(flat.x * 0.9, 0.35, flat.z * 0.9);
            player.hurtMarked = true;
        }
        player.clearFire();
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.PLAYER_SPLASH_HIGH_SPEED, SoundSource.PLAYERS, 1.0f, 0.7f);
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 1.0f, 0.6f);
        FxPayload.send(level, FxPayload.Kind.WATER_WAVE, origin, flat.scale(range));    // length = range
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.25f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.25f);
        return true;
    }

    private static boolean tickWave(Wave w) {
        double inner = w.radius;
        w.radius = Math.min(w.range, w.radius + WAVE_SPEED);
        AABB box = new AABB(w.origin, w.origin).inflate(w.radius + 1, 2.5, w.radius + 1);
        for (Entity e : w.level.getEntities((Entity) null, box, e -> e.isAlive() && !e.isSpectator() && !w.owner.equals(e.getUUID()))) {
            Vec3 to = e.position().subtract(w.origin).multiply(1, 0, 1);
            double dist = to.length();
            if (dist > w.radius + 0.5 || dist < inner - 0.5 || w.hit.contains(e.getId())) continue;
            Vec3 away = dist > 1e-3 ? to.scale(1 / dist) : w.dir;
            if (dist > 1.0 && away.dot(w.dir) < WAVE_COS) continue;
            w.hit.add(e.getId());
            if (e instanceof FireballEntity fb) {
                douse(w.level, fb);
            } else if (e instanceof LivingEntity living) {
                double strength = w.push * (1.0 - 0.4 * dist / w.range);
                Vec3 push = away.add(w.dir).normalize().scale(strength);
                living.clearFire();
                living.push(push.x, 0.35, push.z);
                living.hurtMarked = true;
                living.resetFallDistance();
            }
        }
        return w.radius < w.range;
    }

    // ----------------------------------------------------------------------------------------------- SHIELD
    public static boolean shieldStart(ServerPlayer player) {
        if (!canBend(player)) return false;
        State s = state(player);
        if (player.level().getGameTime() < s.exhaustedUntil || s.stamina <= 0) return false;
        if (!s.shield) s.shieldTicks = 0;
        s.shield = true;
        sync(player, s);
        Vec3 p = player.position();
        player.level().playSound(null, p.x, p.y, p.z, SoundEvents.BUCKET_EMPTY, SoundSource.PLAYERS, 0.8f, 0.8f);
        return true;
    }

    public static boolean shieldStop(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || !s.shield) return false;
        s.shield = false;
        sync(player, s);
        return true;
    }

    private static void tickShield(ServerPlayer player, State s) {
        ServerLevel level = player.level();
        if (!s.shield) {
            s.stamina = Math.min(SHIELD_MAX, s.stamina + 2);
            return;
        }
        s.shieldTicks++;
        if (--s.stamina <= 0) {
            s.shield = false;
            s.exhaustedUntil = level.getGameTime() + SHIELD_EXHAUSTED_TICKS;
            sync(player, s);
            Vec3 p = player.position();
            level.playSound(null, p.x, p.y, p.z, SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 0.8f, 0.6f);
            FxPayload.send(level, FxPayload.Kind.WATER_SPLASH, p.add(0, 1, 0), Vec3.ZERO);
            ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.3f);
            return;
        }
        Vec3 c = player.position().add(0, player.getBbHeight() / 2, 0);
        player.clearFire();
        // stop incoming projectiles (fire blasts fizzle)
        for (Projectile proj : level.getEntitiesOfClass(Projectile.class, new AABB(c, c).inflate(SHIELD_RADIUS + 4), Entity::isAlive)) {
            if (proj.getOwner() == player) continue;
            Vec3 v = proj.getDeltaMovement();
            Vec3 to = c.subtract(proj.position());
            if (to.length() > SHIELD_RADIUS + v.length() * 1.2 || v.dot(to) <= 0) continue;
            proj.setDeltaMovement(v.scale(-0.1).add(0, -0.15, 0));
            proj.hurtMarked = true;
        }
        for (FireballEntity fb : level.getEntitiesOfClass(FireballEntity.class, new AABB(c, c).inflate(SHIELD_RADIUS + 2), Entity::isAlive)) {
            Vec3 to = c.subtract(fb.position());
            if (fb.ownerEntityId() == player.getId()) continue;
            if (to.length() <= SHIELD_RADIUS + fb.getDeltaMovement().length() * 1.2) douse(level, fb);
        }
        if (s.shieldTicks % 5 == 0) {          // nudge mobs out of the bubble
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(c, c).inflate(1.6), e -> e != player && e.isAlive() && !e.isSpectator())) {
                Vec3 away = e.position().subtract(player.position()).multiply(1, 0, 1);
                if (away.lengthSqr() < 1e-4) continue;
                away = away.normalize().scale(0.4);
                e.push(away.x, 0.1, away.z);
                e.hurtMarked = true;
                e.clearFire();
            }
        }
        // healing waters: standing in water (or rain) the shield slowly heals
        if (s.shieldTicks % 20 == 0 && (standsInWater(player) || level.isRainingAt(player.blockPosition().above()))) {
            player.heal(1.0f);
        }
        if (s.shieldTicks % 12 == 1) {
            level.playSound(null, c.x, c.y, c.z, SoundEvents.BUBBLE_COLUMN_UPWARDS_INSIDE, SoundSource.PLAYERS, 0.6f, 1.0f);
        }
    }

    // ------------------------------------------------------------------------------------------------- tick
    public static void tick(MinecraftServer server) {
        Iterator<Map.Entry<UUID, State>> it = STATES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, State> entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            State s = entry.getValue();
            if (player == null) {
                it.remove();
                continue;
            }
            if (!canBend(player)) {
                if (s.shield) {
                    s.shield = false;
                    sync(player, s);
                }
                continue;
            }
            tickShield(player, s);
        }
        WAVES.removeIf(w -> !tickWave(w));
    }

    // ------------------------------------------------------------------------------------------------- misc
    /** Water meets fire: the fire blast fizzles into steam. */
    public static void douse(ServerLevel level, FireballEntity fb) {
        level.playSound(null, fb.getX(), fb.getY(), fb.getZ(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.STEAM, fb.position(), Vec3.ZERO);
        fb.discard();
    }

    /** Feet or eyes in water? Checks blocks directly (doesn't depend on the player having ticked). */
    public static boolean standsInWater(Entity e) {
        return e.level().getFluidState(e.blockPosition()).is(FluidTags.WATER)
                || e.level().getFluidState(BlockPos.containing(e.getEyePosition())).is(FluidTags.WATER);
    }

    /** In water, in the rain, or water within a few blocks. */
    public static boolean nearWater(Player player) {
        if (standsInWater(player) || player.level().isRainingAt(player.blockPosition().above())) return true;
        BlockPos c = player.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(c.offset(-3, -2, -3), c.offset(3, 1, 3))) {
            if (player.level().getFluidState(p).is(FluidTags.WATER)) return true;
        }
        return false;
    }

    private static boolean mayBuild(ServerPlayer player) { return player.mayBuild(); }

    private static boolean mayEdit(ServerPlayer player, BlockPos pos) {
        return player.mayBuild() && player.level().mayInteract(player, pos) && player.level().getWorldBorder().isWithinBounds(pos);
    }

    private static void sync(ServerPlayer player, State s) {
        byte flags = s.shield ? SHIELD : 0;
        if (flags == 0) player.removeAttached(BendingAttachments.WATER_STATE);
        else player.setAttached(BendingAttachments.WATER_STATE, flags);
    }

    public static void clear(UUID player) { STATES.remove(player); }

    public static void clearAll() {
        STATES.clear();
        WAVES.clear();
    }

    /** For tests. */
    public static int stamina(Player player) { State s = STATES.get(player.getUUID()); return s == null ? SHIELD_MAX : s.stamina; }

    public static boolean wavesRunning() { return !WAVES.isEmpty(); }

    /** HUD: is the shield up / ticks of rest left after it ran out. */
    public static boolean shielding(Player player) { State s = STATES.get(player.getUUID()); return s != null && s.shield; }

    public static int exhaustedTicks(Player player) {
        State s = STATES.get(player.getUUID());
        return s == null ? 0 : (int) Math.max(0, s.exhaustedUntil - player.level().getGameTime());
    }

    private static boolean isFinite(Vec3 v) { return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z); }
}
