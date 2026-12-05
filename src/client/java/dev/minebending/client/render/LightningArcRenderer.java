package dev.minebending.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.minebending.fire.LightningArcEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.RandomSource;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * Draws a {@link LightningArcEntity}: a jagged glowing bolt (plus a few forks) with vanilla's additive lightning
 * render type. Three nested layers per segment give the bright core and the soft glow, exactly like vanilla bolts.
 * Re-jittered every 2 ticks so it crackles; fades out over its short life. A few hundred vertices: cheap.
 */
public class LightningArcRenderer extends EntityRenderer<LightningArcEntity, LightningArcRenderer.State> {
    public static class State extends EntityRenderState {
        final Vector3f target = new Vector3f();
        int seed;
        float width = 1, age;
    }

    private static final float[] RADII = {0.03f, 0.07f, 0.13f};

    public LightningArcRenderer(EntityRendererProvider.Context context) { super(context); }

    @Override
    public State createRenderState() { return new State(); }

    @Override
    public void extractRenderState(LightningArcEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        state.target.set(entity.target());
        state.seed = entity.seed();
        state.width = entity.width();
        state.age = entity.age() + partialTicks;
    }

    @Override
    protected boolean affectedByCulling(LightningArcEntity entity) { return false; }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        float fade = Math.max(0f, 1f - state.age / (LightningArcEntity.LIFETIME + 1f));
        if (fade <= 0) return;
        Vector3f t = new Vector3f(state.target);
        float len = t.length();
        if (len < 0.05f) return;
        long seed = state.seed * 31L + (long) (state.age / 2);           // new shape every 2 ticks
        collector.submitCustomGeometry(poseStack, RenderTypes.lightning(), (pose, buffer) -> {
            RandomSource r = RandomSource.createThreadLocalInstance(seed);
            Matrix4fc m = pose.pose();
            Vector3f[] main = jagged(new Vector3f(), t, r, 0.35f * state.width);
            bolt(m, buffer, main, state.width, fade);
            int forks = Math.min(4, 1 + (int) (len / 6));
            for (int i = 0; i < forks; i++) {
                Vector3f from = main[1 + r.nextInt(Math.max(1, main.length - 2))];
                Vector3f dir = new Vector3f(t).normalize()
                        .add((r.nextFloat() - 0.5f) * 1.6f, (r.nextFloat() - 0.5f) * 1.6f, (r.nextFloat() - 0.5f) * 1.6f)
                        .normalize().mul(1.2f + r.nextFloat() * 2.0f * state.width);
                bolt(m, buffer, jagged(from, new Vector3f(from).add(dir), r, 0.2f), state.width * 0.45f, fade * 0.8f);
            }
        });
    }

    /** Points from a to b with random sideways offsets (ends fixed). */
    private static Vector3f[] jagged(Vector3f a, Vector3f b, RandomSource r, float amount) {
        Vector3f d = new Vector3f(b).sub(a);
        float len = d.length();
        int n = Math.max(3, (int) (len / 0.8f));
        Vector3f dir = new Vector3f(d).normalize();
        Vector3f u = perpendicular(dir), v = new Vector3f(dir).cross(u).normalize();
        Vector3f[] pts = new Vector3f[n + 1];
        for (int i = 0; i <= n; i++) {
            float f = (float) i / n;
            Vector3f p = new Vector3f(d).mul(f).add(a);
            if (i > 0 && i < n) {
                float taper = (float) Math.sin(Math.PI * f);          // calm near the ends, wild in the middle
                p.add(new Vector3f(u).mul((r.nextFloat() - 0.5f) * 2 * amount * taper))
                 .add(new Vector3f(v).mul((r.nextFloat() - 0.5f) * 2 * amount * taper));
            }
            pts[i] = p;
        }
        return pts;
    }

    private static void bolt(Matrix4fc m, VertexConsumer buffer, Vector3f[] pts, float width, float alpha) {
        for (int layer = 0; layer < RADII.length; layer++) {
            float rad = RADII[layer] * width;
            float red = layer == 0 ? 0.9f : 0.55f, green = layer == 0 ? 0.9f : 0.65f, blue = 1.0f;
            float a = (layer == 0 ? 0.6f : 0.3f) * alpha;
            for (int i = 0; i < pts.length - 1; i++) prism(m, buffer, pts[i], pts[i + 1], rad, red, green, blue, a);
        }
    }

    /** A 4-sided tube between p0 and p1. */
    private static void prism(Matrix4fc m, VertexConsumer buffer, Vector3f p0, Vector3f p1, float rad, float red, float green, float blue, float a) {
        Vector3f dir = new Vector3f(p1).sub(p0);
        if (dir.lengthSquared() < 1e-8f) return;
        dir.normalize();
        Vector3f u = perpendicular(dir).mul(rad), v = new Vector3f(dir).cross(perpendicular(dir)).normalize().mul(rad);
        Vector3f[] off = {new Vector3f(u).add(v), new Vector3f(u).sub(v), new Vector3f(u).negate().sub(v), new Vector3f(v).sub(u)};
        for (int k = 0; k < 4; k++) {
            Vector3f o0 = off[k], o1 = off[(k + 1) % 4];
            vertex(m, buffer, p0, o0, red, green, blue, a);
            vertex(m, buffer, p1, o0, red, green, blue, a);
            vertex(m, buffer, p1, o1, red, green, blue, a);
            vertex(m, buffer, p0, o1, red, green, blue, a);
        }
    }

    private static void vertex(Matrix4fc m, VertexConsumer buffer, Vector3f p, Vector3f o, float red, float green, float blue, float a) {
        buffer.addVertex(m, p.x + o.x, p.y + o.y, p.z + o.z).setColor(red, green, blue, a);
    }

    private static Vector3f perpendicular(Vector3f dir) {
        Vector3f axis = Math.abs(dir.y) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0);
        return new Vector3f(dir).cross(axis).normalize();
    }
}
