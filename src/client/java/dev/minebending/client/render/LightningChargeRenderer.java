package dev.minebending.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.fire.FireBending;
import dev.minebending.vr.ServerVr;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * Real lightning at the fingers of every player who is gathering a charge (synced fire-state bit
 * {@link FireBending#LIGHTNING}): small glowing arcs crackle around each hand and jump between the hands, more and
 * longer as the charge grows; once charged, the striking hand (the one pulled back) is wrapped in fierce arcs.
 *
 * <p>Drawn every frame on the client with the same additive geometry as {@link LightningArcRenderer}, so other
 * players see it too and nothing goes over the network. VR hands come from Vivecraft (the local player's own hands
 * from its render pose via {@link #localFingertip}, so they don't lag behind the controllers); desktop players get
 * two points in front of the chest. About 300-900 vertices per charging player.
 */
public final class LightningChargeRenderer {
    private static final double VISIBLE_RANGE = 64;
    private static final float FINGER_REACH = 0.09f;                // controller position -> fingertips

    /** Set by VrBending when Vivecraft is present: the local player's fingertip this frame, or null (VR off). */
    public static @Nullable BiFunction<Player, InteractionHand, @Nullable Vec3> localFingertip;

    /** Game time each player started charging (client clock), for the growing intensity. */
    private static final Map<Integer, Long> START = new HashMap<>();

    private LightningChargeRenderer() {}

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(LightningChargeRenderer::collect);
    }

    private record Arc(Vector3f[] points, float width, float alpha) {}

    private static void collect(LevelRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            START.clear();
            return;
        }
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 cam = ctx.levelState().cameraRenderState.pos;
        long now = level.getGameTime();
        Set<Integer> seen = new HashSet<>();
        for (Player p : level.players()) {
            if ((BendingAttachments.fireState(p) & FireBending.LIGHTNING) == 0) continue;
            if (p.position().distanceToSqr(cam) > VISIBLE_RANGE * VISIBLE_RANGE) continue;
            seen.add(p.getId());
            long start = START.computeIfAbsent(p.getId(), k -> now);
            float progress = Math.min(1f, (now - start + pt) / FireBending.lightningChargeTicks(level));
            Vec3[] hands = fingertips(p, pt, now + pt);
            if (hands == null) continue;
            draw(ctx, cam, p, hands, progress, now + pt);
        }
        START.keySet().retainAll(seen);
    }

    /** {main, off} fingertip positions this frame, or null if unknown. */
    private static Vec3 @Nullable [] fingertips(Player p, float pt, float time) {
        if (p == Minecraft.getInstance().player && localFingertip != null) {
            Vec3 a = localFingertip.apply(p, InteractionHand.MAIN_HAND), b = localFingertip.apply(p, InteractionHand.OFF_HAND);
            if (a != null && b != null) return new Vec3[] {a, b};
        }
        if (ServerVr.isVrPlayer(p)) {
            Vec3 a = ServerVr.handPosition(p, InteractionHand.MAIN_HAND), b = ServerVr.handPosition(p, InteractionHand.OFF_HAND);
            if (a == null || b == null) return null;
            // the pose is per tick: carry it along with the smoothly interpolated body so it doesn't stutter
            Vec3 lerp = p.getPosition(pt).subtract(p.position());
            a = a.add(ServerVr.handDirection(p, InteractionHand.MAIN_HAND).scale(FINGER_REACH)).add(lerp);
            b = b.add(ServerVr.handDirection(p, InteractionHand.OFF_HAND).scale(FINGER_REACH)).add(lerp);
            return new Vec3[] {a, b};
        }
        // desktop: two points in front of the chest, bobbing like the hands circle
        Vec3 look = p.getViewVector(pt);
        Vec3 flat = new Vec3(look.x, 0, look.z);
        flat = flat.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : flat.normalize();
        Vec3 side = new Vec3(-flat.z, 0, flat.x).scale(0.3);
        Vec3 c = p.getEyePosition(pt).add(flat.scale(0.5)).add(0, -0.55, 0);
        Vec3 bob = new Vec3(0, Math.sin(time * 0.5) * 0.1, 0);
        return new Vec3[] {c.add(side).add(bob), c.subtract(side).subtract(bob)};
    }

    private static void draw(LevelRenderContext ctx, Vec3 cam, Player p, Vec3[] hands, float progress, float time) {
        Vec3 anchor = hands[0];
        Vector3f a = new Vector3f(), b = rel(hands[1], anchor);
        // a new shape twice per tick: crackling, not wobbling
        RandomSource r = RandomSource.createThreadLocalInstance(p.getId() * 7919L + (long) (time * 2));
        List<Arc> arcs = new ArrayList<>();
        boolean charged = progress >= 1f;

        if (!charged) {
            int perHand = 1 + (int) (progress * 3);
            float reach = 0.10f + 0.20f * progress;
            for (Vector3f hand : new Vector3f[] {a, b}) {
                for (int i = 0; i < perHand; i++) {
                    if (r.nextFloat() > 0.55f + 0.45f * progress) continue;     // flicker in and out
                    arcs.add(new Arc(crackle(hand, around(hand, r, reach * (0.5f + r.nextFloat() * 0.5f)), r, 3, 0.35f),
                            0.18f + 0.15f * progress, 0.6f + 0.4f * progress));
                }
            }
            if (r.nextFloat() < 0.3f + 0.7f * progress) {                        // the arc jumping between the hands
                float len = new Vector3f(b).sub(a).length();
                arcs.add(new Arc(crackle(a, b, r, Math.max(4, (int) (len / 0.08f)), 0.12f + 0.1f * progress),
                        0.25f + 0.3f * progress, 0.7f + 0.3f * progress));
            }
        } else {
            // fully charged: fierce arcs wrap the striking hand(s); the hand pulled back towards the head is the one
            Vec3 fwd = p.getViewVector(1f).multiply(1, 0, 1);
            fwd = fwd.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : fwd.normalize();
            double fa = hands[0].subtract(p.getEyePosition()).dot(fwd), fb = hands[1].subtract(p.getEyePosition()).dot(fwd);
            boolean vr = ServerVr.isVrPlayer(p);
            boolean strikeA = !vr || fa <= fb + 0.12, strikeB = !vr || fb <= fa + 0.12;
            for (int k = 0; k < 2; k++) {
                if (!(k == 0 ? strikeA : strikeB)) continue;
                Vector3f hand = k == 0 ? a : b;
                for (int i = 0; i < 3; i++) {
                    arcs.add(new Arc(crackle(hand, around(hand, r, 0.15f + r.nextFloat() * 0.3f), r, 3, 0.4f), 0.4f, 1f));
                }
            }
            if (r.nextFloat() < 0.6f) {
                float len = new Vector3f(b).sub(a).length();
                arcs.add(new Arc(crackle(a, b, r, Math.max(4, (int) (len / 0.08f)), 0.2f), 0.45f, 0.9f));
            }
        }
        if (arcs.isEmpty()) return;

        PoseStack poseStack = ctx.poseStack() != null ? ctx.poseStack() : new PoseStack();
        poseStack.pushPose();
        poseStack.translate(anchor.x - cam.x, anchor.y - cam.y, anchor.z - cam.z);
        ctx.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, buffer) -> {
            Matrix4fc m = pose.pose();
            for (Arc arc : arcs) LightningArcRenderer.bolt(m, buffer, arc.points(), arc.width(), arc.alpha());
        });
        poseStack.popPose();
    }

    private static Vector3f rel(Vec3 v, Vec3 anchor) {
        return new Vector3f((float) (v.x - anchor.x), (float) (v.y - anchor.y), (float) (v.z - anchor.z));
    }

    /** A random point at {@code dist} from {@code c}. */
    private static Vector3f around(Vector3f c, RandomSource r, float dist) {
        Vector3f d;
        do d = new Vector3f(r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1, r.nextFloat() * 2 - 1);
        while (d.lengthSquared() > 1 || d.lengthSquared() < 1e-3f);
        return d.normalize().mul(dist).add(c);
    }

    /** {@code segments} jagged steps from a to b; {@code amount} = sideways wildness relative to the length. */
    private static Vector3f[] crackle(Vector3f a, Vector3f b, RandomSource r, int segments, float amount) {
        Vector3f d = new Vector3f(b).sub(a);
        float wild = d.length() * amount;
        Vector3f[] pts = new Vector3f[segments + 1];
        for (int i = 0; i <= segments; i++) {
            float f = (float) i / segments;
            Vector3f q = new Vector3f(d).mul(f).add(a);
            if (i > 0 && i < segments) {
                float taper = (float) Math.sin(Math.PI * f);
                q.add((r.nextFloat() - 0.5f) * 2 * wild * taper, (r.nextFloat() - 0.5f) * 2 * wild * taper, (r.nextFloat() - 0.5f) * 2 * wild * taper);
            }
            pts[i] = q;
        }
        return pts;
    }
}
