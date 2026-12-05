package dev.minebending.network;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingCommands;
import dev.minebending.earth.EarthBending;
import dev.minebending.fire.FireBending;
import dev.minebending.fire.LightningAbilities;
import dev.minebending.water.WaterBending;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

public final class ServerNetworking {
    private ServerNetworking() {}

    public static void init() {
        PayloadTypeRegistry.serverboundPlay().register(BendPayload.TYPE, BendPayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(FxPayload.TYPE, FxPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ChooseElementPayload.TYPE, ChooseElementPayload.CODEC);
        dev.minebending.bending.BendingHud.init();          // HUD payload + per-tick sender
        ServerPlayNetworking.registerGlobalReceiver(ChooseElementPayload.TYPE,
                (payload, context) -> BendingCommands.setElement(context.player(), payload.element()));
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
            case FIRE_BLAST -> FireBending.blast(player, p.hand(), p.origin(), p.direction());
            case FLAME_START -> FireBending.flameStart(player, p.hand());
            case FLAME_STOP -> FireBending.flameStop(player);
            case JETS_START -> FireBending.jetsStart(player);
            case JETS_STOP -> FireBending.jetsStop(player);
            case NOVA -> FireBending.nova(player);
            case LIGHTNING_CHARGE -> FireBending.lightningCharge(player);
            case LIGHTNING_CANCEL -> FireBending.lightningCancel(player);
            case LIGHTNING_STRIKE -> FireBending.lightningStrike(player, p.hand(), p.origin(), p.direction());
            case LIGHTNING_CALL_DOWN -> LightningAbilities.callDown(player, p.hand(), p.origin(), p.direction());
            case LIGHTNING_BURST -> LightningAbilities.burst(player);
            case REDIRECT_START -> LightningAbilities.redirectStart(player, p.hand());
            case REDIRECT_STOP -> LightningAbilities.redirectStop(player);
            case AIR_BLAST -> AirBending.blast(player, p.hand(), p.origin(), p.direction());
            case AIR_JUMP -> AirBending.jump(player, p.direction());
            case SHIELD_START -> AirBending.shieldStart(player);
            case SHIELD_STOP -> AirBending.shieldStop(player);
            case TORNADO -> AirBending.tornado(player, p.direction());
            case WATER_DRAW -> WaterBending.draw(player, p.hand(), p.origin(), p.direction());
            case WATER_THROW -> WaterBending.throwOrb(player, p.hand(), p.velocity());
            case WATER_DROP -> WaterBending.drop(player, p.hand());
            case WAVE -> WaterBending.wave(player, p.direction());
            case FREEZE -> WaterBending.freeze(player);
            case WATER_SHIELD_START -> WaterBending.shieldStart(player);
            case WATER_SHIELD_STOP -> WaterBending.shieldStop(player);
            case TORNADO_STOP -> AirBending.tornadoStop(player);
            case GLIDER_BOOST -> dev.minebending.air.Glider.boost(player, p.direction());
            case GLIDER_CLOSE -> dev.minebending.air.Glider.close(player);
        }
    }
}
