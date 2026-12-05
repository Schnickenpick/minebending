package dev.minebending.network;

import dev.minebending.earth.EarthBending;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

public final class ServerNetworking {
    private ServerNetworking() {}

    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(BendPayload.TYPE, BendPayload.CODEC);
        // Fabric runs play payload handlers on the server thread
        ServerPlayNetworking.registerGlobalReceiver(BendPayload.TYPE, (payload, context) -> handle(context.player(), payload));
    }

    public static void handle(ServerPlayer player, BendPayload p) {
        switch (p.action()) {
            case LIFT -> EarthBending.lift(player, p.hand(), p.origin(), p.direction());
            case THROW -> EarthBending.throwBlock(player, p.hand(), p.velocity());
            case DROP -> EarthBending.drop(player, p.hand());
            case PILLAR -> EarthBending.pillar(player, p.hand(), p.origin(), p.direction());
            case WALL -> EarthBending.wall(player, p.direction());
        }
    }
}
