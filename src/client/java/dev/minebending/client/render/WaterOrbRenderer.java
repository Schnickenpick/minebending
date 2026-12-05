package dev.minebending.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.minebending.water.WaterOrbEntity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A water orb: a small, wobbling, slowly tumbling cube of translucent light-blue glass (same cheap vanilla moving-block
 * path as {@link BentBlockRenderer}); the droplets and spray around it are particles from the entity's client tick.
 */
public class WaterOrbRenderer extends EntityRenderer<WaterOrbEntity, WaterOrbRenderer.State> {
    private static final BlockState LOOK = Blocks.STAINED_GLASS.lightBlue().defaultBlockState();

    public static class State extends EntityRenderState {
        public final MovingBlockRenderState block = new MovingBlockRenderState();
    }

    public WaterOrbRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.2f;
    }

    @Override
    public State createRenderState() { return new State(); }

    @Override
    public void extractRenderState(WaterOrbEntity entity, State state, float partialTicks) {
        super.extractRenderState(entity, state, partialTicks);
        BlockPos pos = BlockPos.containing(entity.getX(), entity.getY() + entity.getBbHeight() / 2, entity.getZ());
        state.block.randomSeedPos = pos;
        state.block.blockPos = pos;
        state.block.blockState = LOOK;
        if (entity.level() instanceof ClientLevel level) {
            state.block.biome = level.getBiome(pos);
            state.block.cardinalLighting = level.cardinalLighting();
            state.block.lightEngine = level.getLightEngine();
        }
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        float t = state.ageInTicks;
        float wobble = 0.42f + 0.04f * (float) Math.sin(t * 0.6f);
        poseStack.pushPose();
        poseStack.translate(0.0, 0.25, 0.0);                     // centre of the 0.5 bounding box
        poseStack.mulPose(Axis.YP.rotationDegrees(t * 9f));
        poseStack.mulPose(Axis.XP.rotationDegrees(t * 6f));
        poseStack.scale(wobble, wobble * (1.0f + 0.08f * (float) Math.sin(t * 0.9f)), wobble);
        poseStack.translate(-0.5, -0.5, -0.5);                   // block model origin is its corner
        collector.submitMovingBlock(poseStack, state.block, state.outlineColor);
        poseStack.popPose();
        super.submit(state, poseStack, collector, camera);
    }
}
