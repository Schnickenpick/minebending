package dev.minebending.vr;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.vivecraft.api.VRAPI;
import org.vivecraft.api.data.VRBodyPart;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;
import org.vivecraft.api.server.VRServerAPI;

/** Only loaded when Vivecraft is installed (see {@link ServerVr}). */
final class VivecraftServerBridge {
    private VivecraftServerBridge() {}

    static boolean isVrPlayer(Player player) {
        return VRAPI.instance().isVRPlayer(player);
    }

    private static @Nullable VRBodyPartData hand(Player player, InteractionHand hand) {
        VRAPI api = VRAPI.instance();
        if (!api.isVRPlayer(player)) return null;
        VRPose pose = api.getVRPose(player);
        return pose == null ? null : pose.getHand(hand);
    }

    static @Nullable Vec3 handPosition(Player player, InteractionHand hand) {
        VRBodyPartData data = hand(player, hand);
        return data == null ? null : data.getPos();
    }

    static @Nullable Vec3 handDirection(Player player, InteractionHand hand) {
        VRBodyPartData data = hand(player, hand);
        return data == null ? null : data.getDir();
    }

    static void haptic(ServerPlayer player, InteractionHand hand, float seconds) {
        VRServerAPI api = VRServerAPI.instance();
        if (api.hasVivecraft(player)) api.sendHapticPulse(player, VRBodyPart.fromInteractionHand(hand), seconds);
    }
}
