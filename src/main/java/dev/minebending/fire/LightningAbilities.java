package dev.minebending.fire;

import dev.minebending.bending.Cooldowns;
import dev.minebending.network.FxPayload;
import dev.minebending.vr.ServerVr;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The advanced lightning moves, all skill-based (no unlocks), all server-validated:
 * <ul>
 *   <li><b>Redirection</b> (Iroh): a firebender standing in the redirection stance, catching hand facing the
 *       incoming bolt, takes another bender's lightning in through that hand and sends it out of the other one.
 *       The stance only lasts {@link #REDIRECT_WINDOW} ticks and can't be re-entered right away, so it has to be
 *       timed. Facing the wrong way or too late = full damage.</li>
 *   <li><b>Call down</b> (thunderstorm only): spend a full charge to bring a bolt down from the sky onto the spot
 *       the bender points at. Big area damage.</li>
 *   <li><b>Burst</b>: spend a full charge as a controlled discharge: arcs to every creature within
 *       {@link #BURST_RADIUS} blocks (weaker each), never the bender.</li>
 * </ul>
 */
public final class LightningAbilities {
    public static final int REDIRECT_WINDOW = 60;           // the stance holds the channel open for 3 s at most
    public static final int REDIRECT_REST = 20;              // then (or after stopping) 1 s before it can open again
    public static final double REDIRECT_FACING_COS = 0.5;    // catching hand within 60 degrees of the incoming bolt
    public static final int MAX_REDIRECTS = 3;               // bolt ping-pong between two masters ends eventually

    public static final double CALL_RANGE = 48;
    public static final double CALL_HEIGHT = 32;
    public static final double CALL_RADIUS = 3.5;
    public static final float CALL_DAMAGE = 20f;              // at the centre, half at the edge
    public static final int CALL_COOLDOWN = 160;

    public static final double BURST_RADIUS = 5.0;
    public static final float BURST_DAMAGE = 6f;              // each
    public static final int BURST_MAX_TARGETS = 10;

    private static final class Stance {
        InteractionHand catchHand;
        long since;
    }

    private static final Map<UUID, Stance> STANCES = new HashMap<>();

    /** Players treated as standing in a thunderstorm (game tests only; weather is global and tests run in parallel). */
    public static final Set<UUID> TEST_STORM = new HashSet<>();

    private LightningAbilities() {}

    public static boolean stormy(ServerPlayer player) {
        return player.level().isThundering() || TEST_STORM.contains(player.getUUID());
    }

    // ------------------------------------------------------------------------------------------ REDIRECTION
    /** Enter the stance. {@code hand} = the catching hand (desktop: main hand). */
    public static boolean redirectStart(ServerPlayer player, InteractionHand hand) {
        if (!FireBending.canBend(player) || FireBending.lightningCharging(player)) return false;
        long now = player.level().getGameTime();
        if (!Cooldowns.tryUse(player.getUUID(), "fire_redirect", now, REDIRECT_WINDOW + REDIRECT_REST)) return false;
        Stance s = new Stance();
        s.catchHand = hand;
        s.since = now;
        STANCES.put(player.getUUID(), s);
        ServerVr.haptic(player, hand, 0.05f);
        return true;
    }

    public static boolean redirectStop(ServerPlayer player) {
        return STANCES.remove(player.getUUID()) != null;
    }

    /** In the stance and the channel still open? */
    public static boolean inRedirectStance(Player player) {
        Stance s = STANCES.get(player.getUUID());
        return s != null && player.level().getGameTime() - s.since <= REDIRECT_WINDOW;
    }

    /**
     * A bolt from {@code from} travelling along {@code dir} hits {@code catcher}. If they are in the stance, facing it,
     * the bolt goes in through the catching hand and out of the other one, and nobody gets hurt here.
     */
    static boolean tryRedirect(ServerPlayer catcher, Vec3 from, Vec3 dir, int depth) {
        if (depth >= MAX_REDIRECTS || !FireBending.canBend(catcher) || !inRedirectStance(catcher)) return false;
        if (FireBending.lightningCharging(catcher) || FireBending.underwater(catcher)) return false;
        Stance s = STANCES.get(catcher.getUUID());
        InteractionHand in = s.catchHand;
        InteractionHand out = in == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (aim(catcher, in).normalize().dot(dir.scale(-1)) < REDIRECT_FACING_COS) return false;   // caught it wrong
        STANCES.remove(catcher.getUUID());

        ServerLevel level = catcher.level();
        Vec3 inAt = FireBending.flameOrigin(catcher, in), outAt = FireBending.flameOrigin(catcher, out);
        Vec3 chest = catcher.position().add(0, catcher.getBbHeight() * 0.6, 0);
        level.addFreshEntity(LightningArcEntity.create(level, from, inAt, 1.0f));      // the incoming bolt, stopped at the hand
        level.addFreshEntity(LightningArcEntity.create(level, inAt, chest, 0.45f));    // through the body...
        level.addFreshEntity(LightningArcEntity.create(level, chest, outAt, 0.45f));   // ...and out the other arm
        level.playSound(null, chest.x, chest.y, chest.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 1.2f, 1.7f);
        ServerVr.haptic(catcher, in, 0.3f);
        ServerVr.haptic(catcher, out, 0.5f);
        FireBending.bolt(level, catcher, outAt, aim(catcher, out).normalize(), depth + 1);
        return true;
    }

    /** VR: where that hand points. Desktop: where the player looks (catch and send back along the crosshair). */
    private static Vec3 aim(Player player, InteractionHand hand) {
        return ServerVr.isVrPlayer(player) ? ServerVr.handDirection(player, hand) : player.getLookAngle();
    }

    // -------------------------------------------------------------------------------------------- CALL DOWN
    public static boolean callDown(ServerPlayer player, InteractionHand hand, Vec3 origin, Vec3 direction) {
        if (!isFinite(origin) || !isFinite(direction) || direction.lengthSqr() < 1e-6) return false;
        if (!FireBending.lightningCharging(player)) return false;
        boolean storm = stormy(player);
        if (!FireBending.takeCharge(player)) return false;
        if (!storm) {                                   // no storm to draw on: the charge just fizzles
            FireBending.fizzleLightning(player);
            return false;
        }
        ServerLevel level = player.level();
        origin = FireBending.clampOrigin(player, origin);
        Vec3 dir = direction.normalize();
        Cooldowns.tryUse(player.getUUID(), "fire_lightning", level.getGameTime(), CALL_COOLDOWN);

        FireBending.RayHit ray = FireBending.ray(level, player, origin.add(dir.scale(0.3)), dir, CALL_RANGE);
        Vec3 spot;
        if (ray.entity() != null) spot = ray.entity().position();
        else if (ray.block()) spot = ray.end();
        else {                                          // pointed at the sky/far away: the ground below that point
            Vec3 e = ray.end();
            spot = new Vec3(e.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(e.x), Mth.floor(e.z)), e.z);
        }

        RandomSource r = level.getRandom();
        Vec3 sky = spot.add((r.nextDouble() - 0.5) * 6, CALL_HEIGHT, (r.nextDouble() - 0.5) * 6);
        level.addFreshEntity(LightningArcEntity.create(level, sky, spot, 2.4f));
        level.addFreshEntity(LightningArcEntity.create(level, sky.add(0, -4, 0), spot.add((r.nextDouble() - 0.5) * 3, 0, (r.nextDouble() - 0.5) * 3), 1.0f));
        level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 4.0f, 0.9f);
        level.playSound(null, spot.x, spot.y, spot.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 2.0f, 0.8f);
        level.playSound(null, origin.x, origin.y, origin.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.8f, 1.6f);
        FxPayload.send(level, FxPayload.Kind.LIGHTNING_IMPACT, spot.add(0, 0.3, 0), new Vec3(0, -1, 0));
        ServerVr.haptic(player, hand, 0.6f);

        Set<LivingEntity> struck = new HashSet<>();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, new AABB(spot, spot).inflate(CALL_RADIUS, 3, CALL_RADIUS),
                e -> e != player && e.isAlive() && !e.isSpectator())) {
            Vec3 mid = e.position().add(0, e.getBbHeight() / 2, 0);
            double dist = e.position().subtract(spot).multiply(1, 0.5, 1).length();
            if (dist > CALL_RADIUS) continue;
            if (dist > 1.2) level.addFreshEntity(LightningArcEntity.create(level, spot.add(0, 0.2, 0), mid, 0.5f));
            Vec3 away = e.position().subtract(spot).multiply(1, 0, 1);
            Vec3 push = away.lengthSqr() > 1e-4 ? away.normalize().scale(1.4) : Vec3.ZERO;
            FireBending.shock(level, e, (float) (CALL_DAMAGE * (1 - 0.5 * dist / CALL_RADIUS)), push, player, struck);
        }
        FireBending.conduct(level, player, spot, CALL_DAMAGE * 0.4f, struck);
        return true;
    }

    // ------------------------------------------------------------------------------------------------ BURST
    public static boolean burst(ServerPlayer player) {
        if (!FireBending.lightningCharging(player)) return false;
        if (!FireBending.takeCharge(player)) return false;
        ServerLevel level = player.level();
        Cooldowns.tryUse(player.getUUID(), "fire_lightning", level.getGameTime(), FireBending.LIGHTNING_COOLDOWN);
        Vec3 c = player.position().add(0, 1.0, 0);

        List<LivingEntity> targets = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,
                new AABB(c, c).inflate(BURST_RADIUS),
                e -> e != player && e.isAlive() && !e.isSpectator() && e.distanceToSqr(c) <= BURST_RADIUS * BURST_RADIUS
                        && player.hasLineOfSight(e)));
        targets.sort(Comparator.comparingDouble(e -> e.distanceToSqr(c)));
        Set<LivingEntity> struck = new HashSet<>();
        for (LivingEntity e : targets.subList(0, Math.min(BURST_MAX_TARGETS, targets.size()))) {
            Vec3 mid = e.position().add(0, e.getBbHeight() / 2, 0);
            level.addFreshEntity(LightningArcEntity.create(level, c, mid, 0.6f));
            FireBending.shock(level, e, BURST_DAMAGE, mid.subtract(c).normalize(), player, struck);
            FxPayload.send(level, FxPayload.Kind.LIGHTNING_FIZZLE, mid, Vec3.ZERO);
        }
        // a few arcs crackle into the ground all around, hit or not
        RandomSource r = level.getRandom();
        for (int i = 0; i < 5; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = 1.5 + r.nextDouble() * (BURST_RADIUS - 1.5);
            Vec3 ground = player.position().add(Math.cos(a) * d, 0.05, Math.sin(a) * d);
            level.addFreshEntity(LightningArcEntity.create(level, c, ground, 0.4f));
        }
        level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 1.4f, 1.4f);
        level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 0.8f, 2.0f);
        FireBending.conduct(level, player, player.position(), BURST_DAMAGE * 0.5f, struck);
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.4f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.4f);
        return true;
    }

    // ------------------------------------------------------------------------------------------------- misc
    public static void clear(UUID player) {
        STANCES.remove(player);
        TEST_STORM.remove(player);
    }

    public static void clearAll() {
        STANCES.clear();
        TEST_STORM.clear();
    }

    private static boolean isFinite(Vec3 v) { return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z); }
}
