package dev.minebending.vr;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * VR data on the server. Safe to call without Vivecraft installed: every Vivecraft class is only touched inside
 * {@link VivecraftServerBridge}, which is loaded only when Vivecraft is present.
 */
public final class ServerVr {
    private static final boolean VIVECRAFT = FabricLoader.getInstance().isModLoaded("vivecraft");

    private ServerVr() {}

    public static boolean isVrPlayer(Player player) {
        return VIVECRAFT && VivecraftServerBridge.isVrPlayer(player);
    }

    /** World position of the player's VR hand, or null for non-VR players. */
    public static @Nullable Vec3 handPosition(Player player, InteractionHand hand) {
        return VIVECRAFT ? VivecraftServerBridge.handPosition(player, hand) : null;
    }

    /** Pointing direction of the player's VR hand (falls back to the look direction). */
    public static Vec3 handDirection(Player player, InteractionHand hand) {
        Vec3 dir = VIVECRAFT ? VivecraftServerBridge.handDirection(player, hand) : null;
        return dir != null ? dir : player.getLookAngle();
    }

    /** Vibrate the controller of that hand (no-op for non-VR players). */
    public static void haptic(ServerPlayer player, InteractionHand hand, float seconds) {
        if (VIVECRAFT) VivecraftServerBridge.haptic(player, hand, seconds);
    }
}
