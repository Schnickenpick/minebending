package dev.minebending.air;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Cooldowns;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireballEntity;
import dev.minebending.network.FxPayload;
import dev.minebending.vr.ServerVr;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side airbending. Blast and jump are one-shot; the shield and the tornado are channelled (start/stop from the
 * client, the server runs them every tick and cuts them off when the shared air stamina runs out).
 *
 * <p>Air pushes entities and projectiles around but never touches blocks.
 */
public final class AirBending {
    public static final double BLAST_RANGE = 7.0;
    private static final double BLAST_COS = Math.cos(Math.toRadians(30));
    public static final int BLAST_COOLDOWN = 12;         // per hand
    private static final double BLAST_PUSH = 1.7;

    public static final int JUMP_COOLDOWN = 12;
    public static final int JUMP_CHARGES = 2;            // jump + one more in mid-air, refills on landing
    public static final double JUMP_UP = 1.05;           // ~5 blocks high
    public static final double JUMP_FORWARD = 0.9;
    public static final int FALL_GUARD_TICKS = 120;      // no fall damage until you land (at most 6 s)

    public static final double SHIELD_RADIUS = 3.0;      // entities inside get pushed out
    public static final double SHIELD_DEFLECT_RADIUS = 4.0;
    public static final int SHIELD_MAX_STAMINA = 100;    // 5 s of shield
    public static final int EXHAUSTED_TICKS = 60;

    public static final double TORNADO_RADIUS = 2.8;
    public static final double TORNADO_HEIGHT = 6.0;
    public static final double TORNADO_LIFT = 3.5;       // caught mobs float about this high
    public static final double TORNADO_SPEED = 0.25;     // max blocks/tick towards where you look
    public static final double TORNADO_START_DISTANCE = 3.5;
    public static final double TORNADO_MIN_DISTANCE = 3.0;  // never closer to you than this
    public static final double TORNADO_REACH = 20.0;     // follows your gaze up to this far
    public static final int TORNADO_DRAIN_EVERY = 2;     // 1 air stamina per 2 ticks: 10 s from full
    public static final int TORNADO_MIN_STAMINA = 10;    // needed to start one
    public static final int TORNADO_COOLDOWN = 40;       // after it ends
    public static final int TORNADO_FX_EVERY = 4;        // position updates for the clients' particles

    /** Synced state bits (see {@link BendingAttachments#AIR_STATE}): what other clients should draw. */
    public static final byte SHIELD = 1;
    public static final byte TORNADO = 2;                // channelling a tornado

    private static final double MAX_ORIGIN_OFFSET = 3.0;

    private static final class State {
        boolean shield;
        int stamina = SHIELD_MAX_STAMINA;
        long exhaustedUntil;
        int shieldTicks;
        int jumps = JUMP_CHARGES;
        long lastJump = Long.MIN_VALUE / 2;
        int fallGuard;
    }

    private static final class Tornado {
        final ServerLevel level;
        final UUID owner;
        Vec3 velocity = Vec3.ZERO;
        Vec3 pos;
        int age;

        Tornado(ServerLevel level, UUID owner, Vec3 pos) {
            this.level = level;
            this.owner = owner;
            this.pos = pos;
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static final Map<UUID, Tornado> TORNADOES = new HashMap<>();     // one per bender, while channelling

    private AirBending() {}

    public static boolean canBend(Player player) {
        return BendingAttachments.is(player, Element.AIR) && player.isAlive() && !player.isSpectator();
    }

    private static State state(Player player) { return STATES.computeIfAbsent(player.getUUID(), u -> new State()); }

    // ------------------------------------------------------------------------------------------------ BLAST
    /** A gust cone: knocks entities back, blows out fire, sends projectiles flying the way you pushed. No damage. */
    public static boolean blast(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!canBend(player) || !isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return false;
        if (origin.distanceTo(player.getEyePosition()) > MAX_ORIGIN_OFFSET) origin = player.getEyePosition();
        Vec3 dir = direction.normalize();
        ServerLevel level = player.level();
        String key = hand == InteractionHand.MAIN_HAND ? "air_blast_main" : "air_blast_off";
        if (!Cooldowns.tryUse(player.getUUID(), key, level.getGameTime(), BLAST_COOLDOWN)) return false;

        final Vec3 from = origin;
        AABB box = new AABB(from, from.add(dir.scale(BLAST_RANGE))).inflate(3);
        for (Entity e : level.getEntities(player, box, e -> e.isAlive() && !e.isSpectator())) {
            Vec3 center = e.position().add(0, e.getBbHeight() / 2, 0);
            if (!inCone(from, dir, center, e.getBbWidth()) || !clearPath(level, player, from, center)) continue;
            if (isProjectile(e)) {
                double speed = Math.max(e.getDeltaMovement().length(), 1.0);
                redirect(e, dir.scale(speed), player);
            } else if (e instanceof LivingEntity living) {
                double along = center.subtract(from).dot(dir);
                double strength = 1.0 - along / BLAST_RANGE * 0.5;      // 100 % up close, 50 % at max range
                Vec3 push = dir.scale(BLAST_PUSH * strength);
                living.push(push.x, Math.max(0, push.y) + 0.35, push.z);
                living.hurtMarked = true;
                living.clearFire();
            }
        }
        level.playSound(null, from.x, from.y, from.z, SoundEvents.WIND_CHARGE_BURST, SoundSource.PLAYERS, 0.8f, 1.1f + level.getRandom().nextFloat() * 0.2f);
        level.playSound(null, from.x, from.y, from.z, SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.7f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.AIR_BLAST, from, dir);
        ServerVr.haptic(player, hand, 0.1f);
        return true;
    }

    /** Is {@code target} (an entity of width {@code width}) inside the blast cone? */
    static boolean inCone(Vec3 origin, Vec3 dir, Vec3 target, double width) {
        Vec3 to = target.subtract(origin);
        double along = to.dot(dir);
        if (along < 0 || along > BLAST_RANGE) return false;
        double dist = to.length();
        if (dist < 1.2) return true;                          // point blank
        double cos = along / dist;
        double sizeSlack = Math.atan2(width / 2, dist);
        return Math.acos(Math.min(1, cos)) <= Math.acos(BLAST_COS) + sizeSlack;
    }

    /** Air doesn't go through walls. */
    private static boolean clearPath(ServerLevel level, Entity source, Vec3 from, Vec3 to) {
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
        return hit.getType() != HitResult.Type.BLOCK;
    }

    static boolean isProjectile(Entity e) { return e instanceof Projectile || e instanceof FireballEntity; }

    /** Send a projectile (arrow, wind charge, ghast fireball, our fire blasts...) off with a new velocity. */
    private static void redirect(Entity e, Vec3 velocity, ServerPlayer by) {
        if (e instanceof Projectile p) {
            // the deflector becomes the owner: deflected arrows hurt whoever shot them
            p.deflect((proj, deflector, random) -> {
                proj.setDeltaMovement(velocity);
                proj.needsSync = true;
            }, by, EntityReference.<Entity>of(by), false);
        } else {
            e.setDeltaMovement(velocity);
        }
        e.hurtMarked = true;
    }

    // ------------------------------------------------------------------------------------------------- JUMP
    /**
     * Launch the player up and the way they're looking. Server-authoritative: the motion reaches the client like
     * knockback (hurtMarked). Two jumps before landing; no fall damage until you land.
     */
    public static boolean jump(ServerPlayer player, Vec3 direction) {
        if (!canBend(player) || !isFinite(direction)) return false;
        ServerLevel level = player.level();
        long now = level.getGameTime();
        State s = state(player);
        if (s.jumps <= 0) return false;
        if (!Cooldowns.tryUse(player.getUUID(), "air_jump", now, JUMP_COOLDOWN)) return false;
        s.jumps--;
        s.lastJump = now;
        s.fallGuard = FALL_GUARD_TICKS;

        Vec3 flat = new Vec3(direction.x, 0, direction.z);
        if (flat.lengthSqr() < 1e-4) flat = player.getLookAngle().multiply(1, 0, 1);
        flat = flat.lengthSqr() > 1e-4 ? flat.normalize() : Vec3.ZERO;
        player.setDeltaMovement(flat.x * JUMP_FORWARD, JUMP_UP, flat.z * JUMP_FORWARD);
        player.hurtMarked = true;
        player.resetFallDistance();

        Vec3 feet = player.position();
        level.playSound(null, feet.x, feet.y, feet.z, SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 1.0f, 1.0f);
        level.playSound(null, feet.x, feet.y, feet.z, SoundEvents.WIND_CHARGE_BURST, SoundSource.PLAYERS, 0.6f, 0.8f);
        FxPayload.send(level, FxPayload.Kind.AIR_JUMP, feet, flat);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.15f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.15f);
        return true;
    }

    // ----------------------------------------------------------------------------------------------- SHIELD
    public static boolean shieldStart(ServerPlayer player) {
        if (!canBend(player)) return false;
        State s = state(player);
        if (player.level().getGameTime() < s.exhaustedUntil || s.stamina <= 0) return false;
        if (TORNADOES.containsKey(player.getUUID())) return false;     // both hands are busy stirring
        if (!s.shield) s.shieldTicks = 0;
        s.shield = true;
        sync(player, s);
        Vec3 c = shieldCenter(player);
        player.level().playSound(null, c.x, c.y, c.z, SoundEvents.BREEZE_INHALE, SoundSource.PLAYERS, 0.8f, 1.2f);
        return true;
    }

    public static boolean shieldStop(ServerPlayer player) {
        State s = STATES.get(player.getUUID());
        if (s == null || !s.shield) return false;
        s.shield = false;
        sync(player, s);
        return true;
    }

    public static Vec3 shieldCenter(Player player) { return player.position().add(0, player.getBbHeight() / 2, 0); }

    // ---------------------------------------------------------------------------------------------- TORNADO
    /**
     * Start channelling a tornado: a whirlwind spawns in front of the player and, while they keep stirring, follows
     * where they look (lifting and spinning mobs). Ends with {@link #tornadoStop}, when the air stamina runs out, or
     * when the bender can't bend any more; at the end the caught mobs are flung out.
     */
    public static boolean tornado(ServerPlayer player, Vec3 direction) {
        if (!canBend(player) || !isFinite(direction)) return false;
        ServerLevel level = player.level();
        long now = level.getGameTime();
        State s = state(player);
        if (TORNADOES.containsKey(player.getUUID()) || now < s.exhaustedUntil || s.stamina < TORNADO_MIN_STAMINA) return false;
        if (!Cooldowns.ready(player.getUUID(), "air_tornado", now)) return false;
        if (s.shield) {
            s.shield = false;                   // the hands leave the shield to stir
        }

        Vec3 flat = new Vec3(direction.x, 0, direction.z);
        if (flat.lengthSqr() < 1e-4) flat = player.getLookAngle().multiply(1, 0, 1);
        flat = flat.lengthSqr() > 1e-4 ? flat.normalize() : new Vec3(0, 0, 1);
        Vec3 start = onGround(level, player, player.position().add(flat.scale(TORNADO_START_DISTANCE)), 6);

        Tornado t = new Tornado(level, player.getUUID(), start);
        TORNADOES.put(player.getUUID(), t);
        sync(player, s);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 1.0f, 0.6f);
        level.playSound(null, start.x, start.y, start.z, SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 1.0f, 0.8f);
        FxPayload.send(level, FxPayload.Kind.TORNADO, start, Vec3.ZERO);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.25f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.25f);
        return true;
    }

    /** Stop channelling: the tornado flings what it holds and dies down. */
    public static boolean tornadoStop(ServerPlayer player) {
        Tornado t = TORNADOES.get(player.getUUID());
        if (t == null) return false;
        endTornado(t, player);
        return true;
    }

    /** Where the tornado heads: the ground point the bender looks at (or their gaze direction), within reach. */
    static Vec3 tornadoTarget(ServerPlayer owner) {
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        Vec3 flatLook = new Vec3(look.x, 0, look.z);
        flatLook = flatLook.lengthSqr() > 1e-4 ? flatLook.normalize() : new Vec3(0, 0, 1);
        Vec3 target = owner.position().add(flatLook.scale(TORNADO_REACH));
        if (look.y < -0.05) {                    // looking down: the spot on the ground you look at
            BlockHitResult hit = owner.level().clip(new ClipContext(eye, eye.add(look.scale(TORNADO_REACH * 1.5)),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
            if (hit.getType() == HitResult.Type.BLOCK) target = hit.getLocation();
        }
        Vec3 rel = new Vec3(target.x - owner.getX(), 0, target.z - owner.getZ());
        double d = rel.length();
        if (d < TORNADO_MIN_DISTANCE) rel = flatLook.scale(TORNADO_MIN_DISTANCE);
        else if (d > TORNADO_REACH) rel = rel.scale(TORNADO_REACH / d);
        return new Vec3(owner.getX() + rel.x, owner.getY(), owner.getZ() + rel.z);
    }

    /** Stand on the ground if there is some near below (a tornado cast mid-jump still touches down; it climbs steps). */
    private static Vec3 onGround(ServerLevel level, Entity source, Vec3 at, double depth) {
        BlockHitResult ground = level.clip(new ClipContext(at.add(0, 1.5, 0), at.add(0, -depth, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
        return ground.getType() == HitResult.Type.BLOCK ? new Vec3(at.x, ground.getLocation().y, at.z) : at;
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
                continue;                       // a tornado without its bender ends in tickTornadoes
            }
            tickShield(player, s);
            tickJump(player, s);
        }
        tickTornadoes(server);
    }

    private static void tickJump(ServerPlayer player, State s) {
        long now = player.level().getGameTime();
        boolean landed = player.onGround() && now - s.lastJump > 10;
        if (landed) {
            s.jumps = JUMP_CHARGES;
            s.fallGuard = 0;
        }
        if (s.fallGuard > 0) {
            s.fallGuard--;
            player.resetFallDistance();
        }
    }

    private static void tickShield(ServerPlayer player, State s) {
        ServerLevel level = player.level();
        if (!s.shield) {
            if (!TORNADOES.containsKey(player.getUUID())) s.stamina = Math.min(SHIELD_MAX_STAMINA, s.stamina + 1);
            return;
        }
        Vec3 c = shieldCenter(player);
        if (--s.stamina <= 0) {
            s.shield = false;
            s.stamina = 0;
            s.exhaustedUntil = level.getGameTime() + EXHAUSTED_TICKS;
            sync(player, s);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.BREEZE_DEATH, SoundSource.PLAYERS, 0.5f, 1.6f);
            FxPayload.send(level, FxPayload.Kind.AIR_EXHAUSTED, c, Vec3.ZERO);
            ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.3f);
            ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.3f);
            return;
        }
        s.shieldTicks++;
        if (s.shieldTicks % 20 == 1) {
            level.playSound(null, c.x, c.y, c.z, SoundEvents.BREEZE_IDLE_AIR, SoundSource.PLAYERS, 0.7f, 1.3f);
        }
        player.resetFallDistance();                            // the air cushion also breaks your fall

        for (Entity e : level.getEntities(player, new AABB(c, c).inflate(SHIELD_DEFLECT_RADIUS + 3.5),
                e -> e.isAlive() && !e.isSpectator())) {
            Vec3 ec = e.position().add(0, e.getBbHeight() / 2, 0);
            Vec3 away = ec.subtract(c);
            double d = away.length();
            if (d < 1e-3) continue;
            Vec3 n = away.scale(1 / d);
            if (isProjectile(e)) {
                Vec3 v = e.getDeltaMovement();
                double speed = v.length();
                // catch it if it gets inside the sphere before the next check
                if (speed < 0.1 || d > SHIELD_DEFLECT_RADIUS + speed) continue;
                double into = v.dot(n);
                if (into >= 0) continue;                       // flying away already (e.g. your own shots)
                redirect(e, v.subtract(n.scale(2 * into)), player);
                level.playSound(null, ec.x, ec.y, ec.z, SoundEvents.BREEZE_DEFLECT, SoundSource.PLAYERS, 0.9f, 1.0f);
                FxPayload.send(level, FxPayload.Kind.AIR_DEFLECT, ec, n);
                ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.05f);
                ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.05f);
            } else if (e instanceof LivingEntity living && d <= SHIELD_RADIUS) {
                Vec3 flat = new Vec3(away.x, 0, away.z);
                Vec3 out = flat.lengthSqr() > 1e-4 ? flat.normalize() : player.getLookAngle().multiply(1, 0, 1);
                double strength = 0.2 + 0.3 * (1 - d / SHIELD_RADIUS);
                living.push(out.x * strength, 0.06, out.z * strength);
                living.hurtMarked = true;
            }
        }
    }

    private static void tickTornadoes(MinecraftServer server) {
        for (Tornado t : List.copyOf(TORNADOES.values())) {
            ServerPlayer owner = server.getPlayerList().getPlayer(t.owner);
            if (owner == null || !canBend(owner) || owner.level() != t.level) {
                endTornado(t, owner);
                continue;
            }
            State s = state(owner);
            t.age++;
            if (t.age % TORNADO_DRAIN_EVERY == 0 && --s.stamina <= 0) {
                s.stamina = 0;
                s.exhaustedUntil = t.level.getGameTime() + EXHAUSTED_TICKS;
                Vec3 c = shieldCenter(owner);
                t.level.playSound(null, c.x, c.y, c.z, SoundEvents.BREEZE_DEATH, SoundSource.PLAYERS, 0.5f, 1.6f);
                FxPayload.send(t.level, FxPayload.Kind.AIR_EXHAUSTED, c, Vec3.ZERO);
                endTornado(t, owner);
                continue;
            }

            // follow the bender's gaze: steer smoothly towards the target, slow down when close
            Vec3 target = tornadoTarget(owner);
            Vec3 to = new Vec3(target.x - t.pos.x, 0, target.z - t.pos.z);
            double dist = to.length();
            Vec3 desired = dist > 1e-3 ? to.scale(Math.min(TORNADO_SPEED, dist * 0.15) / dist) : Vec3.ZERO;
            t.velocity = t.velocity.scale(0.8).add(desired.scale(0.2));
            t.pos = onGround(t.level, owner, t.pos.add(t.velocity), 4);

            spin(t, false);
            if (t.age % 20 == 0) {
                t.level.playSound(null, t.pos.x, t.pos.y + 1, t.pos.z, SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, 0.9f, 0.7f);
            }
            if (t.age % 10 == 0) {           // the wind tugs at the hands while stirring
                ServerVr.haptic(owner, InteractionHand.MAIN_HAND, 0.03f);
                ServerVr.haptic(owner, InteractionHand.OFF_HAND, 0.03f);
            }
            if (t.age % TORNADO_FX_EVERY == 0) FxPayload.send(t.level, FxPayload.Kind.TORNADO, t.pos, t.velocity);
        }
    }

    /** Lift and spin everything caught in the funnel; {@code fling}: throw them out (the tornado ends). */
    private static void spin(Tornado t, boolean fling) {
        AABB box = new AABB(t.pos.x - TORNADO_RADIUS, t.pos.y - 1.5, t.pos.z - TORNADO_RADIUS,
                t.pos.x + TORNADO_RADIUS, t.pos.y + TORNADO_HEIGHT, t.pos.z + TORNADO_RADIUS);
        for (LivingEntity e : t.level.getEntitiesOfClass(LivingEntity.class, box,
                e -> e.isAlive() && !e.isSpectator() && !e.getUUID().equals(t.owner))) {
            Vec3 rel = new Vec3(e.getX() - t.pos.x, 0, e.getZ() - t.pos.z);
            double d = rel.length();
            if (d > TORNADO_RADIUS) continue;
            Vec3 radial = d > 0.05 ? rel.scale(1 / d) : new Vec3(1, 0, 0);
            Vec3 tangent = new Vec3(-radial.z, 0, radial.x);
            if (fling) {
                // out of the funnel, spinning off sideways
                Vec3 out = radial.scale(1.2).add(tangent.scale(0.5));
                e.setDeltaMovement(out.x, 0.55, out.z);
            } else {
                double height = e.getY() - t.pos.y;
                double vy = clamp((TORNADO_LIFT - height) * 0.25, -0.15, 0.4);
                double inward = clamp((d - 1.0) * 0.25, -0.1, 0.3);   // hold them on a ~1 block circle
                Vec3 h = tangent.scale(0.45).subtract(radial.scale(inward)).add(t.velocity);
                e.setDeltaMovement(h.x, vy, h.z);
                e.resetFallDistance();
            }
            e.hurtMarked = true;
        }
    }

    private static void endTornado(Tornado t, @org.jspecify.annotations.Nullable ServerPlayer owner) {
        TORNADOES.remove(t.owner);
        spin(t, true);
        t.level.playSound(null, t.pos.x, t.pos.y + 1, t.pos.z, SoundEvents.BREEZE_SHOOT, SoundSource.PLAYERS, 0.8f, 0.5f);
        FxPayload.send(t.level, FxPayload.Kind.TORNADO_END, t.pos, t.velocity);
        Cooldowns.tryUse(t.owner, "air_tornado", t.level.getGameTime(), TORNADO_COOLDOWN);
        if (owner != null) {
            State s = STATES.get(t.owner);
            if (s != null) sync(owner, s);
        }
    }

    // ------------------------------------------------------------------------------------------------- misc
    private static void sync(ServerPlayer player, State s) {
        byte flags = 0;
        if (s.shield) flags |= SHIELD;
        if (TORNADOES.containsKey(player.getUUID())) flags |= TORNADO;
        if (flags == 0) player.removeAttached(BendingAttachments.AIR_STATE);
        else player.setAttached(BendingAttachments.AIR_STATE, flags);
    }

    public static void clear(UUID player) {
        STATES.remove(player);
        TORNADOES.remove(player);
    }

    public static void clearAll() {
        STATES.clear();
        TORNADOES.clear();
    }

    /** For tests. */
    public static int stamina(Player player) { State s = STATES.get(player.getUUID()); return s == null ? SHIELD_MAX_STAMINA : s.stamina; }

    public static int activeTornadoes() { return TORNADOES.size(); }

    /** HUD: air jumps left before landing. */
    public static int jumps(Player player) { State s = STATES.get(player.getUUID()); return s == null ? JUMP_CHARGES : s.jumps; }

    /** HUD: is the shield up / ticks of exhaustion left after it ran out. */
    public static boolean shielding(Player player) { State s = STATES.get(player.getUUID()); return s != null && s.shield; }

    public static int exhaustedTicks(Player player) {
        State s = STATES.get(player.getUUID());
        return s == null ? 0 : (int) Math.max(0, s.exhaustedUntil - player.level().getGameTime());
    }

    /** For tests: where the player's tornado is, or null. */
    public static @org.jspecify.annotations.Nullable Vec3 tornadoPosition(Player player) {
        Tornado t = TORNADOES.get(player.getUUID());
        return t == null ? null : t.pos;
    }

    private static double clamp(double v, double min, double max) { return Math.max(min, Math.min(max, v)); }

    private static boolean isFinite(Vec3 v) { return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z); }
}
