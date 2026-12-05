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

    /** Synced state bits (see {@link BendingAttachments#FIRE_STATE}): what other clients should draw. */
    public static final byte FLAME_MAIN = 1, FLAME_OFF = 2, JETS = 4;

    private static final double MAX_ORIGIN_OFFSET = 3.0;

    private static final class State {
        @Nullable InteractionHand flameHand;
        int heat;
        long overheatedUntil;
        boolean jets;
        int fuel = JET_FUEL;
        int flameTicks;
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
                if (s.flameHand != null || s.jets) {
                    s.flameHand = null;
                    s.jets = false;
                    sync(player, s);
                }
                continue;
            }
            tickFlame(player, s);
            tickJets(player, s);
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
            if (--s.fuel <= 0 || underwater(player)) {
                s.jets = false;
                sync(player, s);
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
        if (flags == 0) player.removeAttached(BendingAttachments.FIRE_STATE);
        else player.setAttached(BendingAttachments.FIRE_STATE, flags);
    }

    public static void clear(UUID player) { STATES.remove(player); }

    public static void clearAll() { STATES.clear(); }

    /** For tests. */
    public static int fuel(Player player) { State s = STATES.get(player.getUUID()); return s == null ? JET_FUEL : s.fuel; }

    public static int heat(Player player) { State s = STATES.get(player.getUUID()); return s == null ? 0 : s.heat; }

    /** Head in water? Checks the block at eye height directly (doesn't depend on the player having ticked). */
    public static boolean underwater(Player player) {
        return player.level().getFluidState(BlockPos.containing(player.getEyePosition())).is(FluidTags.WATER);
    }

    private static boolean isFinite(Vec3 v) { return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z); }
}
