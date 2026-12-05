package dev.minebending.client.fx;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.network.FxPayload;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * All airbending visuals, generated on the client from tiny state (a synced byte per player, one-shot packets). Same
 * rules as {@link FireFx}: vanilla particles only (clouds, gusts, white smoke), a few dozen per tick at most, so it
 * stays cheap in VR on a weak GPU and follows the player's "Particles" setting.
 */
public final class AirFx {
    private static final double VISIBLE_RANGE = 64;

    /** Multi-tick effects (a rolling gust). */
    private interface Anim { boolean tick(ClientLevel level, RandomSource r); }

    private static final List<Anim> ANIMS = new ArrayList<>();
    private static final List<TornadoAnim> TORNADOES = new ArrayList<>();

    private AirFx() {}

    // ---------------------------------------------------------------------------------------------- per tick
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            ANIMS.clear();
            TORNADOES.clear();
            return;
        }
        RandomSource r = level.getRandom();
        Vec3 cam = mc.player.position();
        long time = level.getGameTime();
        for (Player p : level.players()) {
            if (p.distanceToSqr(cam) > VISIBLE_RANGE * VISIBLE_RANGE) continue;
            if ((BendingAttachments.airState(p) & AirBending.SHIELD) != 0) shield(level, r, p, time);
            if (p.isFallFlying() && BendingAttachments.is(p, dev.minebending.bending.Element.AIR)
                    && dev.minebending.air.Glider.holdsGlider(p)) gliderTrail(level, r, p);
        }
        Iterator<Anim> it = ANIMS.iterator();
        while (it.hasNext()) if (!it.next().tick(level, r)) it.remove();
        Iterator<TornadoAnim> tit = TORNADOES.iterator();
        while (tit.hasNext()) if (!tit.next().tick(level, r)) tit.remove();
    }

    /** Airbenders ride the wind: a couple of wisps stream off the glider. */
    private static void gliderTrail(ClientLevel level, RandomSource r, Player p) {
        if (r.nextInt(2) != 0) return;
        Vec3 back = p.getDeltaMovement().scale(-0.3);
        Vec3 side = new Vec3(-p.getLookAngle().z, 0, p.getLookAngle().x).normalize().scale(0.9 * (r.nextBoolean() ? 1 : -1));
        Vec3 pos = p.position().add(0, p.getBbHeight() * 0.6, 0).add(side);
        add(level, ParticleTypes.CLOUD, pos, back.add(spread(r, 0.02)));
    }

    /** Three tilted rings of wind spinning around the player, plus a few wisps on the sphere. */
    private static void shield(ClientLevel level, RandomSource r, Player p, long time) {
        Vec3 c = AirBending.shieldCenter(p);
        double radius = 1.9;
        for (int k = 0; k < 3; k++) {
            double tilt = 0.45 + k * 0.5;
            double yaw = k * 2.1 + time * 0.05;
            for (int i = 0; i < 2; i++) {
                double a = time * 0.45 * (k == 1 ? -1 : 1) + k * 2.09 + i * Math.PI;
                Vec3 local = new Vec3(Math.cos(a), 0, Math.sin(a));
                Vec3 tangent = new Vec3(-Math.sin(a), 0, Math.cos(a)).scale(k == 1 ? -1 : 1);
                Vec3 pos = c.add(rotate(local, tilt, yaw).scale(radius));
                Vec3 v = rotate(tangent, tilt, yaw).scale(0.12);
                add(level, i == 0 && (time & 3) == 0 ? ParticleTypes.SMALL_GUST : ParticleTypes.CLOUD, pos, v);
            }
        }
        if (r.nextInt(2) == 0) {
            Vec3 pos = c.add(randomUnit(r).scale(radius));
            add(level, ParticleTypes.WHITE_SMOKE, pos, Vec3.ZERO);
        }
    }

    /** A soft swirl around a VR hand while its grip is held (shows "air is ready"). */
    public static void palm(ClientLevel level, Vec3 handPos) {
        RandomSource r = level.getRandom();
        if (r.nextInt(3) != 0) return;
        double a = r.nextDouble() * Math.PI * 2;
        Vec3 pos = handPos.add(Math.cos(a) * 0.1, jitter(r, 0.04), Math.sin(a) * 0.1);
        add(level, ParticleTypes.WHITE_SMOKE, pos, new Vec3(-Math.sin(a) * 0.02, 0.01, Math.cos(a) * 0.02));
    }

    // ------------------------------------------------------------------------------------------- one-shots
    /** Plays the air kinds of {@link FxPayload}; ignores everything else. */
    public static void play(FxPayload fx) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        RandomSource r = level.getRandom();
        Vec3 at = fx.pos();
        switch (fx.kind()) {
            case AIR_BLAST -> blast(level, r, at, fx.dir());
            case AIR_JUMP -> jump(level, r, at);
            case TORNADO -> tornado(at, fx.dir());
            case TORNADO_END -> {
                tornadoEnd(at);
                for (int i = 0; i < 20; i++) {
                    double a = r.nextDouble() * Math.PI * 2;
                    Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
                    add(level, ParticleTypes.CLOUD, at.add(out.scale(0.8)).add(0, r.nextDouble() * 4, 0), out.scale(0.35).add(0, 0.05, 0));
                }
                add(level, ParticleTypes.GUST, at.add(0, 1.5, 0), Vec3.ZERO);
            }
            case AIR_DEFLECT -> {
                add(level, ParticleTypes.SMALL_GUST, at, Vec3.ZERO);
                for (int i = 0; i < 6; i++) add(level, ParticleTypes.CLOUD, at, fx.dir().scale(0.15).add(spread(r, 0.08)));
            }
            case AIR_EXHAUSTED -> {
                for (int i = 0; i < 12; i++) add(level, ParticleTypes.POOF, at.add(randomUnit(r).scale(1.2)), randomUnit(r).scale(0.03));
            }
            default -> { }
        }
    }

    /** A cone of fast cloud streaks with a couple of gust puffs along it. */
    private static void blast(ClientLevel level, RandomSource r, Vec3 from, Vec3 dir) {
        Vec3 d = dir.lengthSqr() > 1e-6 ? dir.normalize() : new Vec3(0, 0, 1);
        for (int i = 0; i < 26; i++) {
            double speed = 0.6 + r.nextDouble() * 0.6;
            Vec3 v = d.scale(speed).add(spread(r, 0.08 + speed * 0.12));
            add(level, ParticleTypes.CLOUD, from.add(d.scale(0.4)).add(spread(r, 0.1)), v);
        }
        add(level, ParticleTypes.GUST, from.add(d.scale(1.5)), Vec3.ZERO);
        add(level, ParticleTypes.SMALL_GUST, from.add(d.scale(3.5)).add(spread(r, 0.3)), Vec3.ZERO);
        ANIMS.add(new Anim() {      // the gust keeps rolling forward for a few ticks
            int t;

            @Override
            public boolean tick(ClientLevel lvl, RandomSource rr) {
                t++;
                Vec3 at = from.add(d.scale(1.5 + t * 1.2));
                for (int i = 0; i < 4; i++) add(lvl, ParticleTypes.CLOUD, at.add(spread(rr, 0.3 + t * 0.15)), d.scale(0.3));
                return t < 4;
            }
        });
    }

    /** A burst of air under the feet: a gust puff and a ring of cloud racing outward. */
    private static void jump(ClientLevel level, RandomSource r, Vec3 feet) {
        add(level, ParticleTypes.GUST, feet.add(0, 0.3, 0), Vec3.ZERO);
        int points = 20;
        for (int i = 0; i < points; i++) {
            double a = (i + r.nextDouble() * 0.5) / points * Math.PI * 2;
            Vec3 out = new Vec3(Math.cos(a), 0, Math.sin(a));
            add(level, ParticleTypes.CLOUD, feet.add(out.scale(0.4)).add(0, 0.1, 0), out.scale(0.35).add(0, 0.02, 0));
        }
        for (int i = 0; i < 6; i++) add(level, ParticleTypes.WHITE_SMOKE, feet.add(spread(r, 0.3)), new Vec3(0, -0.05, 0));
    }

    /**
     * A channelled tornado. The server sends its position and velocity every few ticks while it lives; in between the
     * client moves it on by the velocity. It fades if the updates stop (e.g. out of range), and ends on TORNADO_END.
     */
    private static final class TornadoAnim {
        private static final double MATCH_DISTANCE = 3.0;   // an update this close belongs to this tornado
        private static final int TIMEOUT = 12;               // ticks without an update

        Vec3 base;
        Vec3 velocity;
        int t, sinceUpdate;
        boolean ended;

        TornadoAnim(Vec3 base, Vec3 velocity) {
            this.base = base;
            this.velocity = velocity;
        }

        boolean tick(ClientLevel level, RandomSource r) {
            if (ended || ++sinceUpdate > TIMEOUT) return false;
            t++;
            base = base.add(velocity);
            funnel(level, r, base, velocity, t);
            return true;
        }
    }

    private static void tornado(Vec3 pos, Vec3 velocity) {
        TornadoAnim match = nearestTornado(pos);
        if (match == null) {
            TORNADOES.add(new TornadoAnim(pos, velocity));
            return;
        }
        match.base = pos;
        match.velocity = velocity;
        match.sinceUpdate = 0;
    }

    private static void tornadoEnd(Vec3 pos) {
        TornadoAnim match = nearestTornado(pos);
        if (match != null) match.ended = true;
    }

    private static TornadoAnim nearestTornado(Vec3 pos) {
        TornadoAnim best = null;
        double bestD = TornadoAnim.MATCH_DISTANCE * TornadoAnim.MATCH_DISTANCE;
        for (TornadoAnim a : TORNADOES) {
            double d = a.base.distanceToSqr(pos);
            if (d <= bestD) {
                bestD = d;
                best = a;
            }
        }
        return best;
    }

    /** One tick of the tornado: a funnel of spiralling cloud that widens with height, dust whirling at the base. */
    private static void funnel(ClientLevel level, RandomSource r, Vec3 base, Vec3 velocity, int t) {
        int layers = 8;
        for (int j = 0; j < layers; j++) {
            double h = j * (AirBending.TORNADO_HEIGHT / layers);
            double radius = 0.35 + h * 0.3;
            for (int arm = 0; arm < 2; arm++) {
                double a = t * 0.7 + j * 0.55 + arm * Math.PI;
                double cx = Math.cos(a), cz = Math.sin(a);
                Vec3 pos = base.add(cx * radius, h + r.nextDouble() * 0.4, cz * radius);
                Vec3 v = new Vec3(-cz * 0.3, 0.06, cx * 0.3).add(velocity);
                add(level, (j & 1) == 0 ? ParticleTypes.CLOUD : ParticleTypes.WHITE_SMOKE, pos, v);
            }
        }
        for (int i = 0; i < 3; i++) {           // dust ring at the base
            double a = r.nextDouble() * Math.PI * 2;
            double cx = Math.cos(a), cz = Math.sin(a);
            add(level, ParticleTypes.POOF, base.add(cx * 1.2, 0.1, cz * 1.2), new Vec3(-cz * 0.15, 0.03, cx * 0.15));
        }
        if (t % 5 == 0) add(level, ParticleTypes.SMALL_GUST, base.add(jitter(r, 0.8), 1 + r.nextDouble() * 3, jitter(r, 0.8)), Vec3.ZERO);
    }

    // ---------------------------------------------------------------------------------------------- helpers
    /** Tilt a vector about X, then turn it about Y. */
    private static Vec3 rotate(Vec3 v, double tilt, double yaw) {
        double y = v.z * Math.sin(tilt) + v.y * Math.cos(tilt);
        double z = v.z * Math.cos(tilt) - v.y * Math.sin(tilt);
        double x = v.x * Math.cos(yaw) - z * Math.sin(yaw);
        double z2 = v.x * Math.sin(yaw) + z * Math.cos(yaw);
        return new Vec3(x, y, z2);
    }

    private static void add(ClientLevel level, ParticleOptions type, Vec3 pos, Vec3 v) {
        level.addParticle(type, pos.x, pos.y, pos.z, v.x, v.y, v.z);
    }

    private static double jitter(RandomSource r, double amount) { return (r.nextDouble() - 0.5) * 2 * amount; }

    private static Vec3 spread(RandomSource r, double amount) { return new Vec3(jitter(r, amount), jitter(r, amount), jitter(r, amount)); }

    private static Vec3 randomUnit(RandomSource r) {
        Vec3 v;
        do v = new Vec3(jitter(r, 1), jitter(r, 1), jitter(r, 1)); while (v.lengthSqr() > 1 || v.lengthSqr() < 1e-4);
        return v.normalize();
    }

    public static void clear() {
        ANIMS.clear();
        TORNADOES.clear();
    }
}
