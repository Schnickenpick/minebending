package dev.minebending.fire;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Cooldowns;
import dev.minebending.bending.Element;
import dev.minebending.network.FxPayload;
import dev.minebending.registry.ModEntities;
import dev.minebending.vr.ServerVr;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.FluidTags;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server-side firebending. Blast and nova are one-shot; flamethrower and jets are channelled (start/stop from the
 * client, the server runs them every tick and can cut them off: overheat, out of fuel, water).
 *
 * <p>Fire hurts and ignites entities but never sets blocks on fire.
 */
public final class FireBending {
    public static final double BLAST_SPEED = 1.3;        // blocks/tick
    public static final int BLAST_COOLDOWN = 20;         // per hand (1 s): alternating fists gives ~2 blasts/s

    public static final double FLAME_RANGE = 6.5;
    private static final double FLAME_COS = Math.cos(Math.toRadians(20));
    public static final int FLAME_MAX_HEAT = 80;         // 4 s of continuous fire
    public static final int OVERHEAT_TICKS = 50;
    private static final float FLAME_DAMAGE = 2.5f;

    public static final int JET_FUEL = 60;               // 3 s in the air, refills on the ground

    public static final double NOVA_RADIUS = 5.0;
    public static final int NOVA_COOLDOWN = 60;
    private static final float NOVA_DAMAGE = 10.0f;

    public static final int LIGHTNING_CHARGE = 30;      // ticks of gathering (half in a thunderstorm)
    public static final int LIGHTNING_COOLDOWN = 100;
    public static final double LIGHTNING_RANGE = 40;
    public static final float LIGHTNING_DAMAGE = 16f;
    public static final int LIGHTNING_CHAINS = 3;
    public static final double CHAIN_RANGE = 5, WATER_RANGE = 7;
    private static final int LIGHTNING_SLACK = 4;          // network latency tolerance on the charge time
    private static final int LIGHTNING_MAX_HOLD = 110;     // after the charge: pull back + strike windows + slack
    private static final float OVERLOAD_DAMAGE = 5f;

    /** Synced state bits (see {@link BendingAttachments#FIRE_STATE}): what other clients should draw. */
    public static final byte FLAME_MAIN = 1, FLAME_OFF = 2, JETS = 4, LIGHTNING = 8;

    private static final double MAX_ORIGIN_OFFSET = 3.0;

    private static final class State {
        @Nullable InteractionHand flameHand;
        int heat;
        long overheatedUntil;
        boolean jets;
        int fuel = JET_FUEL;
        int flameTicks;
        long lightningSince = -1;      // game time the charge started, -1 = not charging
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    private FireBending() {}

    public static boolean canBend(Player player) {
        return BendingAttachments.is(player, Element.FIRE) && player.isAlive() && !player.isSpectator();
    }

    private static State state(Player player) { return STATES.computeIfAbsent(player.getUUID(), u -> new State()); }

    /** Fire doesn't work underwater: hiss + steam instead. */
    private static boolean drowned(ServerPlayer player, Vec3 at) {
        if (!underwater(player)) return false;
        ServerLevel level = player.level();
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.6f, 1.4f);
        FxPayload.send(level, FxPayload.Kind.STEAM, at, Vec3.ZERO);
        return true;
    }

    // ------------------------------------------------------------------------------------------------ BLAST
    public static boolean blast(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!canBend(player) || !isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return false;
        if (origin.distanceTo(player.getEyePosition()) > MAX_ORIGIN_OFFSET) origin = player.getEyePosition();
        Vec3 dir = direction.normalize();
        if (drowned(player, origin)) return false;
        ServerLevel level = player.level();
        String key = hand == InteractionHand.MAIN_HAND ? "fire_blast_main" : "fire_blast_off";
        if (!Cooldowns.tryUse(player.getUUID(), key, level.getGameTime(), BLAST_COOLDOWN)) return false;

        level.addFreshEntity(FireballEntity.shoot(level, player, hand, origin.add(dir.scale(0.7)), dir.scale(BLAST_SPEED)));
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.9f, 0.9f + level.getRandom().nextFloat() * 0.3f);
        ServerVr.haptic(player, hand, 0.08f);
        return true;
    }

    // ----------------------------------------------------------------------------------------- FLAMETHROWER
    public static boolean flameStart(ServerPlayer player, InteractionHand hand) {
        if (!canBend(player)) return false;
        State s = state(player);
        if (player.level().getGameTime() < s.overheatedUntil) return false;
        if (drowned(player, flameOrigin(player, hand))) return false;
        if (s.flameHand == null) s.flameTicks = 0;
        s.flameHand = hand;
        sync(player, s);
        return true;
    }

    public static boolean flameStop(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || s.flameHand == null) return false;
        s.flameHand = null;
        sync(player, s);
        return true;
    }

    /** Where the flame stream starts: in front of the VR hand, or right of/below the eyes on desktop. */
    public static Vec3 flameOrigin(Player player, InteractionHand hand) {
        Vec3 vr = ServerVr.handPosition(player, hand);
        if (vr != null) return vr.add(ServerVr.handDirection(player, hand).scale(0.25));
        Vec3 look = player.getLookAngle();
        Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(hand == InteractionHand.MAIN_HAND ? 0.35 : -0.35);
        return player.getEyePosition().add(look.scale(0.6)).add(side).add(0, -0.35, 0);
    }

    public static Vec3 flameDirection(Player player, InteractionHand hand) {
        return ServerVr.isVrPlayer(player) ? ServerVr.handDirection(player, hand) : player.getLookAngle();
    }

    // ------------------------------------------------------------------------------------------------- JETS
    public static boolean jetsStart(ServerPlayer player) {
        if (!canBend(player)) return false;
        State s = state(player);
        if (s.fuel <= 0 || drowned(player, player.position())) return false;
        if (!s.jets) {
            Vec3 feet = player.position();
            player.level().playSound(null, feet.x, feet.y, feet.z, SoundEvents.FIRECHARGE_USE, SoundSource.PLAYERS, 0.7f, 0.8f);
        }
        s.jets = true;
        sync(player, s);
        return true;
    }

    public static boolean jetsStop(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || !s.jets) return false;
        s.jets = false;
        sync(player, s);
        return true;
    }

    // ------------------------------------------------------------------------------------------------- NOVA
    public static boolean nova(ServerPlayer player) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        Vec3 center = player.position().add(0, 0.2, 0);
        if (drowned(player, center)) return false;
        if (!Cooldowns.tryUse(player.getUUID(), "fire_nova", level.getGameTime(), NOVA_COOLDOWN)) return false;

        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(NOVA_RADIUS, 2.5, NOVA_RADIUS),
                e -> e != player && e.isAlive() && !e.isSpectator())) {
            Vec3 away = e.position().subtract(center).multiply(1, 0, 1);
            double dist = away.length();
            if (dist > NOVA_RADIUS) continue;
            double strength = 1.0 - dist / NOVA_RADIUS * 0.4;            // 100 % at the centre, 60 % at the edge
            Vec3 push = dist > 1e-3 ? away.scale(1.0 / dist) : player.getLookAngle().multiply(1, 0, 1).normalize();
            FireballEntity.hurt(level, e, (float) (NOVA_DAMAGE * strength), push.scale(1.4 * strength).add(0, 0.3, 0), player);
        }
        level.playSound(null, center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE, SoundSource.PLAYERS, 0.9f, 0.7f);
        level.playSound(null, center.x, center.y, center.z, SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 1.0f, 0.5f);
        FxPayload.send(level, FxPayload.Kind.NOVA, center, Vec3.ZERO);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.35f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.35f);
        return true;
    }

    // -------------------------------------------------------------------------------------------- LIGHTNING
    /** Ticks of gathering needed right now: a thunderstorm halves it (you draw on the storm). */
    public static int lightningChargeTicks(net.minecraft.world.level.Level level) {
        return level.isThundering() ? LIGHTNING_CHARGE / 2 : LIGHTNING_CHARGE;
    }

    /** The bender starts gathering energy. Stops flame and jets: lightning needs full focus. */
    public static boolean lightningCharge(ServerPlayer player) {
        if (!canBend(player)) return false;
        ServerLevel level = player.level();
        if (drowned(player, player.getEyePosition())) return false;
        if (!Cooldowns.ready(player.getUUID(), "fire_lightning", level.getGameTime())) return false;
        State s = state(player);
        s.flameHand = null;
        s.jets = false;
        s.lightningSince = level.getGameTime();
        sync(player, s);
        LightningAbilities.redirectStop(player);                    // can't catch lightning while making your own
        return true;
    }

    /**
     * Spend the charge (strike, call down, burst). False, with a harmless fizzle, if it wasn't complete yet (or this
     * is a cheat); false without effects if there was no charge at all.
     */
    static boolean takeCharge(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || s.lightningSince < 0 || !canBend(player)) return false;
        long held = player.level().getGameTime() - s.lightningSince;
        s.lightningSince = -1;
        sync(player, s);
        if (held < lightningChargeTicks(player.level()) - LIGHTNING_SLACK) {
            fizzleLightning(player);
            return false;
        }
        return true;
    }

    /** Where a move leaves the hand, clamped to near the player (the client could send anything). */
    static Vec3 clampOrigin(ServerPlayer player, Vec3 origin) {
        return origin.distanceTo(player.getEyePosition()) > MAX_ORIGIN_OFFSET ? player.getEyePosition() : origin;
    }

    /** Charge dropped. Before it was complete: harmless fizzle. After: overload, the bender gets shocked. */
    public static boolean lightningCancel(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || s.lightningSince < 0) return false;
        long held = player.level().getGameTime() - s.lightningSince;
        s.lightningSince = -1;
        sync(player, s);
        if (held >= lightningChargeTicks(player.level())) overload(player);
        else fizzleLightning(player);
        return true;
    }

    public static boolean lightningStrike(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        State s = STATES.get(player.getUUID());
        if (s == null || s.lightningSince < 0 || !canBend(player)) return false;
        if (!isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return false;
        if (!takeCharge(player)) return false;                          // not actually charged (or a cheat)
        ServerLevel level = player.level();
        origin = clampOrigin(player, origin);
        Vec3 dir = direction.normalize();
        Cooldowns.tryUse(player.getUUID(), "fire_lightning", level.getGameTime(), LIGHTNING_COOLDOWN);

        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 1.0f, 1.8f);
        ServerVr.haptic(player, hand, 0.5f);
        bolt(level, player, origin, dir, 0);

        // striking while standing in water: it comes right back at you
        if (inWater(level, player.position())) {
            level.addFreshEntity(LightningArcEntity.create(level, origin, player.position(), 0.5f));
            player.hurtServer(level, level.damageSources().lightningBolt(), OVERLOAD_DAMAGE);
        }
        return true;
    }

    /** What a ray hits: the first creature along it (end = its middle), else the block, else full range. */
    record RayHit(Vec3 end, @Nullable LivingEntity entity, boolean block) {}

    static RayHit ray(ServerLevel level, Player owner, Vec3 start, Vec3 dir, double range) {
        Vec3 end = start.add(dir.scale(range));
        net.minecraft.world.phys.BlockHitResult block = level.clip(new net.minecraft.world.level.ClipContext(start, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, owner));
        boolean hitBlock = block.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK;
        if (hitBlock) end = block.getLocation();
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(start, end).inflate(1.0),
                e -> e != owner && e.isAlive() && !e.isSpectator())) {
            var hit = e.getBoundingBox().inflate(0.4).clip(start, end);
            if (hit.isPresent() && hit.get().distanceToSqr(start) < best) {
                best = hit.get().distanceToSqr(start);
                target = e;
            }
        }
        if (target != null) return new RayHit(target.position().add(0, target.getBbHeight() / 2, 0), target, false);
        return new RayHit(end, null, hitBlock);
    }

    /**
     * One bolt from {@code origin}: hits the first creature along the ray, jumps on to nearby ones, spreads through
     * water. A firebender in the redirection stance may catch it and send it on ({@code depth} = redirects so far).
     */
    static void bolt(ServerLevel level, ServerPlayer player, Vec3 origin, Vec3 dir, int depth) {
        Vec3 start = origin.add(dir.scale(0.3));
        RayHit ray = ray(level, player, start, dir, LIGHTNING_RANGE);
        LivingEntity target = ray.entity();
        Vec3 end = ray.end();
        if (target instanceof ServerPlayer catcher && LightningAbilities.tryRedirect(catcher, start, dir, depth)) return;

        java.util.Set<LivingEntity> struck = new java.util.HashSet<>();
        level.addFreshEntity(LightningArcEntity.create(level, start, end, 1.0f));
        level.playSound(null, end.x, end.y, end.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 1.5f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.LIGHTNING_IMPACT, end, dir);

        if (target != null) {
            shock(level, target, LIGHTNING_DAMAGE, dir, player, struck);
            // arcs jump on to nearby creatures, weaker each time
            LivingEntity from = target;
            float damage = LIGHTNING_DAMAGE;
            for (int i = 0; i < LIGHTNING_CHAINS; i++) {
                damage *= 0.6f;
                LivingEntity next = nearest(level, from, CHAIN_RANGE, player, struck);
                if (next == null) break;
                Vec3 a = from.position().add(0, from.getBbHeight() / 2, 0), b = next.position().add(0, next.getBbHeight() / 2, 0);
                level.addFreshEntity(LightningArcEntity.create(level, a, b, 0.6f));
                shock(level, next, damage, b.subtract(a).normalize(), player, struck);
                from = next;
            }
        }
        conduct(level, player, end, LIGHTNING_DAMAGE * 0.5f, struck);
    }

    /** Water conducts: everything in the water near {@code end} gets shocked (never the bender who made it). */
    static void conduct(ServerLevel level, Player player, Vec3 end, float damage, java.util.Set<LivingEntity> struck) {
        if (!inWater(level, end)) return;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(end, end).inflate(WATER_RANGE),
                e -> e.isAlive() && !e.isSpectator() && !struck.contains(e) && inWater(level, e.position()))) {
            if (e == player) continue;
            level.addFreshEntity(LightningArcEntity.create(level, end, e.position().add(0, e.getBbHeight() / 2, 0), 0.4f));
            shock(level, e, damage, Vec3.ZERO, player, struck);
        }
    }

    static void shock(ServerLevel level, LivingEntity e, float damage, Vec3 push, Player owner, java.util.Set<LivingEntity> struck) {
        struck.add(e);
        e.invulnerableTime = 0;                                         // chains and splash shouldn't be eaten by i-frames
        if (e.hurtServer(level, level.damageSources().playerAttack(owner), damage)) {
            e.igniteForSeconds(3);
            if (push.lengthSqr() > 0) {
                e.push(push.x * 0.5, 0.25, push.z * 0.5);
                e.hurtMarked = true;
            }
        }
    }

    private static @Nullable LivingEntity nearest(ServerLevel level, LivingEntity from, double range, Player owner, java.util.Set<LivingEntity> struck) {
        LivingEntity best = null;
        double bestDist = range * range;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, from.getBoundingBox().inflate(range),
                e -> e != owner && e.isAlive() && !e.isSpectator() && !struck.contains(e))) {
            double d = e.distanceToSqr(from);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    static boolean inWater(ServerLevel level, Vec3 at) {
        BlockPos pos = BlockPos.containing(at);
        return level.getFluidState(pos).is(FluidTags.WATER) || level.getFluidState(pos.below()).is(FluidTags.WATER)
                && level.getBlockState(pos).isAir();
    }

    static void fizzleLightning(ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 at = player.getEyePosition().add(player.getLookAngle().scale(0.5)).add(0, -0.4, 0);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.4f, 1.8f);
        FxPayload.send(level, FxPayload.Kind.LIGHTNING_FIZZLE, at, Vec3.ZERO);
    }

    /** The charge got away from the bender: it discharges through them. */
    private static void overload(ServerPlayer player) {
        ServerLevel level = player.level();
        Vec3 at = player.position().add(0, 1.0, 0);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 1.0f, 1.6f);
        level.addFreshEntity(LightningArcEntity.create(level, at.add(0, 1.2, 0), player.position(), 0.5f));
        FxPayload.send(level, FxPayload.Kind.LIGHTNING_OVERLOAD, at, Vec3.ZERO);
        player.hurtServer(level, level.damageSources().lightningBolt(), OVERLOAD_DAMAGE);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.6f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.6f);
        Cooldowns.tryUse(player.getUUID(), "fire_lightning", level.getGameTime(), LIGHTNING_COOLDOWN / 2);
    }

    private static void tickLightning(ServerPlayer player, State s) {
        if (s.lightningSince < 0) return;
        ServerLevel level = player.level();
        long held = level.getGameTime() - s.lightningSince;
        if (underwater(player)) {
            lightningCancel(player);
            return;
        }
        if (held > lightningChargeTicks(level) + LIGHTNING_MAX_HOLD) {     // client never struck: it gets away
            lightningCancel(player);
            return;
        }
        if (held % 8 == 0) {
            Vec3 at = player.getEyePosition();
            float pitch = held >= lightningChargeTicks(level) ? 1.9f : 1.2f + 0.7f * held / lightningChargeTicks(level);
            level.playSound(null, at.x, at.y, at.z, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.PLAYERS, 1.2f, pitch);
        }
    }

    /** For tests. */
    public static boolean lightningCharging(Player player) {
        State s = STATES.get(player.getUUID());
        return s != null && s.lightningSince >= 0;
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
                if (s.flameHand != null || s.jets || s.lightningSince >= 0) {
                    s.flameHand = null;
                    s.jets = false;
                    s.lightningSince = -1;
                    sync(player, s);
                }
                continue;
            }
            tickFlame(player, s);
            tickJets(player, s);
            tickLightning(player, s);
        }
    }

    private static void tickFlame(ServerPlayer player, State s) {
        ServerLevel level = player.level();
        if (s.flameHand == null) {
            s.heat = Math.max(0, s.heat - 2);
            return;
        }
        InteractionHand hand = s.flameHand;
        Vec3 origin = flameOrigin(player, hand);
        if (drowned(player, origin)) {
            flameStop(player);
            return;
        }
        s.heat++;
        s.flameTicks++;
        if (s.heat >= FLAME_MAX_HEAT) {
            s.flameHand = null;
            s.overheatedUntil = level.getGameTime() + OVERHEAT_TICKS;
            s.heat = FLAME_MAX_HEAT / 2;
            sync(player, s);
            level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.8f, 0.7f);
            FxPayload.send(level, FxPayload.Kind.OVERHEAT, origin, Vec3.ZERO);
            ServerVr.haptic(player, hand, 0.4f);
            return;
        }
        if (s.flameTicks % 5 == 1) {
            level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.BLAZE_BURN, SoundSource.PLAYERS, 0.7f, 0.8f + level.getRandom().nextFloat() * 0.3f);
            ServerVr.haptic(player, hand, 0.05f);
        }
        if (s.flameTicks % 4 != 1) return;
        Vec3 dir = flameDirection(player, hand).normalize();
        AABB box = new AABB(origin, origin.add(dir.scale(FLAME_RANGE))).inflate(2.5);
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, e -> e != player && e.isAlive() && !e.isSpectator())) {
            if (inCone(origin, dir, e.position().add(0, e.getBbHeight() / 2, 0), e.getBbWidth())) {
                FireballEntity.hurt(level, e, FLAME_DAMAGE, dir.multiply(0.15, 0, 0.15), player);
            }
        }
    }

    /** Is {@code target} (an entity of width {@code width}) inside the flame cone? */
    static boolean inCone(Vec3 origin, Vec3 dir, Vec3 target, double width) {
        Vec3 to = target.subtract(origin);
        double along = to.dot(dir);
        if (along < 0 || along > FLAME_RANGE) return false;
        double dist = to.length();
        if (dist < 1.2) return true;                          // point blank
        // widen the cone by the target's size so big mobs at the edge still catch fire
        double cos = along / dist;
        double sizeSlack = Math.atan2(width / 2, dist);
        return Math.acos(Math.min(1, cos)) <= Math.acos(FLAME_COS) + sizeSlack;
    }

    private static void tickJets(ServerPlayer player, State s) {
        if (s.jets) {
            player.resetFallDistance();
            Vec3 feet = player.position();
            if (s.fuel % 6 == 0) {                                // low roar while jetting (sound only)
                player.level().playSound(null, feet.x, feet.y, feet.z, SoundEvents.BLAZE_BURN, SoundSource.PLAYERS, 0.5f, 0.6f);
            }
            if (--s.fuel <= 0 || underwater(player)) {
                s.jets = false;
                sync(player, s);
                if (s.fuel <= 0) {                                // out of fuel: sputter
                    player.level().playSound(null, feet.x, feet.y, feet.z, SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.5f, 1.3f);
                }
            }
        } else if (player.onGround()) {
            s.fuel = JET_FUEL;
        }
    }

    // ------------------------------------------------------------------------------------------------- misc
    private static void sync(ServerPlayer player, State s) {
        byte flags = 0;
        if (s.flameHand == InteractionHand.MAIN_HAND) flags |= FLAME_MAIN;
        if (s.flameHand == InteractionHand.OFF_HAND) flags |= FLAME_OFF;
        if (s.jets) flags |= JETS;
        if (s.lightningSince >= 0) flags |= LIGHTNING;
        if (flags == 0) player.removeAttached(BendingAttachments.FIRE_STATE);
        else player.setAttached(BendingAttachments.FIRE_STATE, flags);
    }

    public static void clear(UUID player) {
        STATES.remove(player);
        LightningAbilities.clear(player);
    }

    public static void clearAll() {
        STATES.clear();
        LightningAbilities.clearAll();
    }

    /** For tests. */
    public static int fuel(Player player) { State s = STATES.get(player.getUUID()); return s == null ? JET_FUEL : s.fuel; }

    public static int heat(Player player) { State s = STATES.get(player.getUUID()); return s == null ? 0 : s.heat; }

    /** HUD: ticks of flamethrower overheat left (0 = can flame). */
    public static int overheatTicks(Player player) {
        State s = STATES.get(player.getUUID());
        return s == null ? 0 : (int) Math.max(0, s.overheatedUntil - player.level().getGameTime());
    }

    /** HUD: is the flamethrower burning right now? */
    public static boolean flaming(Player player) { State s = STATES.get(player.getUUID()); return s != null && s.flameHand != null; }

    /** HUD: is the player jetting right now? */
    public static boolean jetting(Player player) { State s = STATES.get(player.getUUID()); return s != null && s.jets; }

    /** HUD: ticks the current lightning charge has been gathering, -1 when not charging. */
    public static int lightningHeldTicks(Player player) {
        State s = STATES.get(player.getUUID());
        return s == null || s.lightningSince < 0 ? -1 : (int) (player.level().getGameTime() - s.lightningSince);
    }

    /** Head in water? Checks the block at eye height directly (doesn't depend on the player having ticked). */
    public static boolean underwater(Player player) {
        return player.level().getFluidState(BlockPos.containing(player.getEyePosition())).is(FluidTags.WATER);
    }

    private static boolean isFinite(Vec3 v) { return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z); }
}
