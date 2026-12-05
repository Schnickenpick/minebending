package dev.minebending.client;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.earth.BentBlockEntity;
import dev.minebending.earth.EarthTags;
import dev.minebending.network.BendPayload;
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

    public static void send(BendPayload.Action action, InteractionHand hand, Vec3 origin, Vec3 direction, Vec3 velocity) {
        if (ClientPlayNetworking.canSend(BendPayload.TYPE)) {
            ClientPlayNetworking.send(new BendPayload(action, hand, origin, direction, velocity));
        }
    }
}
