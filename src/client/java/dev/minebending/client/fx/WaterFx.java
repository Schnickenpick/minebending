package dev.minebending.client.fx;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.network.FxPayload;
import dev.minebending.water.WaterBending;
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
 * All waterbending visuals, generated on the client from tiny state (a synced byte per player, one-shot packets), with
 * vanilla particles only (same reasoning as {@link FireFx}: cheap, batched, respects the Particles setting).
 */
public final class WaterFx {
    private static final double VISIBLE_RANGE = 64;

    private interface Anim { boolean tick(ClientLevel level, RandomSource r); }

    private static final List<Anim> ANIMS = new ArrayList<>();

    private WaterFx() {}

    // ---------------------------------------------------------------------------------------------- per tick
    public static void tick(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            ANIMS.clear();
            return;
        }
        RandomSource r = level.getRandom();
        Vec3 cam = mc.player.position();
        for (Player p : level.players()) {
            if (p.distanceToSqr(cam) > VISIBLE_RANGE * VISIBLE_RANGE) continue;
            if ((BendingAttachments.waterState(p) & WaterBending.SHIELD) != 0) shield(level, r, p);
        }
        Iterator<Anim> it = ANIMS.iterator();
        while (it.hasNext()) if (!it.next().tick(level, r)) it.remove();
    }

    /** Water shield: rings of water swirling around the player in different tilts, dripping and spraying. */
    private static void shield(ClientLevel level, RandomSource r, Player p) {
        Vec3 c = p.position().add(0, p.getBbHeight() / 2, 0);
        double t = level.getGameTime() * 0.35;
        double radius = 1.25;
        for (int ring = 0; ring < 3; ring++) {
            double tilt = ring * Math.PI / 3;           // three tilted rings make a bubble
            double ct = Math.cos(tilt), st = Math.sin(tilt);
            for (int i = 0; i < 5; i++) {
                double a = t * (ring % 2 == 0 ? 1 : -1) + i * Math.PI * 2 / 5 + ring;
                double x = Math.cos(a) * radius, y = Math.sin(a) * radius * 0.8;
                // rotate the ring around the y axis by its tilt, then lay it at an angle
                Vec3 pos = c.add(x * ct, y, x * st);
                add(level, ParticleTypes.DOLPHIN, pos, Vec3.ZERO);
            }
        }
        if (r.nextInt(2) == 0) {
            double a = r.nextDouble() * Math.PI * 2;
            Vec3 pos = c.add(Math.cos(a) * radius, jitter(r, 0.8), Math.sin(a) * radius);
            add(level, ParticleTypes.SPLASH, pos, new Vec3(0, 0.1, 0));
        }
        if (r.nextInt(3) == 0) {
            double a = r.nextDouble() * Math.PI * 2;
            add(level, ParticleTypes.FALLING_WATER, c.add(Math.cos(a) * radius, 0.6, Math.sin(a) * radius), Vec3.ZERO);
        }
    }

    /** Droplets around a VR hand while its grip is held (shows "water is ready"). */
    public static void palm(ClientLevel level, Vec3 handPos) {
        RandomSource r = level.getRandom();
        if (r.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.DRIPPING_WATER, handPos.x + jitter(r, 0.05), handPos.y - 0.03, handPos.z + jitter(r, 0.05), 0, 0, 0);
        }
    }

    // ------------------------------------------------------------------------------------------- one-shots
    /** Plays water kinds; ignores everything else (FireFx handles those). */
    public static void play(FxPayload fx) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        RandomSource r = level.getRandom();
        Vec3 at = fx.pos();
        switch (fx.kind()) {
            case WATER_SPLASH -> splash(level, r, at);
            case WATER_DRAW -> draw(at);
            case WATER_WAVE -> wave(at, fx.dir());
            case WATER_FREEZE -> freeze(at);
            default -> { }
        }
    }

    /** Orb impact: a burst of spray and drops falling back down. */
    private static void splash(ClientLevel level, RandomSource r, Vec3 at) {
        for (int i = 0; i < 30; i++) add(level, ParticleTypes.SPLASH, at.add(spread(r, 0.4)), new Vec3(jitter(r, 0.2), 0.1 + r.nextDouble() * 0.2, jitter(r, 0.2)));
        for (int i = 0; i < 10; i++) add(level, ParticleTypes.FALLING_WATER, at.add(spread(r, 0.6)), Vec3.ZERO);
        for (int i = 0; i < 6; i++) add(level, ParticleTypes.DOLPHIN, at.add(spread(r, 0.3)), Vec3.ZERO);
        add(level, ParticleTypes.CLOUD, at, new Vec3(0, 0.03, 0));
    }

    /** Water rising out of its source for a few ticks. */
    private static void draw(Vec3 at) {
        ANIMS.add(new Anim() {
            int t;

            @Override
            public boolean tick(ClientLevel level, RandomSource r) {
                for (int i = 0; i < 8; i++) add(level, ParticleTypes.SPLASH, at.add(jitter(r, 0.35), 0, jitter(r, 0.35)), new Vec3(0, 0.2 + r.nextDouble() * 0.2, 0));
                for (int i = 0; i < 3; i++) add(level, ParticleTypes.DOLPHIN, at.add(jitter(r, 0.2), t * 0.15, jitter(r, 0.2)), Vec3.ZERO);
                return ++t < 4;
            }
        });
    }

    /** A wall of water rolling outward in an arc (front speed matches the server: 1 block/tick). */
    private static void wave(Vec3 origin, Vec3 dirTimesRange) {
        double range = dirTimesRange.length();
        if (range < 1e-3) return;
        Vec3 dir = dirTimesRange.scale(1 / range);
        double half = Math.toRadians(55);
        double baseAngle = Math.atan2(dir.z, dir.x);
        ANIMS.add(new Anim() {
            int t;

            @Override
            public boolean tick(ClientLevel level, RandomSource r) {
                double radius = Math.min(range, 1.0 + t);
                int points = (int) (radius * half * 2 * 2.5);
                double height = 1.6 * (1.0 - 0.5 * radius / range);         // the wave shrinks as it spreads
                for (int i = 0; i <= points; i++) {
                    double a = baseAngle - half + (2 * half) * (i + r.nextDouble() * 0.5) / Math.max(1, points);
                    double cx = Math.cos(a), cz = Math.sin(a);
                    Vec3 base = origin.add(cx * radius, 0.1, cz * radius);
                    Vec3 out = new Vec3(cx * 0.15, 0, cz * 0.15);
                    add(level, ParticleTypes.SPLASH, base.add(0, r.nextDouble() * height, 0), out.add(0, 0.15 + r.nextDouble() * 0.15, 0));
                    add(level, ParticleTypes.FALLING_WATER, base.add(0, height, 0), Vec3.ZERO);
                    if (i % 3 == 0) add(level, ParticleTypes.CLOUD, base.add(0, height * 0.7, 0), out.scale(0.5).add(0, 0.02, 0));
                    if (i % 2 == 0) add(level, ParticleTypes.DOLPHIN, base.add(0, r.nextDouble() * height, 0), Vec3.ZERO);
                }
                return ++t < (int) Math.ceil(range);
            }
        });
    }

    /** Freeze: frost racing outward along the ground, snow bursting up at the centre. */
    private static void freeze(Vec3 center) {
        ANIMS.add(new Anim() {
            int t;

            @Override
            public boolean tick(ClientLevel level, RandomSource r) {
                if (t == 0) {
                    for (int i = 0; i < 25; i++) add(level, ParticleTypes.ITEM_SNOWBALL, center.add(spread(r, 0.4)), new Vec3(jitter(r, 0.3), 0.2 + r.nextDouble() * 0.3, jitter(r, 0.3)));
                    for (int i = 0; i < 8; i++) add(level, ParticleTypes.CLOUD, center.add(spread(r, 0.5)), new Vec3(jitter(r, 0.08), 0.04, jitter(r, 0.08)));
                }
                double radius = 0.6 + t * (WaterBending.FREEZE_RADIUS / 7.0);
                int points = (int) (radius * 2 * Math.PI * 2.5);
                double offset = r.nextDouble();
                for (int i = 0; i < points; i++) {
                    double a = (i + offset) / points * Math.PI * 2;
                    double cx = Math.cos(a), cz = Math.sin(a);
                    Vec3 pos = center.add(cx * radius, 0.05 + r.nextDouble() * 0.4, cz * radius);
                    add(level, ParticleTypes.SNOWFLAKE, pos, new Vec3(cx * 0.05, 0.02, cz * 0.05));
                    if (i % 5 == 0) add(level, ParticleTypes.ITEM_SNOWBALL, pos, Vec3.ZERO);
                }
                return ++t < 8;
            }
        });
    }

    // ---------------------------------------------------------------------------------------------- helpers
    private static void add(ClientLevel level, ParticleOptions type, Vec3 pos, Vec3 v) {
        level.addParticle(type, pos.x, pos.y, pos.z, v.x, v.y, v.z);
    }

    private static double jitter(RandomSource r, double amount) { return (r.nextDouble() - 0.5) * 2 * amount; }

    private static Vec3 spread(RandomSource r, double amount) { return new Vec3(jitter(r, amount), jitter(r, amount), jitter(r, amount)); }

    public static void clear() { ANIMS.clear(); }
}
