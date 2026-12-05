package dev.minebending.client.fx;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.fire.FireBending;
import dev.minebending.network.FxPayload;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * All firebending visuals, generated on the client from tiny state (a synced byte per player, one-shot packets).
 * Uses only vanilla particles: Sodium batches them well and they respect the player's "Particles" setting, so a weak
 * GPU can turn them down. No shaders, no extra render passes.
 */
public final class FireFx {
    private static final double VISIBLE_RANGE = 64;

    /** Multi-tick effects (the nova ring grows over several ticks). */
    private interface Anim { boolean tick(ClientLevel level, RandomSource r); }

    private static final List<Anim> ANIMS = new ArrayList<>();

    private FireFx() {}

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
            byte state = BendingAttachments.fireState(p);
            if (state == 0) {
                CHARGE_START.remove(p.getId());
                continue;
            }
            if ((state & FireBending.FLAME_MAIN) != 0) flameStream(level, r, p, InteractionHand.MAIN_HAND);
            if ((state & FireBending.FLAME_OFF) != 0) flameStream(level, r, p, InteractionHand.OFF_HAND);
            if ((state & FireBending.JETS) != 0) jets(level, r, p);
            if ((state & FireBending.LIGHTNING) != 0) lightningCharge(level, r, p);
            else CHARGE_START.remove(p.getId());
        }
        Iterator<Anim> it = ANIMS.iterator();
        while (it.hasNext()) if (!it.next().tick(level, r)) it.remove();
    }

    /** A roaring cone of fire: fast flames near the hand, smoke rolling off the far end. */
    private static void flameStream(ClientLevel level, RandomSource r, Player p, InteractionHand hand) {
        Vec3 o = FireBending.flameOrigin(p, hand);
        Vec3 d = FireBending.flameDirection(p, hand).normalize();
        Vec3 pv = p.getDeltaMovement();
        for (int i = 0; i < 12; i++) {
            double speed = 0.45 + r.nextDouble() * 0.35;
            Vec3 v = d.scale(speed).add(spread(r, 0.07 + speed * 0.06)).add(pv);
            level.addParticle(ParticleTypes.FLAME, o.x + jitter(r, 0.08), o.y + jitter(r, 0.08), o.z + jitter(r, 0.08), v.x, v.y, v.z);
        }
        for (int i = 0; i < 2; i++) {    // white-hot core right at the hand
            Vec3 v = d.scale(0.25).add(spread(r, 0.03));
            level.addParticle(ParticleTypes.SMALL_FLAME, o.x, o.y, o.z, v.x, v.y, v.z);
        }
        if (r.nextInt(2) == 0) {
            Vec3 at = o.add(d.scale(3.5 + r.nextDouble() * 2));
            Vec3 v = d.scale(0.12).add(0, 0.05, 0);
            level.addParticle(ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, v.x, v.y, v.z);
        }
        if (r.nextInt(3) == 0) {
            Vec3 at = o.add(d.scale(1 + r.nextDouble() * 3));
            level.addParticle(ParticleTypes.LAVA, at.x, at.y, at.z, 0, 0, 0);
        }
    }

    /** Fire jets from both hands (VR) or below the feet (desktop). */
    private static void jets(ClientLevel level, RandomSource r, Player p) {
        Vec3 pv = p.getDeltaMovement();
        for (InteractionHand hand : InteractionHand.values()) {
            Vec3 o, d;
            if (dev.minebending.vr.ServerVr.isVrPlayer(p)) {
                o = FireBending.flameOrigin(p, hand);
                d = FireBending.flameDirection(p, hand).normalize();
            } else {
                Vec3 side = new Vec3(-p.getLookAngle().z, 0, p.getLookAngle().x).normalize().scale(hand == InteractionHand.MAIN_HAND ? 0.2 : -0.2);
                o = p.position().add(side).add(0, 0.1, 0);
                d = new Vec3(0, -1, 0);
            }
            for (int i = 0; i < 6; i++) {
                Vec3 v = d.scale(0.5 + r.nextDouble() * 0.3).add(spread(r, 0.06)).add(pv);
                level.addParticle(ParticleTypes.FLAME, o.x + jitter(r, 0.05), o.y + jitter(r, 0.05), o.z + jitter(r, 0.05), v.x, v.y, v.z);
            }
            if (r.nextInt(2) == 0) {
                Vec3 at = o.add(d.scale(1.5));
                level.addParticle(ParticleTypes.SMOKE, at.x, at.y, at.z, d.x * 0.1, d.y * 0.1, d.z * 0.1);
            }
        }
    }

    /** Game time each player started charging (client-side, for the growing intensity). */
    private static final java.util.Map<Integer, Long> CHARGE_START = new java.util.HashMap<>();

    /** Lightning gathering: sparks crackle around both hands and arcs jump between them, growing as it charges. */
    private static void lightningCharge(ClientLevel level, RandomSource r, Player p) {
        long now = level.getGameTime();
        long start = CHARGE_START.computeIfAbsent(p.getId(), k -> now);
        double progress = Math.min(1.0, (now - start) / (double) FireBending.lightningChargeTicks(level));
        Vec3 a, b;
        if (dev.minebending.vr.ServerVr.isVrPlayer(p)) {
            a = dev.minebending.vr.ServerVr.handPosition(p, InteractionHand.MAIN_HAND);
            b = dev.minebending.vr.ServerVr.handPosition(p, InteractionHand.OFF_HAND);
            if (a == null || b == null) return;
        } else {
            Vec3 look = p.getLookAngle();
            Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(0.3);
            Vec3 c = p.getEyePosition().add(look.multiply(1, 0, 1).normalize().scale(0.5)).add(0, -0.55, 0);
            double swirl = now * 0.5;
            Vec3 bob = new Vec3(0, Math.sin(swirl) * 0.1, 0);
            a = c.add(side).add(bob);
            b = c.subtract(side).subtract(bob);
        }
        int sparks = 1 + (int) (progress * 4);
        for (Vec3 hand : new Vec3[] {a, b}) {
            for (int i = 0; i < sparks; i++) add(level, ParticleTypes.ELECTRIC_SPARK, hand.add(spread(r, 0.12)), spread(r, 0.05));
        }
        // an arc between the hands: a jagged line of sparks, re-drawn every tick so it crackles
        if (r.nextDouble() < 0.35 + progress * 0.65) {
            Vec3 d = b.subtract(a);
            int n = Math.max(4, (int) (d.length() / 0.06));
            for (int i = 1; i < n; i++) {
                double f = (double) i / n;
                double wild = Math.sin(Math.PI * f) * 0.08;
                add(level, ParticleTypes.ELECTRIC_SPARK, a.add(d.scale(f)).add(spread(r, wild)), Vec3.ZERO);
            }
        }
        if (progress >= 1 && r.nextInt(2) == 0) {      // fully charged: bright sparks spit off the hands
            Vec3 hand = r.nextBoolean() ? a : b;
            add(level, ParticleTypes.END_ROD, hand, randomUnit(r).scale(0.06));
        }
    }

    /** Little flames licking around a VR hand while its grip is held (shows "fire is ready"). */
    public static void palm(ClientLevel level, Vec3 handPos) {
        RandomSource r = level.getRandom();
        if (r.nextInt(2) == 0) {
            level.addParticle(ParticleTypes.SMALL_FLAME, handPos.x + jitter(r, 0.06), handPos.y + jitter(r, 0.04), handPos.z + jitter(r, 0.06), 0, 0.02, 0);
        }
    }

    // ------------------------------------------------------------------------------------------- one-shots
    public static void play(FxPayload fx) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        RandomSource r = level.getRandom();
        Vec3 at = fx.pos();
        switch (fx.kind()) {
            case BURST -> burst(level, r, at);
            case STEAM -> {
                for (int i = 0; i < 18; i++) add(level, r.nextBoolean() ? ParticleTypes.CLOUD : ParticleTypes.WHITE_SMOKE, at.add(spread(r, 0.3)), spread(r, 0.05).add(0, 0.08, 0));
            }
            case OVERHEAT -> {
                for (int i = 0; i < 14; i++) add(level, ParticleTypes.LARGE_SMOKE, at.add(spread(r, 0.2)), spread(r, 0.04).add(0, 0.06, 0));
                for (int i = 0; i < 6; i++) add(level, ParticleTypes.LAVA, at, Vec3.ZERO);
            }
            case NOVA -> nova(at);
            case LIGHTNING_IMPACT -> {
                add(level, ParticleTypes.EXPLOSION, at, Vec3.ZERO);
                for (int i = 0; i < 30; i++) add(level, ParticleTypes.ELECTRIC_SPARK, at, randomUnit(r).scale(0.3 + r.nextDouble() * 0.4));
                for (int i = 0; i < 8; i++) add(level, ParticleTypes.END_ROD, at, randomUnit(r).scale(0.15));
                for (int i = 0; i < 6; i++) add(level, ParticleTypes.LARGE_SMOKE, at.add(spread(r, 0.3)), new Vec3(0, 0.05, 0));
            }
            case LIGHTNING_FIZZLE -> {
                for (int i = 0; i < 12; i++) add(level, ParticleTypes.ELECTRIC_SPARK, at.add(spread(r, 0.25)), spread(r, 0.08));
                for (int i = 0; i < 4; i++) add(level, ParticleTypes.SMOKE, at, new Vec3(0, 0.04, 0));
            }
            case LIGHTNING_OVERLOAD -> {
                for (int i = 0; i < 50; i++) add(level, ParticleTypes.ELECTRIC_SPARK, at.add(spread(r, 0.6)), randomUnit(r).scale(0.25));
                for (int i = 0; i < 10; i++) add(level, ParticleTypes.LARGE_SMOKE, at.add(spread(r, 0.4)), new Vec3(0, 0.06, 0));
            }
            default -> { }              // other elements' effects
        }
    }

    /** Fireball impact: flash, a ball of flame expanding outward, embers and smoke. */
    private static void burst(ClientLevel level, RandomSource r, Vec3 at) {
        add(level, ParticleTypes.EXPLOSION, at, Vec3.ZERO);
        for (int i = 0; i < 45; i++) {
            Vec3 v = randomUnit(r).scale(0.12 + r.nextDouble() * 0.22);
            add(level, ParticleTypes.FLAME, at, v);
        }
        for (int i = 0; i < 10; i++) add(level, ParticleTypes.LAVA, at, Vec3.ZERO);
        for (int i = 0; i < 8; i++) add(level, ParticleTypes.LARGE_SMOKE, at.add(spread(r, 0.4)), randomUnit(r).scale(0.05).add(0, 0.04, 0));
        ANIMS.add(new Anim() {        // a couple of ticks of lingering flames
            int t;

            @Override
            public boolean tick(ClientLevel lvl, RandomSource rr) {
                for (int i = 0; i < 6; i++) add(lvl, ParticleTypes.FLAME, at.add(spread(rr, 0.6)), new Vec3(0, 0.03, 0));
                return ++t < 4;
            }
        });
    }

    /** Fire nova: a ring of fire racing outward along the ground, with a flash and an updraft at the centre. */
    private static void nova(Vec3 center) {
        ANIMS.add(new Anim() {
            int t;

            @Override
            public boolean tick(ClientLevel level, RandomSource r) {
                if (t == 0) {
                    add(level, ParticleTypes.EXPLOSION, center.add(0, 0.6, 0), Vec3.ZERO);
                    for (int i = 0; i < 30; i++) add(level, ParticleTypes.FLAME, center.add(spread(r, 0.3)), new Vec3(jitter(r, 0.1), 0.25 + r.nextDouble() * 0.25, jitter(r, 0.1)));
                    for (int i = 0; i < 12; i++) add(level, ParticleTypes.LAVA, center, Vec3.ZERO);
                }
                double radius = 0.8 + t * (FireBending.NOVA_RADIUS / 9.0);
                int points = (int) (radius * 2 * Math.PI * 3);
                double offset = r.nextDouble();
                for (int i = 0; i < points; i++) {
                    double a = (i + offset) / points * Math.PI * 2;
                    double cx = Math.cos(a), cz = Math.sin(a);
                    Vec3 pos = center.add(cx * radius, 0.1 + r.nextDouble() * 0.5, cz * radius);
                    add(level, ParticleTypes.FLAME, pos, new Vec3(cx * 0.12, 0.04 + r.nextDouble() * 0.06, cz * 0.12));
                    if (i % 4 == 0 && (t & 1) == 0) add(level, ParticleTypes.LARGE_SMOKE, pos, new Vec3(cx * 0.05, 0.05, cz * 0.05));
                }
                return ++t < 10;
            }
        });
    }

    // ---------------------------------------------------------------------------------------------- helpers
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

    public static void clear() { ANIMS.clear(); }
}
