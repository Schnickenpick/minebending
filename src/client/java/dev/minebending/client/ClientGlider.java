package dev.minebending.client;

import dev.minebending.air.Glider;
import dev.minebending.network.BendPayload.Action;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/**
 * The local player's side of the glider. Gliding itself is vanilla elytra flight (see {@link Glider}); here we add
 * the glider's own feel on top (airbenders float, others sink a bit faster) and the open/close/boost actions used by
 * the VR gestures and the keyboard.
 */
public final class ClientGlider {
    private ClientGlider() {}

    /** Every client tick, after the player moved. */
    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused() || !Glider.isGliding(p)) return;
        p.setDeltaMovement(Glider.tune(p.getDeltaMovement(), ClientBending.isAirbender()));
    }

    /** In the air, not swimming, riding or creative-flying. */
    public static boolean airborne(LocalPlayer p) {
        return !p.onGround() && !p.isInWater() && !p.isPassenger() && !p.getAbilities().flying;
    }

    /** Open the glider like pressing jump in mid-air with an elytra (the server validates it). */
    public static void open(LocalPlayer p) {
        if (p.tryToStartFallFlying()) p.connection.send(new ServerboundPlayerCommandPacket(p, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING));
    }

    public static void close(LocalPlayer p) {
        if (!Glider.isGliding(p)) return;
        p.stopFallFlying();
        ClientBending.send(Action.GLIDER_CLOSE, InteractionHand.MAIN_HAND, p.position(), p.getLookAngle(), Vec3.ZERO);
    }

    /** Airbenders: a gust behind the glider (the server checks element, gliding and cooldown). */
    public static void boost(LocalPlayer p, Vec3 direction) {
        if (!Glider.isGliding(p) || !ClientBending.isAirbender()) return;
        ClientBending.send(Action.GLIDER_BOOST, InteractionHand.MAIN_HAND, p.position(), direction, Vec3.ZERO);
    }
}
