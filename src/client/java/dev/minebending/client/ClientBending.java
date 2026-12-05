package dev.minebending.client;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.earth.BentBlockEntity;
import dev.minebending.earth.EarthTags;
import dev.minebending.network.BendPayload;
import dev.minebending.water.WaterBending;
import dev.minebending.water.WaterOrbEntity;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Client helpers shared by desktop keybinds and VR gestures. */
public final class ClientBending {
    private ClientBending() {}

    public static boolean isEarthbender() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && BendingAttachments.is(p, Element.EARTH);
    }

    public static boolean isFirebender() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && BendingAttachments.is(p, Element.FIRE);
    }

    public static boolean isAirbender() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && BendingAttachments.is(p, Element.AIR);
    }

    /** Is the server currently running the local player's fire jets? */
    public static boolean jetsActive() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && (BendingAttachments.fireState(p) & dev.minebending.fire.FireBending.JETS) != 0;
    }

    /**
     * Fire jet thrust on the local player (the client moves its own player; the server only runs the fuel and
     * resets fall damage). {@code push} = direction the jets push the player, length 0..1 = throttle.
     */
    public static void applyJetThrust(LocalPlayer p, Vec3 push) {
        Vec3 v = p.getDeltaMovement();
        double up = Math.min(v.y + 0.08 + 0.10 * Math.max(0, push.y), 0.55);      // 0.08 cancels gravity
        Vec3 flat = new Vec3(push.x, 0, push.z).scale(0.05);
        Vec3 h = new Vec3(v.x, 0, v.z).add(flat);
        if (h.length() > 0.6) h = h.normalize().scale(0.6);
        p.setDeltaMovement(h.x, push.y > 0.2 ? up : Math.max(v.y + 0.06, -0.2), h.z);
        p.resetFallDistance();
    }

    /** The block the local player currently holds in that hand (as synced from the server). */
    public static @Nullable BentBlockEntity heldBlock(InteractionHand hand) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        int me = mc.player.getId();
        List<BentBlockEntity> list = mc.level.getEntitiesOfClass(BentBlockEntity.class, mc.player.getBoundingBox().inflate(20),
                e -> e.isHeld() && e.hand() == hand && e.ownerEntityId() == me);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Does a ray from {@code origin} along {@code dir} hit an earthbendable block within reach? */
    public static boolean aimsAtBendable(Vec3 origin, Vec3 dir, double reach) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return false;
        Vec3 end = origin.add(dir.normalize().scale(reach));
        BlockHitResult hit = mc.level.clip(new ClipContext(origin, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK
                && EarthTags.isBendable(mc.level, hit.getBlockPos(), mc.level.getBlockState(hit.getBlockPos()));
    }

    // ------------------------------------------------------------------------------------------------ water
    public static boolean isWaterbender() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && BendingAttachments.is(p, Element.WATER);
    }

    /** The water orb the local player currently holds in that hand (as synced from the server). */
    public static @Nullable WaterOrbEntity heldOrb(InteractionHand hand) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        int me = mc.player.getId();
        List<WaterOrbEntity> list = mc.level.getEntitiesOfClass(WaterOrbEntity.class, mc.player.getBoundingBox().inflate(20),
                e -> e.isHeld() && e.hand() == hand && e.ownerEntityId() == me);
        return list.isEmpty() ? null : list.get(0);
    }

    /** Could the local player draw water along this ray (same rule as the server)? */
    public static boolean aimsAtWater(Vec3 origin, Vec3 dir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || dir.lengthSqr() < 1e-6) return false;
        return WaterBending.findSource(mc.level, mc.player, origin, dir.normalize()) != null;
    }

    public static void send(BendPayload.Action action, InteractionHand hand, Vec3 origin, Vec3 direction, Vec3 velocity) {
        if (ClientPlayNetworking.canSend(BendPayload.TYPE)) {
            ClientPlayNetworking.send(new BendPayload(action, hand, origin, direction, velocity));
        }
    }
}
